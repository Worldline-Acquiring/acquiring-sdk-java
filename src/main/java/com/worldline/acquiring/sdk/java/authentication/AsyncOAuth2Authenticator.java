package com.worldline.acquiring.sdk.java.authentication;

import java.io.Closeable;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.UnaryOperator;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;

import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.message.BasicNameValuePair;
import org.apache.hc.core5.net.WWWFormCodec;

import com.worldline.acquiring.sdk.java.CommunicatorConfiguration;
import com.worldline.acquiring.sdk.java.ProxyConfiguration;
import com.worldline.acquiring.sdk.java.communication.AsyncConnection;
import com.worldline.acquiring.sdk.java.communication.AsyncDefaultConnectionBuilder;
import com.worldline.acquiring.sdk.java.communication.CancellableFutures;
import com.worldline.acquiring.sdk.java.communication.RequestHeader;
import com.worldline.acquiring.sdk.java.communication.ResponseHandler;
import com.worldline.acquiring.sdk.java.json.DefaultMarshaller;
import com.worldline.acquiring.sdk.java.json.Marshaller;

/**
 * OAuth2 {@link AsyncAuthenticator} implementation. It is the asynchronous twin of {@link OAuth2Authenticator}.
 * <p>
 * An access token is kept for each set of scopes. When a token is missing or expired, one request for a new token is sent, and all the calls that
 * need that token wait for that one request. If the request fails, the failure goes to those calls, and the next call sends a new request.
 * <p>
 * The requests for tokens use a connection of their own, which is created when the first one is needed and closed by {@link #close()}.
 */
public class AsyncOAuth2Authenticator implements AsyncAuthenticator, Closeable {

    private static final Marshaller MARSHALLER = DefaultMarshaller.INSTANCE;
    private static final String CONTENT_TYPE_KEY = "Content-Type";
    private static final String CONTENT_TYPE_VALUE = "application/x-www-form-urlencoded";
    private static final int MAX_CONNECTIONS = 1;

    private final String clientId;
    private final String clientSecret;
    private final URI oauth2TokenUri;
    private final int connectTimeout;
    private final int socketTimeout;
    private final ProxyConfiguration proxyConfiguration;
    private final Set<String> httpsProtocols;
    private final SSLContext sslContext;
    private final HostnameVerifier hostnameVerifier;
    private final UnaryOperator<String> pathToScopesMapper;
    private final ConcurrentMap<String, CompletableFuture<OAuth2AccessToken>> accessTokens = new ConcurrentHashMap<>();

    private final Object connectionLock = new Object();
    private AsyncConnection connection;
    private boolean closed;

    /**
     * Constructs a new AsyncOAuth2Authenticator instance using the provided CommunicatorConfiguration.
     * The request of the access token uses the default SSL context and host name verifier. To use your own, as you may do for the connection
     * that sends the other requests, use {@link #AsyncOAuth2Authenticator(CommunicatorConfiguration, SSLContext, HostnameVerifier)}.
     *
     * @param communicatorConfiguration The configuration object containing the OAuth2 client id, client secret and token URI,
     *                                  connect timeout, and socket timeout. None of these can be {@code null} or empty, and
     *                                  the timeout values must be positive.
     * @throws IllegalArgumentException If the OAuth2 client id, client secret or token URI from the communicator configuration
     *                                  is {@code null} or empty, or if the connect timeout or socket timeout is non-positive.
     */
    public AsyncOAuth2Authenticator(CommunicatorConfiguration communicatorConfiguration) {
        this(communicatorConfiguration, null, null);
    }

