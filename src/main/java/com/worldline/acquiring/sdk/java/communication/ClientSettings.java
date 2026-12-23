package com.worldline.acquiring.sdk.java.communication;

import java.net.ProxySelector;
import java.util.Set;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;

import org.apache.hc.client5.http.auth.AuthCache;
import org.apache.hc.client5.http.auth.AuthScope;
import org.apache.hc.client5.http.auth.CredentialsProvider;
import org.apache.hc.client5.http.auth.UsernamePasswordCredentials;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.DefaultRedirectStrategy;
import org.apache.hc.client5.http.impl.DefaultSchemePortResolver;
import org.apache.hc.client5.http.impl.auth.BasicAuthCache;
import org.apache.hc.client5.http.impl.auth.BasicCredentialsProvider;
import org.apache.hc.client5.http.impl.auth.BasicScheme;
import org.apache.hc.client5.http.impl.auth.SystemDefaultCredentialsProvider;
import org.apache.hc.client5.http.impl.routing.DefaultProxyRoutePlanner;
import org.apache.hc.client5.http.impl.routing.SystemDefaultRoutePlanner;
import org.apache.hc.client5.http.routing.HttpRoutePlanner;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.apache.hc.client5.http.ssl.HostnameVerificationPolicy;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.HttpRequest;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.ProtocolException;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.ssl.SSLContexts;
import org.apache.hc.core5.util.Timeout;

import com.worldline.acquiring.sdk.java.CommunicatorConfiguration;
import com.worldline.acquiring.sdk.java.ProxyConfiguration;

/**
 * The settings that the synchronous and the asynchronous connection share, so that both behave the same way.
 */
final class ClientSettings {

    private ClientSettings() {
    }

    /**
     * @return The default request settings. The protocol upgrade is turned off: otherwise requests to a plain HTTP address through a proxy ask the
     *         server to upgrade to TLS.
     */
    static RequestConfig createRequestConfig() {
        return RequestConfig.custom()
                .setProtocolUpgradeEnabled(false)
                .build();
    }

    /**
     * @return The timeouts. The socket timeout is the maximum time without data when connecting and when reading, as it was with the previous HTTP client.
     */
    static ConnectionConfig createConnectionConfig(int connectTimeout, int socketTimeout) {
        return ConnectionConfig.custom()
                .setConnectTimeout(toTimeout(connectTimeout))
                .setSocketTimeout(toTimeout(socketTimeout))
                .build();
    }

    /**
     * @return The timeout for the given number of milliseconds. A negative number means no timeout, like 0: the previous HTTP client accepted it,
     *         and the current one throws an exception for it.
     */
    private static Timeout toTimeout(int milliseconds) {
        return milliseconds < 0 ? Timeout.DISABLED : Timeout.ofMilliseconds(milliseconds);
    }

    /**
     * @return The builder for the TLS strategy: the given context (or the default one), the given protocols (or the default ones) and the host name verifier.
     */
    static ClientTlsStrategyBuilder createTlsStrategyBuilder(SSLContext sslContext, Set<String> httpsProtocols, HostnameVerifier hostnameVerifier) {
        Set<String> supportedProtocols = httpsProtocols != null && !httpsProtocols.isEmpty() ? httpsProtocols : CommunicatorConfiguration.DEFAULT_HTTPS_PROTOCOLS;

        ClientTlsStrategyBuilder tlsStrategyBuilder = ClientTlsStrategyBuilder.create()
                .setSslContext(sslContext != null ? sslContext : SSLContexts.createDefault())
                .setTlsVersions(supportedProtocols.toArray(new String[0]));
        if (hostnameVerifier != null) {
            // the verifier of the caller is the only one: without this, the TLS implementation verifies the host name as well
            tlsStrategyBuilder = tlsStrategyBuilder
                    .setHostnameVerifier(hostnameVerifier)
                    .setHostVerificationPolicy(HostnameVerificationPolicy.CLIENT);
        }
        return tlsStrategyBuilder;
    }

    /**
     * @return A cache that makes the first request to the proxy carry the credentials, or {@code null} if there is no proxy with credentials.
     */
    static AuthCache createProxyAuthCache(ProxyConfiguration proxyConfiguration) {
        if (proxyConfiguration == null || proxyConfiguration.getUsername() == null) {
            return null;
        }

        // enable preemptive authentication: the credentials are sent with the first request to the proxy
        HttpHost proxy = createProxyHost(proxyConfiguration);
        BasicScheme basicScheme = new BasicScheme();
        basicScheme.initPreemptive(createCredentials(proxyConfiguration));
        AuthCache authCache = new BasicAuthCache();
        authCache.put(proxy, basicScheme);
        return authCache;
    }

    static HttpRoutePlanner createRoutePlanner(ProxyConfiguration proxyConfiguration) {
        if (proxyConfiguration != null) {
            return new DefaultProxyRoutePlanner(createProxyHost(proxyConfiguration), DefaultSchemePortResolver.INSTANCE);
        }
        // add support for system properties
        return new SystemDefaultRoutePlanner(DefaultSchemePortResolver.INSTANCE, ProxySelector.getDefault());
    }

    static CredentialsProvider createCredentialsProvider(ProxyConfiguration proxyConfiguration) {
        if (proxyConfiguration != null) {
            BasicCredentialsProvider credentialsProvider = new BasicCredentialsProvider();
            if (proxyConfiguration.getUsername() != null) {
                credentialsProvider.setCredentials(new AuthScope(createProxyHost(proxyConfiguration)), createCredentials(proxyConfiguration));
            }
            return credentialsProvider;
        }
        return new SystemDefaultCredentialsProvider();
    }

    private static HttpHost createProxyHost(ProxyConfiguration proxyConfiguration) {
        return new HttpHost(proxyConfiguration.getScheme(), proxyConfiguration.getHost(), proxyConfiguration.getPort());
    }

    private static UsernamePasswordCredentials createCredentials(ProxyConfiguration proxyConfiguration) {
        String password = proxyConfiguration.getPassword();
        return new UsernamePasswordCredentials(proxyConfiguration.getUsername(), password != null ? password.toCharArray() : new char[0]);
    }

    /**
     * Follows redirects like the previous HTTP client did: only for the requests that do not change anything on the server (GET and HEAD),
     * and for status 303, which always continues with a GET. A request with a body is never sent again to another address.
     */
    static final class SafeMethodsRedirectStrategy extends DefaultRedirectStrategy {

        @Override
        public boolean isRedirected(HttpRequest request, HttpResponse response, HttpContext context) throws ProtocolException {
            if (!super.isRedirected(request, response, context)) {
                return false;
            }
            int statusCode = response.getCode();
            if (statusCode == HttpStatus.SC_SEE_OTHER) {
                return true;
            }
            String method = request.getMethod();
            return statusCode != HttpStatus.SC_PERMANENT_REDIRECT && ("GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method));
        }
    }
}
