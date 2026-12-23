package com.worldline.acquiring.sdk.java.authentication;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import com.worldline.acquiring.sdk.java.CommunicatorConfiguration;
import com.worldline.acquiring.sdk.java.util.TestCertificate;
import com.worldline.acquiring.sdk.java.util.TestServer;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Buffer;

class OAuth2AuthenticatorTest {

    private static final String CLIENT_ID = UUID.randomUUID().toString();
    private static final String SECRET_SUFFIX = UUID.randomUUID().toString();
    private static final String CLIENT_SECRET = "a+b&c=d%41 " + SECRET_SUFFIX;
    private static final String ENCODED_CLIENT_SECRET = "a%2Bb%26c%3Dd%2541+" + SECRET_SUFFIX;
    private static final int CONNECTION_TIMEOUT = 1000;
    private static final int SOCKET_TIMEOUT = 1000;
    private static final String OAUTH2_TOKEN_URI = "/auth/realms/api/protocol/openid-connect/token";

    private CommunicatorConfiguration communicatorConfiguration;

    private TestServer server;

    @BeforeEach
    void setup() throws Exception {
        server = new TestServer().start();

        communicatorConfiguration = new CommunicatorConfiguration();
        communicatorConfiguration.setOAuth2ClientId(CLIENT_ID);
        communicatorConfiguration.setOAuth2ClientSecret(CLIENT_SECRET);
        communicatorConfiguration.setConnectTimeout(CONNECTION_TIMEOUT);
        communicatorConfiguration.setSocketTimeout(SOCKET_TIMEOUT);
        communicatorConfiguration.setOAuth2TokenUri(server.uri() + OAUTH2_TOKEN_URI);
    }

    @AfterEach
    void shutdown() throws Exception {
        server.close();
    }

    @Nested
    class GetAuthorization {

        @Test
        void testSuccess() throws Exception {
            OAuth2Authenticator oauth2Authenticator = new OAuth2Authenticator(communicatorConfiguration);
            server.respond(jsonResponse("oauth2AccessToken.json", 200));

            String authorization = oauth2Authenticator.getAuthorization(null, URI.create("/api/v1/payments"), null);

            assertEquals("Bearer accessToken", authorization);
            assertEquals(1, server.requestCount());
            RecordedRequest request = server.requests().get(0);
            assertEquals("POST", request.getMethod());
            assertEquals(OAUTH2_TOKEN_URI, request.getPath());
            assertEquals("application/x-www-form-urlencoded", request.getHeader("Content-Type").replaceAll(";.*", ""));
            String body = request.getBody().readUtf8();
            assertEquals(true, body.contains("grant_type=client_credentials"), body);
            assertEquals(true, body.contains("client_id=" + CLIENT_ID), body);
            assertEquals(true, body.contains("client_secret=" + ENCODED_CLIENT_SECRET), body);
        }

        @Test
        void testWithInvalidClient() throws Exception {
            OAuth2Authenticator oauth2Authenticator = new OAuth2Authenticator(communicatorConfiguration);
            server.respond(jsonResponse("oauth2AccessToken.invalidClient.json", 401));

            URI uri = URI.create("/api/v1/payments");
            OAuth2Exception exception = assertThrows(OAuth2Exception.class, () -> oauth2Authenticator.getAuthorization(null, uri, null));

            assertEquals("There was an error while retrieving the OAuth2 access token: unauthorized_client - INVALID_CREDENTIALS: Invalid client credentials", exception.getMessage());
            assertEquals(1, server.requestCount());
        }

        @Nested
        class MultiThreaded {

            @Test
            void testWithValidToken() throws Exception {
                OAuth2Authenticator oauth2Authenticator = new OAuth2Authenticator(communicatorConfiguration);
                server.respond(jsonResponse("oauth2AccessToken.json", 200));

                CountDownLatch startLatch = new CountDownLatch(1);
                CountDownLatch readyLatch = new CountDownLatch(10);
                CountDownLatch finishLatch = new CountDownLatch(10);

                List<Exception> exceptions = Collections.synchronizedList(new ArrayList<>());

                for (int i = 0; i < 10; i++) {
                    new Thread(() -> {
                        try {
                            readyLatch.countDown();
                            startLatch.await();
                            oauth2Authenticator.getAuthorization(null, URI.create("/api/v1/payments"), null);
                        } catch (Exception e) {
                            exceptions.add(e);
                        } finally {
                            finishLatch.countDown();
                        }
                    }).start();
                }

                readyLatch.await();
                startLatch.countDown();
                finishLatch.await();

                assertEquals(Collections.emptyList(), exceptions);
                assertEquals(1, server.requestCount());
            }

