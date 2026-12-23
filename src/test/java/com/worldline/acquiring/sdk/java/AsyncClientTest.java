package com.worldline.acquiring.sdk.java;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.worldline.acquiring.sdk.java.authentication.AsyncAuthenticator;
import com.worldline.acquiring.sdk.java.authentication.Authenticator;
import com.worldline.acquiring.sdk.java.communication.AsyncDefaultConnection;
import com.worldline.acquiring.sdk.java.communication.DefaultConnection;
import com.worldline.acquiring.sdk.java.communication.MetadataProvider;
import com.worldline.acquiring.sdk.java.communication.NotFoundException;
import com.worldline.acquiring.sdk.java.domain.UploadableFile;
import com.worldline.acquiring.sdk.java.util.TestServer;
import com.worldline.acquiring.sdk.java.v1.ApiException;
import com.worldline.acquiring.sdk.java.v1.AuthorizationException;
import com.worldline.acquiring.sdk.java.v1.PlatformException;
import com.worldline.acquiring.sdk.java.v1.ReferenceException;
import com.worldline.acquiring.sdk.java.v1.ValidationException;
import com.worldline.acquiring.sdk.java.v1.acquirer.merchant.cardpayments.GetPaymentStatusParams;
import com.worldline.acquiring.sdk.java.v1.disputedocuments.UploadDisputeDocumentRequest;
import com.worldline.acquiring.sdk.java.v1.domain.ApiBalanceInquiryRequest;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Buffer;

/**
 * Tests the generated asynchronous clients through {@link AsyncClient} on a local server, and compares them with the synchronous clients: the same call
 * sends the same request and fails with the same exception.
 */
class AsyncClientTest {

    private static final long WAIT_SECONDS = 30;
    private static final MetadataProvider METADATA_PROVIDER = new MetadataProvider("Worldline");

    private TestServer server;

    @BeforeEach
    void startServer() throws Exception {
        server = new TestServer().start().respond(json(200, "{}"));
    }

    @AfterEach
    void stopServer() throws Exception {
        server.close();
    }

    private static Function<RecordedRequest, MockResponse> json(int statusCode, String body) {
        return request -> {
            MockResponse response = TestServer.emptyResponse(statusCode);
            response.addHeader("Content-Type", "application/json");
            response.setBody(body);
            return response;
        };
    }

    private AsyncClient asyncClient() {
        AsyncAuthenticator authenticator = (httpMethod, resourceUri, requestHeaders) -> CompletableFuture.completedFuture("authorization");
        return Factory.createAsyncClient(server.uri(), new AsyncDefaultConnection(10000, 20000), authenticator, METADATA_PROVIDER);
    }

    private Client syncClient() {
        Authenticator authenticator = (httpMethod, resourceUri, requestHeaders) -> "authorization";
        return Factory.createClient(server.uri(), new DefaultConnection(10000, 20000), authenticator, METADATA_PROVIDER);
    }

