package com.worldline.acquiring.sdk.java;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.worldline.acquiring.sdk.java.authentication.AsyncAuthenticator;
import com.worldline.acquiring.sdk.java.authentication.Authenticator;
import com.worldline.acquiring.sdk.java.communication.AsyncConnection;
import com.worldline.acquiring.sdk.java.communication.AsyncDefaultConnection;
import com.worldline.acquiring.sdk.java.communication.AsyncPooledConnection;
import com.worldline.acquiring.sdk.java.communication.CommunicationException;
import com.worldline.acquiring.sdk.java.communication.DefaultConnection;
import com.worldline.acquiring.sdk.java.communication.MetadataProvider;
import com.worldline.acquiring.sdk.java.communication.MultipartFormDataObject;
import com.worldline.acquiring.sdk.java.communication.NotFoundException;
import com.worldline.acquiring.sdk.java.communication.ParamRequest;
import com.worldline.acquiring.sdk.java.communication.RequestHeader;
import com.worldline.acquiring.sdk.java.communication.RequestParam;
import com.worldline.acquiring.sdk.java.communication.ResponseException;
import com.worldline.acquiring.sdk.java.communication.ResponseHeader;
import com.worldline.acquiring.sdk.java.domain.UploadableFile;
import com.worldline.acquiring.sdk.java.json.DefaultMarshaller;
import com.worldline.acquiring.sdk.java.logging.BodyObfuscator;
import com.worldline.acquiring.sdk.java.logging.CommunicatorLogger;
import com.worldline.acquiring.sdk.java.logging.HeaderObfuscator;
import com.worldline.acquiring.sdk.java.util.TestFutures;
import com.worldline.acquiring.sdk.java.util.TestServer;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;

/**
 * Tests the asynchronous communicator on a local server, and compares it with the synchronous one: the same call must give the same request, and the same
 * outcome.
 */
class AsyncCommunicatorTest {

    private static final long WAIT_SECONDS = 30;
    private static final MetadataProvider METADATA_PROVIDER = new MetadataProvider("Worldline");

    private TestServer server;

    @BeforeEach
    void startServer() throws Exception {
        server = new TestServer().start().respond(json(200, "{\"result\":\"OK\"}"));
    }

    @AfterEach
    void stopServer() throws Exception {
        server.close();
    }

    // utility methods

    private static Function<RecordedRequest, MockResponse> json(int statusCode, String body) {
        return request -> {
            MockResponse response = TestServer.emptyResponse(statusCode);
            response.addHeader("Content-Type", "application/json");
            response.setBody(body);
            return response;
        };
    }

    private static Function<RecordedRequest, MockResponse> html(int statusCode, String body) {
        return request -> {
            MockResponse response = TestServer.emptyResponse(statusCode);
            response.addHeader("Content-Type", "text/html");
            response.setBody(body);
            return response;
        };
    }

    private static Function<RecordedRequest, MockResponse> empty(int statusCode) {
        return request -> {
            MockResponse response = TestServer.emptyResponse(statusCode);
            response.addHeader("Content-Length", "0");
            return response;
        };
    }

    private static <T> T await(CompletableFuture<T> future) throws Exception {
        return future.get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    private static Throwable failureOf(CompletableFuture<?> future) throws Exception {
        ExecutionException exception = assertThrows(ExecutionException.class, () -> future.get(WAIT_SECONDS, TimeUnit.SECONDS));
        return exception.getCause();
    }

    private static AsyncAuthenticator asyncAuthenticator() {
        return (httpMethod, resourceUri, requestHeaders) -> CompletableFuture.completedFuture("async-authorization");
    }

    private static Authenticator syncAuthenticator() {
        return (httpMethod, resourceUri, requestHeaders) -> "async-authorization";
    }

    private AsyncCommunicator asyncCommunicator() {
        return Factory.createAsyncCommunicator(server.uri(), new AsyncDefaultConnection(10000, 20000), asyncAuthenticator(), METADATA_PROVIDER);
    }

    private Communicator syncCommunicator() {
        return Factory.createCommunicator(server.uri(), new DefaultConnection(10000, 20000), syncAuthenticator(), METADATA_PROVIDER);
    }

    private static Map<String, Object> map(Object... keysAndValues) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            result.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return result;
    }