            @Test
            void testWithExpiredToken() throws Exception {
                OAuth2Authenticator oauth2Authenticator = new OAuth2Authenticator(communicatorConfiguration);
                server.respond(jsonResponse("oauth2AccessToken.expired.json", 200));

                CountDownLatch startLatch = new CountDownLatch(1);
                CountDownLatch readyLatch = new CountDownLatch(10);
                CountDownLatch finishLatch = new CountDownLatch(10);

                List<Exception> exceptions = Collections.synchronizedList(new ArrayList<>());

                for (int i = 0; i < 10; i++) {
                    new Thread(() -> {
                        try {
                            readyLatch.countDown();
                            startLatch.await();
                            oauth2Authenticator.getAuthorization(null, URI.create("/api/v1/payments"), null);
                        } catch (Exception e) {
                            exceptions.add(e);
                        } finally {
                            finishLatch.countDown();
                        }
                    }).start();
                }

                readyLatch.await();
                startLatch.countDown();
                finishLatch.await();

                assertEquals(Collections.emptyList(), exceptions);
                assertEquals(10, server.requestCount());
            }
        }
    }

    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class Tls {

        private TestCertificate certificate;
        private TestServer tlsServer;

        @BeforeAll
        void createCertificate() throws Exception {
            certificate = TestCertificate.createForLocalhost();
        }

        @BeforeEach
        void startTlsServer() throws Exception {
            tlsServer = new TestServer().startHttps(certificate.serverContext(), "TLSv1.2").respond(jsonResponse("oauth2AccessToken.json", 200));
        }

        @AfterEach
        void shutdownTlsServer() throws Exception {
            tlsServer.close();
        }

        private void useTokenUri(String host) {
            communicatorConfiguration.setOAuth2TokenUri(tlsServer.uri("https", host) + OAUTH2_TOKEN_URI);
        }

        @Test
        void testTheSslContextIsUsedForTheRequestOfTheAccessToken() throws Exception {
            useTokenUri("localhost");
            OAuth2Authenticator oauth2Authenticator = new OAuth2Authenticator(communicatorConfiguration, certificate.clientContext(), null);

            assertEquals("Bearer accessToken", oauth2Authenticator.getAuthorization(null, URI.create("/api/v1/payments"), null));

            assertEquals(1, tlsServer.requestCount());
        }

        @Test
        void testWithoutAnSslContextTheCertificateIsNotTrusted() {
            useTokenUri("localhost");
            OAuth2Authenticator oauth2Authenticator = new OAuth2Authenticator(communicatorConfiguration);

            URI uri = URI.create("/api/v1/payments");
            assertThrows(RuntimeException.class, () -> oauth2Authenticator.getAuthorization(null, uri, null));

            assertEquals(0, tlsServer.requestCount());
        }

        @Test
        void testTheHostnameIsVerifiedStrictlyByDefault() {
            useTokenUri("127.0.0.1");
            OAuth2Authenticator oauth2Authenticator = new OAuth2Authenticator(communicatorConfiguration, certificate.clientContext(), null);

            URI uri = URI.create("/api/v1/payments");
            assertThrows(RuntimeException.class, () -> oauth2Authenticator.getAuthorization(null, uri, null));

            assertEquals(0, tlsServer.requestCount());
        }

        @Test
        void testTheHostnameVerifierIsUsedForTheRequestOfTheAccessToken() throws Exception {
            useTokenUri("127.0.0.1");
            OAuth2Authenticator oauth2Authenticator = new OAuth2Authenticator(communicatorConfiguration, certificate.clientContext(), (hostname, session) -> true);

            assertEquals("Bearer accessToken", oauth2Authenticator.getAuthorization(null, URI.create("/api/v1/payments"), null));

            assertEquals(1, tlsServer.requestCount());
        }
    }

    private static Function<RecordedRequest, MockResponse> jsonResponse(String resource, int statusCode) {
        return request -> {
            try {
                MockResponse response = TestServer.emptyResponse(statusCode);
                response.addHeader("Content-Type", "application/json");
                response.setBody(new Buffer().write(TestServer.readResource(OAuth2AuthenticatorTest.class, resource)));
                return response;
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        };
    }
}
