package com.worldline.acquiring.sdk.java.authentication;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.Timeout;

import com.worldline.acquiring.sdk.java.CommunicatorConfiguration;
import com.worldline.acquiring.sdk.java.communication.CommunicationException;
import com.worldline.acquiring.sdk.java.util.TestCertificate;
import com.worldline.acquiring.sdk.java.util.TestServer;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Buffer;

@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class AsyncOAuth2AuthenticatorTest {

    private static final String CLIENT_ID = UUID.randomUUID().toString();
    private static final String SECRET_SUFFIX = UUID.randomUUID().toString();
    private static final String CLIENT_SECRET = "a+b&c=d%41 " + SECRET_SUFFIX;
    private static final String ENCODED_CLIENT_SECRET = "a%2Bb%26c%3Dd%2541+" + SECRET_SUFFIX;
    private static final String OAUTH2_TOKEN_URI = "/auth/realms/api/protocol/openid-connect/token";
    private static final URI RESOURCE = URI.create("/api/v1/payments");
    private static final long WAIT_SECONDS = 30;

    private CommunicatorConfiguration communicatorConfiguration;

    private TestServer server;

    @BeforeEach
    void setup() throws Exception {
        server = new TestServer().start();

        communicatorConfiguration = new CommunicatorConfiguration();
        communicatorConfiguration.setOAuth2ClientId(CLIENT_ID);
        communicatorConfiguration.setOAuth2ClientSecret(CLIENT_SECRET);
        communicatorConfiguration.setConnectTimeout(1000);
        communicatorConfiguration.setSocketTimeout(1000);
        communicatorConfiguration.setOAuth2TokenUri(server.uri() + OAUTH2_TOKEN_URI);
    }

    @AfterEach
    void shutdown() throws Exception {
        server.close();
    }

    private static Function<RecordedRequest, MockResponse> jsonResponse(String resource, int statusCode) {
        return request -> {
            try {
                MockResponse response = TestServer.emptyResponse(statusCode);
                response.addHeader("Content-Type", "application/json");
                response.setBody(new Buffer().write(TestServer.readResource(AsyncOAuth2AuthenticatorTest.class, resource)));
                return response;
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        };
    }

    private static <T> T await(CompletableFuture<T> future) throws Exception {
        return future.get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    private static Throwable failureOf(CompletableFuture<?> future) throws Exception {
        ExecutionException exception = assertThrows(ExecutionException.class, () -> future.get(WAIT_SECONDS, TimeUnit.SECONDS));
        return exception.getCause();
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

            try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration, certificate.clientContext(), null)) {
                assertEquals("Bearer accessToken", await(authenticator.getAuthorization(null, RESOURCE, null)));
            }

            assertEquals(1, tlsServer.requestCount());
        }

        @Test
        void testWithoutAnSslContextTheCertificateIsNotTrusted() throws Exception {
            useTokenUri("localhost");

            try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration)) {
                assertInstanceOf(CommunicationException.class, failureOf(authenticator.getAuthorization(null, RESOURCE, null)));
            }

            assertEquals(0, tlsServer.requestCount());
        }

        @Test
        void testTheHostnameIsVerifiedStrictlyByDefault() throws Exception {
            useTokenUri("127.0.0.1");

            try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration, certificate.clientContext(), null)) {
                assertInstanceOf(CommunicationException.class, failureOf(authenticator.getAuthorization(null, RESOURCE, null)));
            }

            assertEquals(0, tlsServer.requestCount());
        }

        @Test
        void testTheHostnameVerifierIsUsedForTheRequestOfTheAccessToken() throws Exception {
            useTokenUri("127.0.0.1");

            try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration, certificate.clientContext(),
                    (hostname, session) -> true)) {
                assertEquals("Bearer accessToken", await(authenticator.getAuthorization(null, RESOURCE, null)));
            }

            assertEquals(1, tlsServer.requestCount());
        }
    }

    @Nested
    class GetAuthorization {

        @Test
        void testSuccess() throws Exception {
            server.respond(jsonResponse("oauth2AccessToken.json", 200));

            try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration)) {
                assertEquals("Bearer accessToken", await(authenticator.getAuthorization(null, RESOURCE, null)));
            }

            assertEquals(1, server.requestCount());
            RecordedRequest request = server.requests().get(0);
            assertEquals("POST", request.getMethod());
            assertEquals(OAUTH2_TOKEN_URI, request.getPath());
            assertEquals("application/x-www-form-urlencoded", Objects.requireNonNull(request.getHeader("Content-Type")).replaceAll(";.*", ""));
            String body = request.getBody().readUtf8();
            assertTrue(body.contains("grant_type=client_credentials"), body);
            assertTrue(body.contains("client_id=" + CLIENT_ID), body);
            assertTrue(body.contains("client_secret=" + ENCODED_CLIENT_SECRET), body);
            assertTrue(body.contains("scope="), body);
        }

        @Test
        void testTokenIsKeptAndUsedAgain() throws Exception {
            server.respond(jsonResponse("oauth2AccessToken.json", 200));

            try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration)) {
                for (int i = 0; i < 5; i++) {
                    assertEquals("Bearer accessToken", await(authenticator.getAuthorization(null, RESOURCE, null)));
                }
            }

            assertEquals(1, server.requestCount());
        }

        @Test
        void testExpiredTokenIsRequestedAgain() throws Exception {
            server.respond(jsonResponse("oauth2AccessToken.expired.json", 200));

            try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration)) {
                for (int i = 0; i < 3; i++) {
                    assertEquals("Bearer expiredAccessToken", await(authenticator.getAuthorization(null, RESOURCE, null)));
                }
            }

            assertEquals(3, server.requestCount());
        }

        @Test
        void testWithInvalidClient() throws Exception {
            server.respond(jsonResponse("oauth2AccessToken.invalidClient.json", 401));

            try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration)) {
                Throwable failure = failureOf(authenticator.getAuthorization(null, RESOURCE, null));

                assertInstanceOf(OAuth2Exception.class, failure);
                assertEquals("There was an error while retrieving the OAuth2 access token: unauthorized_client - INVALID_CREDENTIALS: Invalid client credentials", failure.getMessage());
            }

            assertEquals(1, server.requestCount());
        }

        @Test
        void testFailureIsNotKeptAndTheNextCallTriesAgain() throws Exception {
            server.respond(jsonResponse("oauth2AccessToken.invalidClient.json", 401));

            try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration)) {
                assertInstanceOf(OAuth2Exception.class, failureOf(authenticator.getAuthorization(null, RESOURCE, null)));

                server.respond(jsonResponse("oauth2AccessToken.json", 200));

                assertEquals("Bearer accessToken", await(authenticator.getAuthorization(null, RESOURCE, null)));
            }

            assertEquals(2, server.requestCount());
        }

        @Test
        void testNetworkFailureIsACommunicationException() throws Exception {
            server.close();

            try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration)) {
                Throwable failure = failureOf(authenticator.getAuthorization(null, RESOURCE, null));

                assertInstanceOf(CommunicationException.class, failure);
            }
        }

        @Test
        void testCustomScopes() throws Exception {
            server.respond(jsonResponse("oauth2AccessToken.json", 200));
            communicatorConfiguration.setOAuth2Scopes("scope_one scope_two");

            try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration)) {
                await(authenticator.getAuthorization(null, RESOURCE, null));
            }

            assertTrue(server.requests().get(0).getBody().readUtf8().contains("scope=scope_one+scope_two"));
        }

        @Test
        void testCompletesOnACompletionThread() throws Exception {
            server.respond(jsonResponse("oauth2AccessToken.json", 200));

            try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration)) {
                String thread = await(authenticator.getAuthorization(null, RESOURCE, null).thenApply(value -> Thread.currentThread().getName()));

                assertTrue(thread.contains("-completion-"), thread);
            }
        }

        @Test
        void testAfterCloseNoTokenIsRequested() throws Exception {
            server.respond(jsonResponse("oauth2AccessToken.json", 200));
            AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration);

            authenticator.close();
            authenticator.close();

            assertInstanceOf(IllegalStateException.class, failureOf(authenticator.getAuthorization(null, RESOURCE, null)));
            assertEquals(0, server.requestCount());
        }

        @Nested
        class ConcurrentCalls {

            @Test
            void testAllCallsThatWaitShareOneRequest() throws Exception {
                server.respond(jsonResponse("oauth2AccessToken.json", 200)).delayEachRequest(300);

                try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration)) {
                    List<CompletableFuture<String>> futures = callTogether(authenticator, 50);

                    for (CompletableFuture<String> future : futures) {
                        assertEquals("Bearer accessToken", await(future));
                    }
                }

                // 50 calls that need a token at the same time cause one request (all paths use the same scopes, so there is one scope to ask for)
                assertEquals(1, server.requestCount());
            }

            @Test
            void testAllCallsThatWaitShareTheFailure() throws Exception {
                server.respond(jsonResponse("oauth2AccessToken.invalidClient.json", 401)).delayEachRequest(300);

                try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration)) {
                    List<CompletableFuture<String>> futures = callTogether(authenticator, 10);

                    for (CompletableFuture<String> future : futures) {
                        assertInstanceOf(OAuth2Exception.class, failureOf(future));
                    }
                }

                assertEquals(1, server.requestCount());
            }

            @Test
            void testCancellingOneCallDoesNotAffectTheOthers() throws Exception {
                server.respond(jsonResponse("oauth2AccessToken.json", 200)).delayEachRequest(300);

                try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration)) {
                    CompletableFuture<String> first = authenticator.getAuthorization(null, RESOURCE, null);
                    CompletableFuture<String> second = authenticator.getAuthorization(null, RESOURCE, null);

                    first.cancel(true);

                    assertTrue(first.isCancelled());
                    assertEquals("Bearer accessToken", await(second));
                    // the token is there for the next call too
                    assertEquals("Bearer accessToken", await(authenticator.getAuthorization(null, RESOURCE, null)));
                }

                assertEquals(1, server.requestCount());
            }

            @Test
            void testCallsFromManyThreadsAfterTheTokenExpired() throws Exception {
                server.respond(jsonResponse("oauth2AccessToken.expired.json", 200)).delayEachRequest(100);

                ExecutorService executor = Executors.newFixedThreadPool(10);
                try (AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration)) {
                    CountDownLatch go = new CountDownLatch(1);
                    List<CompletableFuture<String>> futures = Collections.synchronizedList(new ArrayList<>());
                    CountDownLatch done = new CountDownLatch(10);
                    for (int i = 0; i < 10; i++) {
                        executor.execute(() -> {
                            try {
                                go.await();
                                futures.add(authenticator.getAuthorization(null, RESOURCE, null));
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            } finally {
                                done.countDown();
                            }
                        });
                    }
                    go.countDown();
                    assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS));

                    for (CompletableFuture<String> future : futures) {
                        assertEquals("Bearer expiredAccessToken", await(future));
                    }
                } finally {
                    executor.shutdownNow();
                }

                // the token expires at once, so a call that comes after the request finished asks again; the calls that overlap share requests
                assertTrue(server.requestCount() >= 1 && server.requestCount() <= 10, "requests " + server.requestCount());
            }

            private List<CompletableFuture<String>> callTogether(AsyncOAuth2Authenticator authenticator, int count) {
                List<CompletableFuture<String>> futures = new ArrayList<>();
                for (int i = 0; i < count; i++) {
                    futures.add(authenticator.getAuthorization(null, RESOURCE, null));
                }
                return futures;
            }
        }
    }

    @Nested
    class Construct {

        @Test
        void testClientIdIsRequired() {
            communicatorConfiguration.setOAuth2ClientId(" ");
            assertEquals("clientId is required", assertThrows(IllegalArgumentException.class, () -> new AsyncOAuth2Authenticator(communicatorConfiguration)).getMessage());
        }

        @Test
        void testClientSecretIsRequired() {
            communicatorConfiguration.setOAuth2ClientSecret(null);
            assertEquals("clientSecret is required", assertThrows(IllegalArgumentException.class, () -> new AsyncOAuth2Authenticator(communicatorConfiguration)).getMessage());
        }

        @Test
        void testTokenUriIsRequired() {
            communicatorConfiguration.setOAuth2TokenUri("");
            assertEquals("tokenUri is required", assertThrows(IllegalArgumentException.class, () -> new AsyncOAuth2Authenticator(communicatorConfiguration)).getMessage());
        }

        @Test
        void testTimeoutsMustBePositive() {
            communicatorConfiguration.setConnectTimeout(0);
            assertEquals("connectTimeout must be positive", assertThrows(IllegalArgumentException.class, () -> new AsyncOAuth2Authenticator(communicatorConfiguration)).getMessage());

            communicatorConfiguration.setConnectTimeout(1000);
            communicatorConfiguration.setSocketTimeout(-1);
            assertEquals("socketTimeout must be positive", assertThrows(IllegalArgumentException.class, () -> new AsyncOAuth2Authenticator(communicatorConfiguration)).getMessage());
        }

        @Test
        void testNoConnectionIsCreatedBeforeTheFirstToken() throws Exception {
            // creating and closing it must not start any thread
            AsyncOAuth2Authenticator authenticator = new AsyncOAuth2Authenticator(communicatorConfiguration);
            authenticator.close();
            assertFalse(server.requestCount() > 0);
        }
    }
}