    private static List<RequestHeader> headers(String... namesAndValues) {
        List<RequestHeader> result = new ArrayList<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            result.add(new RequestHeader(namesAndValues[i], namesAndValues[i + 1]));
        }
        return result;
    }

    // the request

    @Nested
    class Request {

        @Test
        void testGetWithParametersAndGenericHeaders() throws Exception {
            ParamRequest params = () -> Arrays.asList(
                    new RequestParam("amount", "123"),
                    new RequestParam("source", "USD"),
                    new RequestParam("dummy", "é&%="));

            try (AsyncCommunicator communicator = asyncCommunicator()) {
                Map<?, ?> response = await(communicator.get("services/v1/rates", headers("X-Test", "1"), params, Map.class, null));

                assertEquals("OK", response.get("result"));
            }

            RecordedRequest request = server.requests().get(0);
            assertEquals("GET", request.getMethod());
            assertEquals("/services/v1/rates?amount=123&source=USD&dummy=%C3%A9%26%25%3D", request.getPath());
            assertEquals("1", request.getHeader("X-Test"));
            assertEquals("async-authorization", request.getHeader("Authorization"));
            assertNotNull(request.getHeader("X-WL-ServerMetaInfo"));
            assertNotNull(request.getHeader("Date"));
            assertNotNull(request.getHeader("Trace-Id"));
        }

        @Test
        void testTraceIdIsNewForEachCall() throws Exception {
            try (AsyncCommunicator communicator = asyncCommunicator()) {
                await(communicator.get("/v1/get", null, null, Map.class, null));
                await(communicator.get("/v1/get", null, null, Map.class, null));
            }

            String first = server.requests().get(0).getHeader("Trace-Id");
            String second = server.requests().get(1).getHeader("Trace-Id");
            assertNotEquals(first, second);
        }

        @Test
        void testHeadersOfTheCallerAreNotChanged() throws Exception {
            List<RequestHeader> requestHeaders = headers("X-Test", "1");

            try (AsyncCommunicator communicator = asyncCommunicator()) {
                await(communicator.post("/v1/post", requestHeaders, null, map("a", "b"), Map.class, null));
            }

            assertEquals(1, requestHeaders.size());
        }

        @Test
        void testPostAndPutWithJsonBody() throws Exception {
            try (AsyncCommunicator communicator = asyncCommunicator()) {
                await(communicator.post("/v1/post", null, null, map("card", map("number", "123")), Map.class, null));
                await(communicator.put("/v1/put", null, null, map("name", "é"), Map.class, null));
            }

            RecordedRequest post = server.requests().get(0);
            assertEquals("POST", post.getMethod());
            assertEquals("application/json", post.getHeader("Content-Type"));
            assertEquals("{\"card\":{\"number\":\"123\"}}", post.getBody().readUtf8());
            RecordedRequest put = server.requests().get(1);
            assertEquals("PUT", put.getMethod());
            assertEquals("{\"name\":\"é\"}", put.getBody().readUtf8());
        }

        @Test
        void testDelete() throws Exception {
            server.respond(empty(204));

            try (AsyncCommunicator communicator = asyncCommunicator()) {
                assertNull(await(communicator.delete("/v1/delete", null, null, Void.class, null)));
            }

            assertEquals("DELETE", server.requests().get(0).getMethod());
        }

        @Test
        void testMultipartObjectAndMultipartRequest() throws Exception {
            byte[] data = new byte[1000];
            Arrays.fill(data, (byte) 7);
            MultipartFormDataObject multipart = new MultipartFormDataObject();
            multipart.addFile("file", new UploadableFile("dummy.bin", new ByteArrayInputStream(data), "application/octet-stream", data.length));

            MultipartFormDataObject viaRequest = new MultipartFormDataObject();
            viaRequest.addFile("file", new UploadableFile("dummy.bin", new ByteArrayInputStream(data), "application/octet-stream", data.length));

            try (AsyncCommunicator communicator = asyncCommunicator()) {
                await(communicator.post("/v1/upload", null, null, multipart, Map.class, null));
                await(communicator.put("/v1/upload", null, null, (com.worldline.acquiring.sdk.java.communication.MultipartFormDataRequest) () -> viaRequest, Map.class, null));
            }

            RecordedRequest post = server.requests().get(0);
            assertEquals(multipart.getContentType(), post.getHeader("Content-Type"));
            assertTrue(post.getBodySize() > data.length);
            RecordedRequest put = server.requests().get(1);
            assertEquals("PUT", put.getMethod());
            assertEquals(viaRequest.getContentType(), put.getHeader("Content-Type"));
        }

        @Test
        void testMultipartRequestThatCannotBeCreatedFailsTheFuture() throws Exception {
            IllegalStateException cause = new IllegalStateException("cannot create the multipart object");
            com.worldline.acquiring.sdk.java.communication.MultipartFormDataRequest request = () -> {
                throw cause;
            };

            try (AsyncCommunicator communicator = asyncCommunicator()) {
                // the method does not throw: the future fails, as it does for every other problem with the call
                CompletableFuture<Map> future = communicator.post("/v1/upload", null, null, request, Map.class, null);

                assertSame(cause, failureOf(future));
            }
            assertEquals(0, server.requestCount());
        }

        @Test
        void testAuthenticatorGetsAReadOnlyCopyOfTheHeadersWithoutAuthorization() throws Exception {
            AtomicReference<List<RequestHeader>> seen = new AtomicReference<>();
            AtomicReference<String> method = new AtomicReference<>();
            AtomicReference<URI> uri = new AtomicReference<>();
            AsyncAuthenticator authenticator = (httpMethod, resourceUri, requestHeaders) -> {
                seen.set(requestHeaders);
                method.set(httpMethod);
                uri.set(resourceUri);
                return CompletableFuture.completedFuture("x");
            };

            try (AsyncCommunicator communicator = Factory.createAsyncCommunicator(server.uri(), new AsyncDefaultConnection(10000, 20000), authenticator, METADATA_PROVIDER)) {
                await(communicator.get("/v1/get", headers("X-Test", "1"), null, Map.class, null));
            }

            assertEquals("GET", method.get());
            assertEquals(server.uri().resolve("/v1/get"), uri.get());
            List<String> names = new ArrayList<>();
            for (RequestHeader header : seen.get()) {
                names.add(header.getName());
            }
            assertTrue(names.contains("X-Test"));
            assertTrue(names.contains("Date"));
            assertTrue(names.contains("X-WL-ServerMetaInfo"));
            assertFalse(names.contains("Authorization"));
            assertThrows(UnsupportedOperationException.class, () -> seen.get().add(new RequestHeader("a", "b")));
        }
    }

    // the outcome

    @Nested
    class Outcome {

        @Test
        void testBodyHandlerGetsTheBody() throws Exception {
            try (AsyncCommunicator communicator = asyncCommunicator()) {
                AtomicReference<String> body = new AtomicReference<>();
                AtomicReference<List<ResponseHeader>> headers = new AtomicReference<>();

                assertNull(await(communicator.get("/v1/get", null, null, (bodyStream, responseHeaders) -> {
                    body.set(new String(readFully(bodyStream), StandardCharsets.UTF_8));
                    headers.set(responseHeaders);
                }, null)));

                assertEquals("{\"result\":\"OK\"}", body.get());
                assertEquals("application/json", ResponseHeader.getHeaderValue(headers.get(), "Content-Type"));
            }
        }

        @Test
        void testBodyHandlerIOExceptionBecomesBodyHandlerException() throws Exception {
            IOException error = new IOException("from the handler");
            try (AsyncCommunicator communicator = asyncCommunicator()) {
                Throwable failure = failureOf(communicator.get("/v1/get", null, null, (bodyStream, responseHeaders) -> {
                    throw error;
                }, null));

                assertInstanceOf(BodyHandlerException.class, failure);
                assertSame(error, failure.getCause());
            }
        }

        @Test
        void testErrorStatusesGiveTheSameExceptionsAsTheSynchronousCommunicator() throws Exception {
            Object[][] cases = {
                    { json(400, "{\"errorId\":\"x\"}"), ResponseException.class },
                    { json(500, "{\"errorId\":\"x\"}"), ResponseException.class },
                    { html(404, "<html>not found</html>"), NotFoundException.class },
                    { html(500, "<html>error</html>"), CommunicationException.class },
                    { empty(502), ResponseException.class },
                    { empty(302), ResponseException.class },
            };
            for (Object[] testCase : cases) {
                @SuppressWarnings("unchecked")
                Function<RecordedRequest, MockResponse> response = (Function<RecordedRequest, MockResponse>) testCase[0];
                server.respond(response);

                Throwable fromSync;
                try (Communicator communicator = syncCommunicator()) {
                    fromSync = assertThrows(RuntimeException.class, () -> communicator.get("/v1/get", null, null, Map.class, null));
                }
                Throwable fromAsync;
                try (AsyncCommunicator communicator = asyncCommunicator()) {
                    fromAsync = failureOf(communicator.get("/v1/get", null, null, Map.class, null));
                }

                assertEquals(testCase[1], fromAsync.getClass());
                assertEquals(fromSync.getClass(), fromAsync.getClass());
                assertEquals(fromSync.getMessage(), fromAsync.getMessage());
                if (fromSync instanceof ResponseException) {
                    ResponseException syncException = (ResponseException) fromSync;
                    ResponseException asyncException = (ResponseException) fromAsync;
                    assertEquals(syncException.getStatusCode(), asyncException.getStatusCode());
                    assertEquals(syncException.getBody(), asyncException.getBody());
                }
            }
        }

        @Test
        void testSameRequestAsTheSynchronousCommunicator() throws Exception {
            ParamRequest params = () -> Arrays.asList(new RequestParam("a", "é&%="), new RequestParam("b", "2"));
            Map<String, Object> body = map("card", map("number", "123", "name", "é€"));

            try (Communicator communicator = syncCommunicator()) {
                communicator.get("/v1/a", headers("X-Test", "1"), params, Map.class, null);
                communicator.post("/v1/b", headers("X-Test", "2"), null, body, Map.class, null);
                communicator.put("/v1/c", null, params, body, Map.class, null);
                communicator.delete("/v1/d", null, null, Map.class, null);
                communicator.post("/v1/e", null, null, null, Map.class, null);
            }
            try (AsyncCommunicator communicator = asyncCommunicator()) {
                await(communicator.get("/v1/a", headers("X-Test", "1"), params, Map.class, null));
                await(communicator.post("/v1/b", headers("X-Test", "2"), null, body, Map.class, null));
                await(communicator.put("/v1/c", null, params, body, Map.class, null));
                await(communicator.delete("/v1/d", null, null, Map.class, null));
                await(communicator.post("/v1/e", null, null, null, Map.class, null));
            }

            List<RecordedRequest> requests = server.requests();
            assertEquals(10, requests.size());
            for (int i = 0; i < 5; i++) {
                RecordedRequest sync = requests.get(i);
                RecordedRequest async = requests.get(i + 5);

                assertEquals(sync.getMethod(), async.getMethod());
                assertEquals(sync.getPath(), async.getPath());
                assertEquals(sync.getBody().readUtf8(), async.getBody().readUtf8());
                // the same headers, apart from the values that are different for each request, and those of the HTTP client library
                assertEquals(headerNames(sync), headerNames(async), sync.getPath());
                assertEquals(sync.getHeader("Content-Type"), async.getHeader("Content-Type"));
                assertEquals(sync.getHeader("Content-Length"), async.getHeader("Content-Length"));
                assertEquals(sync.getHeader("Authorization"), async.getHeader("Authorization"));
                assertEquals(sync.getHeader("X-WL-ServerMetaInfo"), async.getHeader("X-WL-ServerMetaInfo"));
                assertEquals(sync.getHeader("X-Test"), async.getHeader("X-Test"));
            }
        }

        private TreeSet<String> headerNames(RecordedRequest request) {
            TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            names.addAll(request.getHeaders().names());
            // the HTTP client may send a few more or fewer, depending on its own settings
            names.remove("User-Agent");
            names.remove("Accept-Encoding");
            names.remove("Connection");
            return names;
        }

        @Test
        void testUnmarshalFailureFailsTheFuture() throws Exception {
            server.respond(json(200, "{not json"));

            try (AsyncCommunicator communicator = asyncCommunicator()) {
                Throwable failure = failureOf(communicator.get("/v1/get", null, null, Map.class, null));

                assertInstanceOf(RuntimeException.class, failure);
            }
        }

        @Test
        void testProblemsWithTheArgumentsAreReportedByTheFuture() throws Exception {
            try (AsyncCommunicator communicator = asyncCommunicator()) {
                // no exception from the method itself
                CompletableFuture<?> noPath = communicator.get(null, null, null, Map.class, null);
                assertInstanceOf(NullPointerException.class, failureOf(noPath));
            }
            assertEquals(0, server.requestCount());
        }

        @Test
        void testFailureOfTheAuthenticatorFailsTheFutureAndSendsNothing() throws Exception {
            IllegalStateException error = new IllegalStateException("no token");
            AsyncAuthenticator failing = (httpMethod, resourceUri, requestHeaders) -> {
                CompletableFuture<String> future = new CompletableFuture<>();
                future.completeExceptionally(error);
                return future;
            };

            try (AsyncCommunicator communicator = Factory.createAsyncCommunicator(server.uri(), new AsyncDefaultConnection(10000, 20000), failing, METADATA_PROVIDER)) {
                assertSame(error, failureOf(communicator.get("/v1/get", null, null, Map.class, null)));
            }

            assertEquals(0, server.requestCount());
        }

        @Test
        void testAuthenticatorThatThrowsFailsTheFuture() throws Exception {
            IllegalStateException error = new IllegalStateException("no token");
            AsyncAuthenticator throwing = (httpMethod, resourceUri, requestHeaders) -> {
                throw error;
            };

            try (AsyncCommunicator communicator = Factory.createAsyncCommunicator(server.uri(), new AsyncDefaultConnection(10000, 20000), throwing, METADATA_PROVIDER)) {
                assertSame(error, failureOf(communicator.get("/v1/get", null, null, Map.class, null)));
            }
        }

        @Test
        void testFutureCompletesOnACompletionThread() throws Exception {
            try (AsyncCommunicator communicator = asyncCommunicator()) {
                String thread = await(communicator.get("/v1/get", null, null, Map.class, null).thenApply(value -> Thread.currentThread().getName()));

                assertTrue(thread.contains("-completion-"), thread);
            }
        }

        @Test
        void testManyCallsAtTheSameTime() throws Exception {
            server.delayEachRequest(50);
            try (AsyncCommunicator communicator = asyncCommunicator()) {
                List<CompletableFuture<?>> futures = new ArrayList<>();
                for (int i = 0; i < 50; i++) {
                    futures.add(communicator.get("/v1/get" + i, null, null, Map.class, null));
                }
                for (CompletableFuture<?> future : futures) {
                    assertEquals("OK", ((Map<?, ?>) await(future)).get("result"));
                }
            }
            assertEquals(50, server.requestCount());
        }
    }

    // cancelling

    @Nested
    class Cancelling {

        @Test
        void testCancellingWhileTheAuthorizationIsBeingCreatedCancelsItAndSendsNothing() throws Exception {
            CompletableFuture<String> authorization = new CompletableFuture<>();
            AsyncAuthenticator authenticator = (httpMethod, resourceUri, requestHeaders) -> authorization;

            try (AsyncCommunicator communicator = Factory.createAsyncCommunicator(server.uri(), new AsyncDefaultConnection(10000, 20000), authenticator, METADATA_PROVIDER)) {
                CompletableFuture<?> future = communicator.get("/v1/get", null, null, Map.class, null);
                CompletableFuture<?> call = communicator.get("/v1/get", null, null, Map.class, null);
                call.cancel(true);
                future.cancel(true);

                assertTrue(authorization.isCancelled());
            }
            assertEquals(0, server.requestCount());
        }

        @Test
        void testCancellingTheFutureOfTheCommunicatorClosesTheConnectionToTheServer() throws Exception {
            try (ServerSocket serverSocket = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))) {
                CountDownLatch requestReceived = new CountDownLatch(1);
                CountDownLatch clientClosed = new CountDownLatch(1);
                Thread serverThread = new Thread(() -> {
                    try (Socket socket = serverSocket.accept()) {
                        InputStream input = socket.getInputStream();
                        int count = 0;
                        while (count < 4) {
                            int b = input.read();
                            if (b == -1) {
                                return;
                            }
                            count = (b == '\r' || b == '\n') ? count + 1 : 0;
                        }
                        requestReceived.countDown();
                        if (input.read() == -1) {
                            clientClosed.countDown();
                        }
                    } catch (IOException e) {
                        clientClosed.countDown();
                    }
                });
                serverThread.setDaemon(true);
                serverThread.start();

                URI endpoint = URI.create("http://localhost:" + serverSocket.getLocalPort());
                try (AsyncCommunicator communicator = Factory.createAsyncCommunicator(endpoint, new AsyncDefaultConnection(10000, 20000), asyncAuthenticator(), METADATA_PROVIDER)) {
                    CompletableFuture<?> future = communicator.get("/v1/get", null, null, Map.class, null);
                    CompletableFuture<?> direct = communicator.get("/v1/get", null, null, Map.class, null);
                    assertTrue(requestReceived.await(WAIT_SECONDS, TimeUnit.SECONDS));

                    direct.cancel(true);
                    future.cancel(true);

                    assertTrue(clientClosed.await(5, TimeUnit.SECONDS), "the socket to the server was not closed");
                }
            }
        }

        @Test
        void testTimingOutTheFutureOfTheCommunicatorClosesTheConnectionToTheServer() throws Exception {
            try (ServerSocket serverSocket = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))) {
                CountDownLatch requestReceived = new CountDownLatch(1);
                CountDownLatch clientClosed = new CountDownLatch(1);
                Thread serverThread = new Thread(() -> {
                    try (Socket socket = serverSocket.accept()) {
                        InputStream input = socket.getInputStream();
                        int count = 0;
                        while (count < 4) {
                            int b = input.read();
                            if (b == -1) {
                                return;
                            }
                            count = (b == '\r' || b == '\n') ? count + 1 : 0;
                        }
                        requestReceived.countDown();
                        if (input.read() == -1) {
                            clientClosed.countDown();
                        }
                    } catch (IOException e) {
                        clientClosed.countDown();
                    }
                });
                serverThread.setDaemon(true);
                serverThread.start();

                URI endpoint = URI.create("http://localhost:" + serverSocket.getLocalPort());
                try (AsyncCommunicator communicator = Factory.createAsyncCommunicator(endpoint, new AsyncDefaultConnection(10000, 20000), asyncAuthenticator(), METADATA_PROVIDER)) {
                    // orTimeout completes the future of the call with a TimeoutException: the request must stop too
                    CompletableFuture<?> future = TestFutures.orTimeout(communicator.get("/v1/get", null, null, Map.class, null), 300, TimeUnit.MILLISECONDS);
                    assertTrue(requestReceived.await(WAIT_SECONDS, TimeUnit.SECONDS));

                    ExecutionException failure = assertThrows(ExecutionException.class, () -> future.get(WAIT_SECONDS, TimeUnit.SECONDS));
                    assertTrue(failure.getCause() instanceof TimeoutException);

                    assertTrue(clientClosed.await(5, TimeUnit.SECONDS), "the socket to the server was not closed");
                }
            }
        }
    }

    // the connection and the authenticator

    @Nested
    class Delegation {

        @Test
        void testLoggingAndObfuscatorsGoToTheConnection() {
            AsyncConnection connection = mock(AsyncConnection.class);
            AsyncCommunicator communicator = Factory.createAsyncCommunicator(server.uri(), connection, asyncAuthenticator(), METADATA_PROVIDER);
            CommunicatorLogger logger = new CommunicatorLogger() {

                @Override
                public void log(String message) {
                    // not used
                }

                @Override
                public void log(String message, Throwable thrown) {
                    // not used
                }
            };
            BodyObfuscator bodyObfuscator = BodyObfuscator.defaultObfuscator();
            HeaderObfuscator headerObfuscator = HeaderObfuscator.defaultObfuscator();

            communicator.enableLogging(logger);
            communicator.disableLogging();
            communicator.setBodyObfuscator(bodyObfuscator);
            communicator.setHeaderObfuscator(headerObfuscator);

            verify(connection).enableLogging(logger);
            verify(connection).disableLogging();
            verify(connection).setBodyObfuscator(bodyObfuscator);
            verify(connection).setHeaderObfuscator(headerObfuscator);
        }

        @Test
        void testPoolMethodsGoToAPooledConnectionAndAreIgnoredOtherwise() {
            AsyncPooledConnection pooled = mock(AsyncPooledConnection.class);
            AsyncCommunicator communicator = Factory.createAsyncCommunicator(server.uri(), pooled, asyncAuthenticator(), METADATA_PROVIDER);

            communicator.closeIdleConnections(5, TimeUnit.SECONDS);
            communicator.closeExpiredConnections();

            verify(pooled).closeIdleConnections(5, TimeUnit.SECONDS);
            verify(pooled).closeExpiredConnections();

            AsyncConnection plain = mock(AsyncConnection.class);
            AsyncCommunicator other = Factory.createAsyncCommunicator(server.uri(), plain, asyncAuthenticator(), METADATA_PROVIDER);
            other.closeIdleConnections(5, TimeUnit.SECONDS);
            other.closeExpiredConnections();
        }

        @Test
        void testCloseClosesTheConnectionAndAnAuthenticatorThatCanBeClosed() throws Exception {
            AsyncConnection connection = mock(AsyncConnection.class);
            AtomicBoolean authenticatorClosed = new AtomicBoolean();
            class ClosableAuthenticator implements AsyncAuthenticator, java.io.Closeable {

                @Override
                public CompletableFuture<String> getAuthorization(String httpMethod, URI resourceUri, List<RequestHeader> requestHeaders) {
                    return CompletableFuture.completedFuture("x");
                }

                @Override
                public void close() {
                    authenticatorClosed.set(true);
                }
            }

            AsyncCommunicator communicator = Factory.createAsyncCommunicator(server.uri(), connection, new ClosableAuthenticator(), METADATA_PROVIDER);
            communicator.close();

            verify(connection).close();
            assertTrue(authenticatorClosed.get());
        }

        @Test
        void testMarshallerIsTheOneThatWasGiven() throws Exception {
            try (AsyncCommunicator communicator = asyncCommunicator()) {
                assertSame(DefaultMarshaller.INSTANCE, communicator.getMarshaller());
            }
        }
    }

    // the arguments of the constructor

    @Nested
    class Construct {

        @Test
        void testEverythingIsRequired() {
            AsyncConnection connection = mock(AsyncConnection.class);
            AsyncAuthenticator authenticator = asyncAuthenticator();
            URI endpoint = URI.create("https://api.example.com");

            assertThrows(IllegalArgumentException.class, () -> new AsyncCommunicator(null, connection, authenticator, METADATA_PROVIDER, DefaultMarshaller.INSTANCE));
            assertThrows(IllegalArgumentException.class, () -> new AsyncCommunicator(endpoint, null, authenticator, METADATA_PROVIDER, DefaultMarshaller.INSTANCE));
            assertThrows(IllegalArgumentException.class, () -> new AsyncCommunicator(endpoint, connection, null, METADATA_PROVIDER, DefaultMarshaller.INSTANCE));
            assertThrows(IllegalArgumentException.class, () -> new AsyncCommunicator(endpoint, connection, authenticator, null, DefaultMarshaller.INSTANCE));
            assertThrows(IllegalArgumentException.class, () -> new AsyncCommunicator(endpoint, connection, authenticator, METADATA_PROVIDER, null));
        }

        @Test
        void testEndpointCannotHaveAPathUserInfoQueryOrFragment() {
            AsyncConnection connection = mock(AsyncConnection.class);
            AsyncAuthenticator authenticator = asyncAuthenticator();

            for (String endpoint : Arrays.asList("https://api.example.com/path", "https://user@api.example.com", "https://api.example.com?a=b", "https://api.example.com#f")) {
                assertThrows(IllegalArgumentException.class,
                        () -> new AsyncCommunicator(URI.create(endpoint), connection, authenticator, METADATA_PROVIDER, DefaultMarshaller.INSTANCE), endpoint);
            }
        }

        @Test
        void testBuilder() throws Exception {
            AsyncConnection connection = mock(AsyncConnection.class);

            AsyncCommunicator communicator = new AsyncCommunicatorBuilder()
                    .withAPIEndpoint(URI.create("https://api.example.com"))
                    .withConnection(connection)
                    .withAuthenticator(asyncAuthenticator())
                    .withMetadataProvider(METADATA_PROVIDER)
                    .withMarshaller(DefaultMarshaller.INSTANCE)
                    .build();

            assertSame(DefaultMarshaller.INSTANCE, communicator.getMarshaller());
            assertThrows(IllegalArgumentException.class, () -> new AsyncCommunicatorBuilder().build());
        }
    }

    private static byte[] readFully(InputStream stream) {
        try {
            java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int len;
            while ((len = stream.read(buffer)) != -1) {
                output.write(buffer, 0, len);
            }
            return output.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