    private static <T> T await(CompletableFuture<T> future) throws Exception {
        return future.get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    private static Throwable failureOf(CompletableFuture<?> future) throws Exception {
        ExecutionException exception = assertThrows(ExecutionException.class, () -> future.get(WAIT_SECONDS, TimeUnit.SECONDS));
        return exception.getCause();
    }

    @Nested
    class Calls {

        @Test
        void testPostWithJsonBodyAndResponse() throws Exception {
            server.respond(json(200, "{\"authorizationCode\":\"123456\"}"));

            try (AsyncClient client = asyncClient()) {
                String code = await(client.v1().acquirer("acq1").merchant("mer1").balanceInquiries()
                        .processBalanceInquiry(new ApiBalanceInquiryRequest().withOperationId("op1"))).getAuthorizationCode();

                assertEquals("123456", code);
            }

            RecordedRequest request = server.requests().get(0);
            assertEquals("POST", request.getMethod());
            assertEquals("/processing/v1/acq1/mer1/balance-inquiries", request.getPath());
            assertEquals("{\"operationId\":\"op1\"}", request.getBody().readUtf8());
        }

        @Test
        void testGetWithQueryAndNoBody() throws Exception {
            server.respond(json(200, "{}"));

            try (AsyncClient client = asyncClient()) {
                assertNotNull(await(client.v1().acquirer("acq1").merchant("mer1").cardPayments()
                        .getPaymentStatus("pay1", new GetPaymentStatusParams().withReturnOperations(true))));
            }

            RecordedRequest request = server.requests().get(0);
            assertEquals("GET", request.getMethod());
            assertEquals("/processing/v1/acq1/mer1/payments/pay1?returnOperations=true", request.getPath());
        }

        @Test
        void testCallWithoutResponseBody() throws Exception {
            server.respond(request -> {
                return TestServer.emptyResponse(204);
            });

            try (AsyncClient client = asyncClient()) {
                assertNull(await(client.v1().ping().ping()));
            }

            assertEquals("/services/v1/ping", server.requests().get(0).getPath());
        }

        @Test
        void testMultipartUpload() throws Exception {
            server.respond(json(200, "{}"));
            byte[] data = new byte[3000];
            Arrays.fill(data, (byte) 5);
            UploadDisputeDocumentRequest request = new UploadDisputeDocumentRequest();
            request.setFile(new UploadableFile("evidence.bin", new ByteArrayInputStream(data), "application/octet-stream", data.length));

            try (AsyncClient client = asyncClient()) {
                assertNotNull(await(client.v1().disputeDocuments().uploadDisputeDocument(request)));
            }

            RecordedRequest recorded = server.requests().get(0);
            assertEquals("POST", recorded.getMethod());
            assertTrue(Objects.requireNonNull(recorded.getHeader("Content-Type")).startsWith("multipart/form-data; boundary="));
            assertTrue(recorded.getBodySize() > data.length);
        }

        @Test
        void testBinaryDownloadWithBodyHandler() throws Exception {
            byte[] data = new byte[5000];
            Arrays.fill(data, (byte) 9);
            server.respond(request -> {
                MockResponse response = TestServer.emptyResponse(200);
                response.addHeader("Content-Type", "application/pdf");
                response.setBody(new Buffer().write(data));
                return response;
            });

            ByteArrayOutputStream received = new ByteArrayOutputStream();
            try (AsyncClient client = asyncClient()) {
                assertNull(await(client.v1().disputeDocuments().getDisputeDocument("d1", "doc1", (bodyStream, headers) -> {
                    byte[] buffer = new byte[1024];
                    int len;
                    while ((len = bodyStream.read(buffer)) != -1) {
                        received.write(buffer, 0, len);
                    }
                })));
            }

            assertArrayEquals(data, received.toByteArray());
            assertEquals("GET", server.requests().get(0).getMethod());
        }

        @Test
        void testCallAfterCloseFailsTheFuture() throws Exception {
            AsyncClient client = asyncClient();
            client.close();
            // closing is safe to repeat
            client.close();

            // the call does not throw, the future fails
            CompletableFuture<Void> future = client.v1().ping().ping();

            assertInstanceOf(IllegalStateException.class, failureOf(future));
            assertEquals(0, server.requestCount());
        }

        @Test
        void testChildClientsKeepTheirPath() throws Exception {
            try (AsyncClient client = asyncClient()) {
                await(client.v1().acquirer("a").merchant("m").balanceInquiries().processBalanceInquiry(new ApiBalanceInquiryRequest()));
                await(client.v1().acquirer("b").merchant("n").balanceInquiries().processBalanceInquiry(new ApiBalanceInquiryRequest()));
            }

            assertEquals("/processing/v1/a/m/balance-inquiries", server.requests().get(0).getPath());
            assertEquals("/processing/v1/b/n/balance-inquiries", server.requests().get(1).getPath());
        }
    }

    @Nested
    class SameAsTheSynchronousClient {

        @Test
        void testSameRequests() throws Exception {
            // ping has no response body, the other calls get an empty JSON object
            server.respond(request -> {
                assertNotNull(request.getPath());
                return request.getPath().endsWith("/ping") ? TestServer.emptyResponse(204) : json(200, "{}").apply(request);
            });
            try (Client client = syncClient()) {
                client.v1().acquirer("a").merchant("m").balanceInquiries().processBalanceInquiry(new ApiBalanceInquiryRequest().withOperationId("op"));
                client.v1().acquirer("a").merchant("m").cardPayments().getPaymentStatus("p", new GetPaymentStatusParams().withReturnOperations(false));
                client.v1().ping().ping();
            }
            try (AsyncClient client = asyncClient()) {
                await(client.v1().acquirer("a").merchant("m").balanceInquiries().processBalanceInquiry(new ApiBalanceInquiryRequest().withOperationId("op")));
                await(client.v1().acquirer("a").merchant("m").cardPayments().getPaymentStatus("p", new GetPaymentStatusParams().withReturnOperations(false)));
                await(client.v1().ping().ping());
            }

            List<RecordedRequest> requests = server.requests();
            assertEquals(6, requests.size());
            for (int i = 0; i < 3; i++) {
                RecordedRequest sync = requests.get(i);
                RecordedRequest async = requests.get(i + 3);
                assertEquals(sync.getMethod(), async.getMethod());
                assertEquals(sync.getPath(), async.getPath());
                assertEquals(sync.getBody().readUtf8(), async.getBody().readUtf8());
                assertEquals(sync.getHeader("Content-Type"), async.getHeader("Content-Type"));
            }
        }

        @Test
        void testSameExceptions() throws Exception {
            String error = "{\"type\":\"t\",\"title\":\"title\",\"status\":%d,\"detail\":\"detail\",\"instance\":\"i\"}";
            Object[][] cases = {
                    { 400, ValidationException.class }, { 403, AuthorizationException.class }, { 404, ReferenceException.class },
                    { 409, ReferenceException.class }, { 410, ReferenceException.class }, { 500, PlatformException.class },
                    { 502, PlatformException.class }, { 503, PlatformException.class }, { 418, ApiException.class },
            };
            for (Object[] testCase : cases) {
                int status = (Integer) testCase[0];
                server.respond(json(status, String.format(error, status)));

                ApiException fromSync;
                try (Client client = syncClient()) {
                    fromSync = (ApiException) assertThrows((Class<? extends Throwable>) testCase[1],
                            () -> client.v1().acquirer("a").merchant("m").balanceInquiries().processBalanceInquiry(new ApiBalanceInquiryRequest()));
                }
                ApiException fromAsync;
                try (AsyncClient client = asyncClient()) {
                    Throwable failure = failureOf(client.v1().acquirer("a").merchant("m").balanceInquiries().processBalanceInquiry(new ApiBalanceInquiryRequest()));
                    fromAsync = assertInstanceOf(ApiException.class, failure);
                }

                assertEquals(testCase[1], fromAsync.getClass());
                assertEquals(fromSync.getStatusCode(), fromAsync.getStatusCode());
                assertEquals(fromSync.getTitle(), fromAsync.getTitle());
                assertEquals(fromSync.getDetail(), fromAsync.getDetail());
                assertEquals(fromSync.getResponseBody(), fromAsync.getResponseBody());
                assertEquals(fromSync.getMessage(), fromAsync.getMessage());
            }
        }

        @Test
        void testNotJsonNotFoundIsANotFoundException() throws Exception {
            server.respond(request -> {
                MockResponse response = TestServer.emptyResponse(404);
                response.addHeader("Content-Type", "text/html");
                response.setBody("<html>not found</html>");
                return response;
            });

            try (AsyncClient client = asyncClient()) {
                Throwable failure = failureOf(client.v1().ping().ping());

                assertInstanceOf(NotFoundException.class, failure);
            }
        }

        @Test
        void testErrorOfADownloadIsMappedToo() throws Exception {
            server.respond(json(404, "{\"title\":\"gone\",\"status\":404}"));

            try (AsyncClient client = asyncClient()) {
                Throwable failure = failureOf(client.v1().disputeDocuments().getDisputeDocument("d", "x", (bodyStream, headers) -> { }));

                assertInstanceOf(ReferenceException.class, failure);
            }
        }
    }

    @Nested
    class Structure {

        private final Path classes = locateClasses();

        private Path locateClasses() {
            try {
                return Paths.get(Client.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        private List<Class<?>> clientClasses() throws Exception {
            List<Class<?>> result = new ArrayList<>();
            try (Stream<Path> files = Files.walk(classes)) {
                for (Path file : files.filter(f -> f.toString().endsWith("Client.class")).collect(Collectors.toList())) {
                    String relative = classes.relativize(file).toString();
                    String name = relative.substring(0, relative.length() - ".class".length()).replace(java.io.File.separatorChar, '.');
                    result.add(Class.forName(name));
                }
            }
            return result;
        }

        @Test
        void testEverySynchronousClientHasAnAsynchronousTwinWithTheSameMethods() throws Exception {
            int checked = 0;
            for (Class<?> sync : clientClasses()) {
                if (sync.getSimpleName().startsWith("Async")) {
                    continue;
                }
                String asyncName = sync.getPackage().getName() + ".Async" + sync.getSimpleName();
                Class<?> async = Class.forName(asyncName);
                checked++;

                TreeMap<String, Method> syncMethods = publicOperations(sync);
                TreeMap<String, Method> asyncMethods = publicOperations(async);
                assertEquals(syncMethods.keySet(), asyncMethods.keySet(), sync.getName());

                for (String signature : syncMethods.keySet()) {
                    Class<?> syncReturn = syncMethods.get(signature).getReturnType();
                    Method asyncMethod = asyncMethods.get(signature);
                    Class<?> asyncReturn = asyncMethod.getReturnType();
                    if (syncReturn.getSimpleName().endsWith("Client")) {
                        // the accessor of a child client gives the asynchronous twin
                        assertEquals("Async" + syncReturn.getSimpleName(), asyncReturn.getSimpleName(), signature);
                    } else if (sync.getSimpleName().equals("Client")) {
                        // the root client also manages the connection and the logging, which does not wait for anything: the same in both
                        assertEquals(syncReturn, asyncReturn, signature);
                    } else {
                        assertEquals(CompletableFuture.class, asyncReturn, signature);
                        String result = ((ParameterizedType) asyncMethod.getGenericReturnType()).getActualTypeArguments()[0].getTypeName();
                        assertEquals(syncReturn == void.class ? "java.lang.Void" : syncReturn.getName(), result, signature);
                    }
                }
            }
            assertTrue(checked > 10, "checked " + checked);
        }

        private TreeMap<String, Method> publicOperations(Class<?> client) {
            TreeMap<String, Method> result = new TreeMap<>();
            for (Method method : client.getDeclaredMethods()) {
                if (Modifier.isPublic(method.getModifiers()) && !method.isSynthetic()) {
                    String parameters = Arrays.stream(method.getParameterTypes()).map(Class::getName).collect(Collectors.joining(","));
                    result.put(method.getName() + "(" + parameters + ")", method);
                }
            }
            return result;
        }
    }
}