    /**
     * Constructs a new AsyncOAuth2Authenticator instance using the provided CommunicatorConfiguration, with its own TLS settings for the request of
     * the access token. This request does not use the connection of the communicator, so the settings of that connection do not apply to it.
     *
     * @param communicatorConfiguration The configuration object containing the OAuth2 client id, client secret and token URI,
     *                                  connect timeout, and socket timeout. None of these can be {@code null} or empty, and
     *                                  the timeout values must be positive.
     * @param sslContext                The SSL context for the request of the access token, for instance one with its own trust store.
     *                                  If it is {@code null}, the default SSL context of the JVM is used.
     * @param hostnameVerifier          The host name verifier for the request of the access token.
     *                                  If it is {@code null}, a strict verifier that follows the rules for host names in certificates is used.
     * @throws IllegalArgumentException If the OAuth2 client id, client secret or token URI from the communicator configuration
     *                                  is {@code null} or empty, or if the connect timeout or socket timeout is non-positive.
     */
    public AsyncOAuth2Authenticator(CommunicatorConfiguration communicatorConfiguration, SSLContext sslContext, HostnameVerifier hostnameVerifier) {
        if (communicatorConfiguration.getOAuth2ClientId() == null || communicatorConfiguration.getOAuth2ClientId().trim().isEmpty()) {
            throw new IllegalArgumentException("clientId is required");
        }
        if (communicatorConfiguration.getOAuth2ClientSecret() == null || communicatorConfiguration.getOAuth2ClientSecret().trim().isEmpty()) {
            throw new IllegalArgumentException("clientSecret is required");
        }
        if (communicatorConfiguration.getOAuth2TokenUri() == null || communicatorConfiguration.getOAuth2TokenUri().trim().isEmpty()) {
            throw new IllegalArgumentException("tokenUri is required");
        }
        if (communicatorConfiguration.getConnectTimeout() <= 0) {
            throw new IllegalArgumentException("connectTimeout must be positive");
        }
        if (communicatorConfiguration.getSocketTimeout() <= 0) {
            throw new IllegalArgumentException("socketTimeout must be positive");
        }
        this.clientId = communicatorConfiguration.getOAuth2ClientId();
        this.clientSecret = communicatorConfiguration.getOAuth2ClientSecret();
        this.oauth2TokenUri = URI.create(communicatorConfiguration.getOAuth2TokenUri());
        this.connectTimeout = communicatorConfiguration.getConnectTimeout();
        this.socketTimeout = communicatorConfiguration.getSocketTimeout();
        this.proxyConfiguration = communicatorConfiguration.getProxyConfiguration();
        this.httpsProtocols = communicatorConfiguration.getHttpsProtocols();
        this.sslContext = sslContext;
        this.hostnameVerifier = hostnameVerifier;

        String oauth2Scopes = communicatorConfiguration.getOAuth2Scopes();
        pathToScopesMapper = oauth2Scopes == null || oauth2Scopes.isEmpty()
                ? path -> OAuth2Authenticator.TokenType.of(path).getScopes()
                : path -> oauth2Scopes;
    }

    @Override
    public CompletableFuture<String> getAuthorization(String httpMethod, URI resourceUri, List<RequestHeader> requestHeaders) {
        CompletableFuture<OAuth2AccessToken> accessToken;
        try {
            String scopes = pathToScopesMapper.apply(resourceUri.getPath());
            accessToken = getAccessToken(scopes);
        } catch (RuntimeException e) {
            CompletableFuture<String> failed = new CompletableFuture<>();
            failed.completeExceptionally(e);
            return failed;
        }

        // The token future is shared by all the calls that need the token, so cancelling the future of one call must not cancel it:
        // the future that is returned here is a stage of its own.
        return accessToken.thenApply(token -> "Bearer " + token.getAccessToken());
    }

    private CompletableFuture<OAuth2AccessToken> getAccessToken(String scopes) {
        CompletableFuture<OAuth2AccessToken> own = new CompletableFuture<>();
        CompletableFuture<OAuth2AccessToken> current = accessTokens.compute(scopes, (key, existing) -> isUsable(existing) ? existing : own);
        if (current == own) {
            requestAccessToken(scopes, own);
        }
        return current;
    }

    /**
     * @return Whether the future is for a token that can be used: a request that is still running, or a token that has not expired.
     */
    private static boolean isUsable(CompletableFuture<OAuth2AccessToken> accessToken) {
        if (accessToken == null) {
            return false;
        }
        if (!accessToken.isDone()) {
            return true;
        }
        if (accessToken.isCompletedExceptionally()) {
            return false;
        }
        return accessToken.join().getExpirationTime() >= System.currentTimeMillis();
    }

    private void requestAccessToken(String scopes, CompletableFuture<OAuth2AccessToken> result) {
        CompletableFuture<OAuth2AccessToken> request;
        try {
            List<RequestHeader> requestHeaders = Collections.singletonList(new RequestHeader(CONTENT_TYPE_KEY, CONTENT_TYPE_VALUE));
            String requestBody = getAccessTokenRequestBody(clientId, clientSecret, scopes);

            request = getConnection().post(oauth2TokenUri, requestHeaders, requestBody, getAccessTokenResponseHandler());
        } catch (RuntimeException e) {
            accessTokens.remove(scopes, result);
            CancellableFutures.fail(result, e);
            return;
        }

        request.whenComplete((accessToken, error) -> {
            if (error != null) {
                // the next call tries again
                accessTokens.remove(scopes, result);
                CancellableFutures.fail(result, error);
            } else {
                result.complete(accessToken);
            }
        });
    }

    private AsyncConnection getConnection() {
        synchronized (connectionLock) {
            if (closed) {
                throw new IllegalStateException("The authenticator is closed");
            }
            if (connection == null) {
                AsyncDefaultConnectionBuilder connectionBuilder = new AsyncDefaultConnectionBuilder(connectTimeout, socketTimeout)
                        .withMaxConnections(MAX_CONNECTIONS)
                        .withIoThreads(1)
                        .withProxyConfiguration(proxyConfiguration)
                        .withHttpsProtocols(httpsProtocols)
                        .withSslContext(sslContext);
                if (hostnameVerifier != null) {
                    connectionBuilder.withHostnameVerifier(hostnameVerifier);
                }
                connection = connectionBuilder.build();
            }
            return connection;
        }
    }

    /**
     * Releases the connection that is used for the requests for tokens. Requests that are still running fail.
     */
    @Override
    public void close() throws IOException {
        AsyncConnection toClose;
        synchronized (connectionLock) {
            closed = true;
            toClose = connection;
            connection = null;
        }
        if (toClose != null) {
            toClose.close();
        }
    }

    private String getAccessTokenRequestBody(String clientId, String clientSecret, String scopes) {
        return WWWFormCodec.format(Arrays.asList(
                new BasicNameValuePair("grant_type", "client_credentials"),
                new BasicNameValuePair("client_id", clientId),
                new BasicNameValuePair("client_secret", clientSecret),
                new BasicNameValuePair("scope", scopes)), StandardCharsets.UTF_8);
    }

    private ResponseHandler<OAuth2AccessToken> getAccessTokenResponseHandler() {
        long startTime = System.currentTimeMillis();

        return (statusCode, bodyStream, headers) -> {
            OAuth2AccessTokenResponse accessTokenResponse = MARSHALLER.unmarshal(bodyStream, OAuth2AccessTokenResponse.class);

            if (statusCode != HttpStatus.SC_OK) {
                throw new OAuth2Exception(
                        String.format("There was an error while retrieving the OAuth2 access token: %s - %s",
                                accessTokenResponse.getError(),
                                accessTokenResponse.getErrorDescription()
                        )
                );
            }

            long accessTokenExpiresMillis = accessTokenResponse.getExpiresIn() * 1000L;
            long accessTokenExpirationTime = startTime + accessTokenExpiresMillis;

            return new OAuth2AccessToken(accessTokenResponse.getAccessToken(), accessTokenExpirationTime);
        };
    }
}
