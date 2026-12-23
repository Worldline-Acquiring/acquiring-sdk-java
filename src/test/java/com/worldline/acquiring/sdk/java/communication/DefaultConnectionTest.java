package com.worldline.acquiring.sdk.java.communication;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPOutputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import com.worldline.acquiring.sdk.java.BodyHandler;
import com.worldline.acquiring.sdk.java.Communicator;
import com.worldline.acquiring.sdk.java.CommunicatorConfiguration;
import com.worldline.acquiring.sdk.java.Factory;
import com.worldline.acquiring.sdk.java.ProxyConfiguration;
import com.worldline.acquiring.sdk.java.authentication.Authenticator;
import com.worldline.acquiring.sdk.java.domain.UploadableFile;
import com.worldline.acquiring.sdk.java.logging.BodyObfuscator;
import com.worldline.acquiring.sdk.java.logging.CommunicatorLogger;
import com.worldline.acquiring.sdk.java.logging.HeaderObfuscator;
import com.worldline.acquiring.sdk.java.util.ResponseHeaderMatcher;
import com.worldline.acquiring.sdk.java.util.TestCertificate;
import com.worldline.acquiring.sdk.java.util.TestServer;
import com.worldline.acquiring.sdk.java.util.TlsSupport;
import com.worldline.acquiring.sdk.java.util.Wire;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;
import okio.Buffer;

/**
 * Tests the connection through its public API only: the requests it sends and what it does with the responses, on a local server. Nothing here depends on
 * the HTTP client library that the connection uses.
 */
class DefaultConnectionTest {

    private static final int CONNECT_TIMEOUT = 10000;
    private static final int SOCKET_TIMEOUT  = 20000;

    private static final ResponseHandler<Integer> STATUS_CODE = (statusCode, bodyStream, headers) -> {
        readFully(bodyStream);
        return statusCode;
    };

    private static final ResponseHandler<String> BODY = (statusCode, bodyStream, headers) -> new String(readFully(bodyStream), StandardCharsets.UTF_8);

    // utility methods shared by the nested classes

    private static byte[] readFully(InputStream stream) {
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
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

    /**
     * @return The class names of the exception and of its causes, to record what the HTTP client library reports.
     */
    private static String causes(Throwable throwable) {
        StringBuilder result = new StringBuilder();
        for (Throwable current = throwable; current != null; current = current.getCause()) {
            if (result.length() > 0) {
                result.append(" <- ");
            }
            result.append(current.getClass().getName()).append(": ").append(current.getMessage());
        }
        return result.toString();
    }

    private static String date() {
        return ZonedDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.RFC_1123_DATE_TIME);
    }

    // The order in which the headers are added is the order on the wire, and the logging tests compare the logged headers in that order.

    private static Function<RecordedRequest, MockResponse> voidResponse() {
        return request -> {
            MockResponse response = TestServer.emptyResponse(204);
            response.addHeader("Dummy", "");
            response.addHeader("Date", date());
            return response;
        };
    }

    private static Function<RecordedRequest, MockResponse> jsonResponse(String resource, int statusCode) {
        return jsonResponse(resource, statusCode, Collections.emptyMap());
    }

    private static Function<RecordedRequest, MockResponse> jsonResponse(String resource, int statusCode, Map<String, String> additionalHeaders) {
        return contentResponse(resource, statusCode, "application/json", additionalHeaders);
    }

    private static Function<RecordedRequest, MockResponse> htmlResponse() {
        return contentResponse("notFound.html", 404, "text/html", Collections.emptyMap());
    }

    private static Function<RecordedRequest, MockResponse> contentResponse(String resource, int statusCode, String contentType, Map<String, String> additionalHeaders) {
        return request -> {
            try {
                MockResponse response = TestServer.emptyResponse(statusCode);
                response.addHeader("Content-Type", contentType);
                response.addHeader("Dummy", "");
                additionalHeaders.forEach(response::addHeader);
                response.addHeader("Date", date());
                response.setBody(new Buffer().write(TestServer.readResource(DefaultConnectionTest.class, resource)));
                return response;
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        };
    }

    private static Function<RecordedRequest, MockResponse> binaryResponse(byte[] data) {
        return request -> {
            MockResponse response = TestServer.emptyResponse(200);
            response.addHeader("Content-Type", "application/octet-stream");
            response.addHeader("Dummy", "");
            response.addHeader("Date", date());
            response.setBody(new Buffer().write(data));
            return response;
        };
    }

    private static Function<RecordedRequest, MockResponse> plainResponse(int statusCode, String body) {
        return request -> {
            MockResponse response = TestServer.emptyResponse(statusCode);
            response.addHeader("Content-Type", "text/plain");
            response.addHeader("Date", date());
            response.setBody(body);
            return response;
        };
    }

    private static Function<RecordedRequest, MockResponse> delayed(Function<RecordedRequest, MockResponse> handler, int millis) {
        return request -> {
            try {
                Thread.sleep(millis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return handler.apply(request);
        };
    }

    private static List<RequestHeader> headers(String... namesAndValues) {
        List<RequestHeader> result = new ArrayList<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            result.add(new RequestHeader(namesAndValues[i], namesAndValues[i + 1]));
        }
        return result;
    }

    private static final class TestLogger implements CommunicatorLogger {

        private final List<TestLoggerEntry> entries = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void log(String message) {
            log(message, null);
        }

        @Override
        public void log(String message, Throwable thrown) {
            entries.add(new TestLoggerEntry(message, thrown));
        }
    }

    private static final class TestLoggerEntry {

        private final String message;
        private final Throwable thrown;

        TestLoggerEntry(String message, Throwable thrown) {
            this.message = message;
            this.thrown = thrown;
        }
    }

    private static final class ThrowingLogger implements CommunicatorLogger {

        private final AtomicInteger calls = new AtomicInteger();

        @Override
        public void log(String message) {
            log(message, null);
        }

        @Override
        public void log(String message, Throwable thrown) {
            calls.incrementAndGet();
            throw new IllegalStateException("the logger is broken");
        }
    }

    // the logging of the connection

    @Nested
    class Logging {

        private TestServer server;

        @BeforeEach
        void setup() throws Exception {
            server = new TestServer().start();
        }

        @AfterEach
        void shutdown() throws Exception {
            server.close();
        }

        @Test
        void testGetWithoutQueryParams() throws Exception {
            TestLogger logger = new TestLogger();

            server.respond(jsonResponse("getWithoutQueryParams.json", 200));

            try (Communicator communicator = createCommunicator()) {
                communicator.enableLogging(logger);

                Map<?, ?> response = communicator.get("v1/get", null, null, Map.class, null);

                assertNotNull(response);
                assertEquals("OK", response.get("result"));
            }

            assertEquals(2, logger.entries.size());

            TestLoggerEntry requestEntry = logger.entries.get(0);

            assertNotNull(requestEntry.message);
            assertNull(requestEntry.thrown);

            TestLoggerEntry responseEntry = logger.entries.get(1);

            assertNotNull(responseEntry.message);
            assertNull(responseEntry.thrown);

            assertRequestAndResponse(requestEntry.message, responseEntry.message, "getWithoutQueryParams");
        }

        @Test
        void testGetWithQueryParams() throws Exception {
            TestLogger logger = new TestLogger();

            server.respond(jsonResponse("getWithQueryParams.json", 200));

            try (Communicator communicator = createCommunicator()) {
                communicator.enableLogging(logger);

                ParamRequest params = () -> Arrays.asList(
                        new RequestParam("source", "EUR"),
                        new RequestParam("target", "USD"),
                        new RequestParam("amount", "1000"));

                Map<?, ?> response = communicator.get("v1/get", null, params, Map.class, null);

                assertNotNull(response);
                assertEquals(4547504D, response.get("convertedAmount"));
            }

            assertEquals(2, logger.entries.size());

            TestLoggerEntry requestEntry = logger.entries.get(0);

            assertNotNull(requestEntry.message);
            assertNull(requestEntry.thrown);

            TestLoggerEntry responseEntry = logger.entries.get(1);

            assertNotNull(responseEntry.message);
            assertNull(responseEntry.thrown);

            assertRequestAndResponse(requestEntry.message, responseEntry.message, "getWithQueryParams");
        }

        @Test
        void testDeleteWithVoidResponse() throws Exception {
            TestLogger logger = new TestLogger();

            server.respond(voidResponse());

            try (Communicator communicator = createCommunicator()) {
                communicator.enableLogging(logger);

                communicator.delete("/v1/void", null, null, Void.class, null);
            }

            assertEquals(2, logger.entries.size());

            TestLoggerEntry requestEntry = logger.entries.get(0);

            assertNotNull(requestEntry.message);
            assertNull(requestEntry.thrown);

            TestLoggerEntry responseEntry = logger.entries.get(1);

            assertNotNull(responseEntry.message);
            assertNull(responseEntry.thrown);

            assertRequestAndResponse(requestEntry.message, responseEntry.message, "deleteWithVoidResponse");
        }

        @Test
        void testPostWithCreatedResponse() throws Exception {
            TestLogger logger = new TestLogger();

            server.respond(jsonResponse("postWithCreatedResponse.json", 201,
                    Collections.singletonMap("Location", "http://localhost/v1/created/000000123410000595980000100001")));

            try (Communicator communicator = createCommunicator()) {
                communicator.enableLogging(logger);
                communicator.setBodyObfuscator(BodyObfuscator.custom()
                        .obfuscateAll("cardSecurityCode")
                        .obfuscateAllButLast(4, "expiryDate")
                        .build());

                Map<String, Object> card = new LinkedHashMap<>();
                card.put("cardSecurityCode", "123");
                card.put("cardNumber", "1234567890123456");
                card.put("expiryDate", "122024");

                Map<String, Object> request = new LinkedHashMap<>();
                request.put("card", card);

                Map<?, ?> response = communicator.post("/v1/created", null, null, request, Map.class, null);

                assertNotNull(response);
                Map<?, ?> payment = assertInstanceOf(Map.class, response.get("payment"));
                assertEquals("000000123410000595980000100001", payment.get("id"));
                assertEquals("PENDING_APPROVAL", payment.get("status"));
            }

            assertEquals(2, logger.entries.size());

            TestLoggerEntry requestEntry = logger.entries.get(0);

            assertNotNull(requestEntry.message);
            assertNull(requestEntry.thrown);

            TestLoggerEntry responseEntry = logger.entries.get(1);

            assertNotNull(responseEntry.message);
            assertNull(responseEntry.thrown);

            assertRequestAndResponse(requestEntry.message, responseEntry.message, "postWithCreatedResponse");
        }

        @Test
        void testPostWithBadRequestResponse() throws Exception {
            // an exception is thrown after logging the response

            TestLogger logger = new TestLogger();

            server.respond(jsonResponse("postWithBadRequestResponse.json", 400));

            try (Communicator communicator = createCommunicator()) {
                communicator.enableLogging(logger);
                communicator.setBodyObfuscator(BodyObfuscator.custom()
                        .obfuscateAll("cardSecurityCode")
                        .obfuscateAllButLast(4, "expiryDate")
                        .build());

                Map<String, Object> card = new LinkedHashMap<>();
                card.put("cardSecurityCode", "123");
                card.put("cardNumber", "1234567890123456");
                card.put("expiryDate", "122024");

                Map<String, Object> request = new LinkedHashMap<>();
                request.put("card", card);

                assertThrows(ResponseException.class, () -> communicator.post("/v1/bad-request", null, null, request, Map.class, null));
            }

            assertEquals(2, logger.entries.size());

            TestLoggerEntry requestEntry = logger.entries.get(0);

            assertNotNull(requestEntry.message);
            assertNull(requestEntry.thrown);

            TestLoggerEntry responseEntry = logger.entries.get(1);

            assertNotNull(responseEntry.message);
            assertNull(responseEntry.thrown);

            assertRequestAndResponse(requestEntry.message, responseEntry.message, "postWithBadRequestResponse");
        }

        @Test
        void testBinaryRequestWithKnownLength() throws Exception {
            TestLogger logger = new TestLogger();

            byte[] data = new byte[1024];
            new Random().nextBytes(data);

            UploadableFile file = new UploadableFile("dummyFile", new ByteArrayInputStream(data), "application/octetstream", data.length);

            MultipartFormDataObject multipart = new MultipartFormDataObject();
            multipart.addFile("file", file);

            server.respond(voidResponse());

            try (Communicator communicator = createCommunicator()) {
                communicator.enableLogging(logger);

                communicator.post("/binaryRequest", new ArrayList<>(), null, multipart, Void.class, null);
            }

            assertEquals(2, logger.entries.size());

            TestLoggerEntry requestEntry = logger.entries.get(0);

            assertNotNull(requestEntry.message);
            assertNull(requestEntry.thrown);

            TestLoggerEntry responseEntry = logger.entries.get(1);

            assertNotNull(responseEntry.message);
            assertNull(responseEntry.thrown);

            assertRequestAndResponse(requestEntry.message, responseEntry.message, "binaryRequest");

            assertThat(requestEntry.message, containsString("Content-Length="));
            assertThat(requestEntry.message, not(containsString("Transfer-Encoding=\"chunked\"")));
        }

        @Test
        void testBinaryRequestWithUnknownLength() throws Exception {
            TestLogger logger = new TestLogger();

            byte[] data = new byte[1024];
            new Random().nextBytes(data);

            UploadableFile file = new UploadableFile("dummyFile", new ByteArrayInputStream(data), "application/octetstream");

            MultipartFormDataObject multipart = new MultipartFormDataObject();
            multipart.addFile("file", file);

            server.respond(voidResponse());

            try (Communicator communicator = createCommunicator()) {
                communicator.enableLogging(logger);

                communicator.post("/binaryRequest", new ArrayList<>(), null, multipart, Void.class, null);
            }

            assertEquals(2, logger.entries.size());

            TestLoggerEntry requestEntry = logger.entries.get(0);

            assertNotNull(requestEntry.message);
            assertNull(requestEntry.thrown);

            TestLoggerEntry responseEntry = logger.entries.get(1);

            assertNotNull(responseEntry.message);
            assertNull(responseEntry.thrown);

            assertRequestAndResponse(requestEntry.message, responseEntry.message, "binaryRequest");

            assertThat(requestEntry.message, not(containsString("Content-Length=")));
            assertThat(requestEntry.message, containsString("Transfer-Encoding=\"chunked\""));
        }

        @Test
        void testBinaryResponse() throws Exception {
            URI uri = server.uri().resolve("/binaryContent");

            TestLogger logger = new TestLogger();

            byte[] data = new byte[1024];
            new Random().nextBytes(data);

            server.respond(binaryResponse(data));

            // also test that the response handler is called correctly
            ResponseHandler<?> responseHandler = (statusCode, bodyStream, headers) -> {
                ByteArrayOutputStream output = new ByteArrayOutputStream(data.length);
                try {
                    byte[] buffer = new byte[data.length];
                    int len;
                    while ((len = bodyStream.read(buffer)) != -1) {
                        output.write(buffer, 0, len);
                    }
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }

                assertEquals(200, statusCode);
                assertArrayEquals(data, output.toByteArray());
                assertThat(headers, hasItems(
                        new ResponseHeaderMatcher("Dummy", ""),
                        new ResponseHeaderMatcher("Content-Type", "application/octet-stream"),
                        new ResponseHeaderMatcher("Content-Length", "1024")
                ));

                return null;
            };

            try (Connection connection = createConnection()) {
                connection.enableLogging(logger);

                connection.get(uri, new ArrayList<>(), responseHandler);
            }

            assertEquals(2, logger.entries.size());

            TestLoggerEntry requestEntry = logger.entries.get(0);

            assertNotNull(requestEntry.message);
            assertNull(requestEntry.thrown);

            TestLoggerEntry responseEntry = logger.entries.get(1);

            assertNotNull(responseEntry.message);
            assertNull(responseEntry.thrown);

            assertRequestAndResponse(requestEntry.message, responseEntry.message, "binaryResponse");
        }

        @Test
        void testVoidContent() throws Exception {
            TestLogger logger = new TestLogger();

            server.respond(voidResponse());

            // also test that the body handler is called correctly
            BodyHandler bodyHandler = (bodyStream, headers) -> assertEquals(-1, bodyStream.read());

            try (Communicator communicator = createCommunicator()) {
                communicator.enableLogging(logger);

                communicator.delete("/v1/void", null, null, bodyHandler, null);
            }

            assertEquals(2, logger.entries.size());

            TestLoggerEntry requestEntry = logger.entries.get(0);

            assertNotNull(requestEntry.message);
            assertNull(requestEntry.thrown);

            TestLoggerEntry responseEntry = logger.entries.get(1);

            assertNotNull(responseEntry.message);
            assertNull(responseEntry.thrown);

            assertRequestAndResponse(requestEntry.message, responseEntry.message, "deleteWithVoidResponse");
        }

        @Test
        void testUnknownServerError() throws Exception {
            // reuse the request from getWithoutQueryParams
            TestLogger logger = new TestLogger();

            server.respond(jsonResponse("unknownServerError.json", 500));

            try (Communicator communicator = createCommunicator()) {
                communicator.enableLogging(logger);

                assertThrows(ResponseException.class, () -> communicator.get("v1/get", null, null, Map.class, null));
            }

            assertEquals(2, logger.entries.size());

            TestLoggerEntry requestEntry = logger.entries.get(0);

            assertNotNull(requestEntry.message);
            assertNull(requestEntry.thrown);

            TestLoggerEntry responseEntry = logger.entries.get(1);

            assertNotNull(responseEntry.message);
            assertNull(responseEntry.thrown);

            assertRequestAndResponse(requestEntry.message, responseEntry.message, "getWithoutQueryParams", "unknownServerError");
        }

        @Test
        void testNonJson() throws Exception {
            // reuse the request from getWithoutQueryParams
            TestLogger logger = new TestLogger();

            server.respond(htmlResponse());

            try (Communicator communicator = createCommunicator()) {
                communicator.enableLogging(logger);

                assertThrows(NotFoundException.class, () -> communicator.get("v1/get", null, null, Map.class, null));
            }

            assertEquals(2, logger.entries.size());

            TestLoggerEntry requestEntry = logger.entries.get(0);

            assertNotNull(requestEntry.message);
            assertNull(requestEntry.thrown);

            TestLoggerEntry responseEntry = logger.entries.get(1);

            assertNotNull(responseEntry.message);
            assertNull(responseEntry.thrown);

            assertRequestAndResponse(requestEntry.message, responseEntry.message, "getWithoutQueryParams", "notFound");
        }

        @Test
        void testReadTimeout() throws Exception {
            // an exception is thrown before logging the response

            // reuse the request from getWithoutQueryParams
            TestLogger logger = new TestLogger();

            server.respond(delayed(htmlResponse(), 100));

            try (Communicator communicator = createCommunicator(1000, 10)) {
                communicator.enableLogging(logger);

                assertThrows(CommunicationException.class, () -> communicator.get("v1/get", null, null, Map.class, null));
            }

            assertEquals(2, logger.entries.size());

            TestLoggerEntry requestEntry = logger.entries.get(0);

            assertNotNull(requestEntry.message);
            assertNull(requestEntry.thrown);

            TestLoggerEntry errorEntry = logger.entries.get(1);

            assertNotNull(errorEntry.message);
            assertNotNull(errorEntry.thrown);

            assertRequestAndError(requestEntry.message, errorEntry.message);

            assertEquals(SocketTimeoutException.class, errorEntry.thrown.getClass());
        }

        @Test
        void testLogRequestOnly() throws Exception {
            // logging is disabled after the request is logged but before the response is logged

            // reuse the request and response from getWithoutQueryParams
            TestLogger logger = new TestLogger();

            try (Communicator communicator = createCommunicator()) {
                communicator.enableLogging(logger);

                Function<RecordedRequest, MockResponse> response = jsonResponse("getWithoutQueryParams.json", 200);
                server.respond(request -> {
                    communicator.disableLogging();
                    return response.apply(request);
                });

                Map<?, ?> result = communicator.get("v1/get", null, null, Map.class, null);

                assertNotNull(result);
                assertEquals("OK", result.get("result"));
            }

            assertEquals(1, logger.entries.size());

            TestLoggerEntry requestEntry = logger.entries.get(0);

            assertNotNull(requestEntry.message);
            assertNull(requestEntry.thrown);

            assertRequest(requestEntry.message, "getWithoutQueryParams");
        }

        @Test
        void testLogResponseOnly() throws Exception {
            // logging is enabled after the request is logged but before the response is logged

            // reuse the request and response from getWithoutQueryParams
            TestLogger logger = new TestLogger();

            try (Communicator communicator = createCommunicator()) {
                Function<RecordedRequest, MockResponse> response = jsonResponse("getWithoutQueryParams.json", 200);
                server.respond(request -> {
                    communicator.enableLogging(logger);
                    return response.apply(request);
                });

                Map<?, ?> result = communicator.get("v1/get", null, null, Map.class, null);

                assertNotNull(result);
                assertEquals("OK", result.get("result"));
            }

            assertEquals(1, logger.entries.size());

            TestLoggerEntry responseEntry = logger.entries.get(0);

            assertNotNull(responseEntry.message);
            assertNull(responseEntry.thrown);

            assertResponse(responseEntry.message);
        }

        @Test
        void testLogErrorOnly() throws Exception {
            // logging is enabled after the request is logged but before the error is logged

            // reuse the request from getWithoutQueryParams
            TestLogger logger = new TestLogger();

            try (Communicator communicator = createCommunicator(1000, 100)) {
                Function<RecordedRequest, MockResponse> response = delayed(htmlResponse(), 200);
                server.respond(request -> {
                    communicator.enableLogging(logger);
                    return response.apply(request);
                });

                assertThrows(CommunicationException.class, () -> communicator.get("v1/get", null, null, Map.class, null));
            }

            assertEquals(1, logger.entries.size());

            TestLoggerEntry errorEntry = logger.entries.get(0);

            assertNotNull(errorEntry.message);
            assertNotNull(errorEntry.thrown);

            assertError(errorEntry.message);

            assertEquals(SocketTimeoutException.class, errorEntry.thrown.getClass());
        }

        @Test
        void testCustomObfuscators() throws Exception {
            TestLogger logger = new TestLogger();

            server.respond(request -> {
                MockResponse response = TestServer.emptyResponse(200);
                response.addHeader("Content-Type", "application/json");
                response.addHeader("X-Secret", "response-secret");
                response.addHeader("Date", date());
                response.setBody("{\"secret\":\"response-secret\",\"other\":\"response-visible\"}");
                return response;
            });

            try (DefaultConnection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.enableLogging(logger);
                connection.setHeaderObfuscator(HeaderObfuscator.custom().obfuscateAll("X-Secret").build());
                connection.setBodyObfuscator(BodyObfuscator.custom().obfuscateAll("secret").build());

                String body = "{\"secret\":\"request-secret\",\"other\":\"request-visible\"}";
                connection.post(server.uri().resolve("/v1/post"), headers("X-Secret", "request-secret"), body, STATUS_CODE);
            }

            assertEquals(2, logger.entries.size());
            String request = logger.entries.get(0).message;
            String response = logger.entries.get(1).message;

            assertThat(request, containsString("X-Secret=\"" + stars("request-secret") + "\""));
            assertThat(request, containsString("\"secret\":\"" + stars("request-secret") + "\""));
            assertThat(request, containsString("request-visible"));
            assertThat(request, not(containsString("request-secret")));

            assertThat(response, containsString("X-Secret=\"" + stars("response-secret") + "\""));
            assertThat(response, containsString("\"secret\":\"" + stars("response-secret") + "\""));
            assertThat(response, containsString("response-visible"));
            assertThat(response, not(containsString("response-secret")));
        }

        @Test
        void testLoggerThatThrowsDoesNotReplaceTheErrorOfTheCall() throws Exception {
            ThrowingLogger throwingLogger = new ThrowingLogger();
            URI refused = refusedUri();

            try (DefaultConnection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.enableLogging(throwingLogger);

                // the error of the call is reported, and not the one of the logger
                CommunicationException exception = assertThrows(CommunicationException.class, () -> connection.get(refused, null, STATUS_CODE));
                assertInstanceOf(java.net.ConnectException.class, exception.getCause());
            }

            // the error of the call was given to the logger, which threw an exception
            assertTrue(throwingLogger.calls.get() >= 1, "logger calls: " + throwingLogger.calls.get());
        }

        private URI refusedUri() throws java.io.IOException {
            try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
                return URI.create("http://localhost:" + socket.getLocalPort() + "/v1/get");
            }
        }

        @Test
        void testLoggerThatThrowsDoesNotFailTheCall() throws Exception {
            ThrowingLogger throwingLogger = new ThrowingLogger();

            server.respond(plainResponse(200, "ok"));

            try (DefaultConnection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.enableLogging(throwingLogger);

                // the platform has processed the request: the result must not get lost because of the logger
                assertEquals(200, connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
            }

            assertEquals(1, server.requestCount());
            // the request and the response, and for each the message that it could not be logged
            assertEquals(4, throwingLogger.calls.get());
        }

        @Test
        void testLoggingCanBeSwitchedOffAndOn() throws Exception {
            TestLogger logger = new TestLogger();

            server.respond(plainResponse(200, "ok"));

            try (DefaultConnection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE);
                assertEquals(0, logger.entries.size());

                connection.enableLogging(logger);
                connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE);
                assertEquals(2, logger.entries.size());

                connection.disableLogging();
                connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE);
                assertEquals(2, logger.entries.size());

                assertThrows(IllegalArgumentException.class, () -> connection.enableLogging(null));
                assertThrows(IllegalArgumentException.class, () -> connection.setBodyObfuscator(null));
                assertThrows(IllegalArgumentException.class, () -> connection.setHeaderObfuscator(null));
            }
        }

        private String stars(String value) {
            char[] stars = new char[value.length()];
            Arrays.fill(stars, '*');
            return new String(stars);
        }

        // assertion utility methods

        private void assertRequestAndResponse(String requestMessage, String responseMessage, String resourcePrefix) throws IOException {
            assertRequestAndResponse(requestMessage, responseMessage, resourcePrefix, resourcePrefix);
        }

        private void assertRequestAndResponse(String requestMessage, String responseMessage, String requestResourcePrefix, String responseResourcePrefix) throws IOException {
            String requestId = assertRequest(requestMessage, requestResourcePrefix);
            assertResponse(responseMessage, responseResourcePrefix, requestId);
        }

        private void assertRequestAndError(String requestMessage, String errorMessage) throws IOException {
            String requestId = assertRequest(requestMessage, "getWithoutQueryParams");
            assertError(errorMessage, requestId);
        }

        private String assertRequest(String requestMessage, String resourcePrefix) throws IOException {
            String requestResource = resourcePrefix + ".request";

            Pattern requestPattern = Pattern.compile(normalizeLineBreaks(readResource(requestResource)), Pattern.DOTALL);

            Matcher requestMatcher = requestPattern.matcher(normalizeLineBreaks(requestMessage));
            assertTrue(requestMatcher.matches(), "request message '" + requestMessage + "' does not match pattern " + requestPattern);

            return requestMatcher.group(1);
        }

        private void assertResponse(String responseMessage) throws IOException {
            assertResponse(responseMessage, "getWithoutQueryParams", null);
        }

        private String assertResponse(String responseMessage, String resourcePrefix, String requestId) throws IOException {
            String responseResource = resourcePrefix + ".response";
            Pattern responsePattern = Pattern.compile(normalizeLineBreaks(readResource(responseResource)), Pattern.DOTALL);

            Matcher responseMatcher = responsePattern.matcher(normalizeLineBreaks(responseMessage));
            assertTrue(responseMatcher.matches(), "response message '" + responseMessage + "' does not match pattern " + responsePattern);

            String responseRequestId = responseMatcher.group(1);
            if (requestId != null) {
                assertEquals(requestId, responseRequestId,
                        "response requestId '" + responseRequestId + "' does not match request requestId '" + requestId + "'");
            } else {
                requestId = responseRequestId;
            }

            return requestId;
        }

        private void assertError(String errorMessage) throws IOException {
            assertError(errorMessage, null);
        }

        private String assertError(String errorMessage, String requestId) throws IOException {
            String errorResource = "generic.error";
            Pattern errorPattern = Pattern.compile(normalizeLineBreaks(readResource(errorResource)), Pattern.DOTALL);

            Matcher errorMatcher = errorPattern.matcher(normalizeLineBreaks(errorMessage));
            assertTrue(errorMatcher.matches(), "error message '" + errorMessage + "' does not match pattern " + errorPattern);

            String errorRequestId = errorMatcher.group(1);
            if (requestId != null) {
                assertEquals(requestId, errorRequestId,
                        "error requestId '" + errorRequestId + "' does not match earlier requestId '" + requestId + "'");
            } else {
                requestId = errorRequestId;
            }

            return requestId;
        }

        // general utility methods

        private Connection createConnection() {
            return new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT);
        }

        private Communicator createCommunicator() {
            return createCommunicator(CONNECT_TIMEOUT, SOCKET_TIMEOUT);
        }

        @SuppressWarnings("resource")
        private Communicator createCommunicator(int connectTimeout, int socketTimeout) {
            Connection connection = new DefaultConnection(connectTimeout, socketTimeout);
            Authenticator authenticator = (httpMethod, resourceUri, requestHeaders) -> "ignored";
            MetadataProvider metadataProvider = new MetadataProvider("Worldline");
            return Factory.createCommunicator(server.uri(), connection, authenticator, metadataProvider);
        }

        private String readResource(String resource) throws IOException {
            StringBuilder result = new StringBuilder();
            try (Reader reader = new InputStreamReader(Objects.requireNonNull(getClass().getResourceAsStream(resource)), StandardCharsets.UTF_8)) {
                char[] buffer = new char[4096];
                int len;
                while ((len = reader.read(buffer)) != -1) {
                    result.append(buffer, 0, len);
                }
            }
            return result.toString();
        }

        private String normalizeLineBreaks(String value) {
            // Normalize line breaks to always use the same, regardless of the operating system
            return value.replace("\r", "");
        }
    }

    // the settings of the connection, seen through the server

    @Nested
    class Settings {

        private TestServer server;

        @BeforeEach
        void setup() throws Exception {
            server = new TestServer().start().respond(plainResponse(200, "ok"));
        }

        @AfterEach
        void shutdown() throws Exception {
            server.close();
        }

        @Test
        void testConstructWithoutBuilder() throws Exception {
            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                assertEquals(200, connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
            }

            assertEquals(1, server.requestCount());
        }

        @Test
        void testConstructWithMinimalBuilder() throws Exception {
            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).build()) {
                assertEquals(200, connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
            }

            assertEquals(1, server.requestCount());
        }

        @Test
        void testConnectionsAreReusedByDefault() throws Exception {
            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).build()) {
                for (int i = 0; i < 3; i++) {
                    assertEquals(200, connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
                }
            }

            // all three requests travelled over the same socket
            assertEquals(Arrays.asList(0, 1, 2), sequenceNumbers());
        }

        @Test
        void testConnectionReuseOn() throws Exception {
            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withConnectionReuse(true).build()) {
                for (int i = 0; i < 3; i++) {
                    assertEquals(200, connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
                }
            }

            assertEquals(Arrays.asList(0, 1, 2), sequenceNumbers());
        }

        @Test
        void testConnectionReuseOff() throws Exception {
            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withConnectionReuse(false).build()) {
                for (int i = 0; i < 3; i++) {
                    assertEquals(200, connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
                }
            }

            // every request opened its own socket
            assertEquals(Arrays.asList(0, 0, 0), sequenceNumbers());
        }

        @Test
        void testCloseIdleConnections() throws Exception {
            try (PooledConnection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).build()) {
                assertEquals(200, connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));

                connection.closeIdleConnections(0, TimeUnit.MILLISECONDS);

                assertEquals(200, connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
            }

            // the idle socket was closed, so the second request needed a new one
            assertEquals(Arrays.asList(0, 0), sequenceNumbers());
        }

        @Test
        void testNegativeIdleTimeClosesAllIdleConnections() throws Exception {
            // like with the previous HTTP client, a negative idle time closes all idle connections
            try (PooledConnection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).build()) {
                assertEquals(200, connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));

                connection.closeIdleConnections(-1, TimeUnit.MILLISECONDS);

                assertEquals(200, connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
            }

            assertEquals(Arrays.asList(0, 0), sequenceNumbers());
        }

        @Test
        void testNegativeTimeoutsMeanNoTimeout() throws Exception {
            // the previous HTTP client accepted a negative timeout, as 'undefined'
            try (Connection connection = new DefaultConnectionBuilder(-1, -1).build()) {
                assertEquals(200, connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
            }
        }

        @Test
        void testCloseExpiredConnections() throws Exception {
            server.respond(request -> {
                MockResponse response = plainResponse(200, "ok").apply(request);
                response.addHeader("Keep-Alive", "timeout=1");
                return response;
            });

            try (PooledConnection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).build()) {
                assertEquals(200, connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));

                Thread.sleep(1500);
                connection.closeExpiredConnections();

                assertEquals(200, connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
            }

            // the first socket expired after the Keep-Alive time of the server, so the second request needed a new one
            assertEquals(Arrays.asList(0, 0), sequenceNumbers());
        }

        @Test
        void testDefaultMaxConnections() throws Exception {
            server.delayEachRequest(400);

            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).build()) {
                getConcurrently(connection, server.uri().resolve("/v1/get"), CommunicatorConfiguration.DEFAULT_MAX_CONNECTIONS * 3);
            }

            assertEquals(CommunicatorConfiguration.DEFAULT_MAX_CONNECTIONS * 3, server.requestCount());
            assertEquals(CommunicatorConfiguration.DEFAULT_MAX_CONNECTIONS, server.maxInFlight());
        }

        @Test
        void testMaxConnections() throws Exception {
            server.delayEachRequest(400);

            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withMaxConnections(3).build()) {
                getConcurrently(connection, server.uri().resolve("/v1/get"), 12);
            }

            // the other requests waited for a free connection
            assertEquals(12, server.requestCount());
            assertEquals(3, server.maxInFlight());
        }

        @Test
        void testMaxConnectionsWithProxy() throws Exception {
            server.delayEachRequest(400);

            ProxyConfiguration proxyConfiguration = new ProxyConfiguration(server.uri());
            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT)
                    .withMaxConnections(3)
                    .withProxyConfiguration(proxyConfiguration)
                    .build()) {

                getConcurrently(connection, URI.create("http://target.invalid/v1/get"), 12);
            }

            assertEquals(12, server.requestCount());
            assertEquals(3, server.maxInFlight());
        }

        @Test
        void testMaxTotalConnectionsIsTwentyMoreThanMaxConnections() throws Exception {
            server.delayEachRequest(400);

            // each target host is its own route, so the limit per route (1) does not apply; the limit for all routes together does
            ProxyConfiguration proxyConfiguration = new ProxyConfiguration(server.uri());
            List<URI> uris = new ArrayList<>();
            for (int i = 0; i < 30; i++) {
                uris.add(URI.create("http://target" + i + ".invalid/v1/get"));
            }
            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT)
                    .withMaxConnections(1)
                    .withProxyConfiguration(proxyConfiguration)
                    .build()) {

                getConcurrently(connection, uris);
            }

            assertEquals(30, server.requestCount());
            assertEquals(21, server.maxInFlight());
        }

        @Test
        void testProxyWithoutAuthentication() throws Exception {
            ProxyConfiguration proxyConfiguration = new ProxyConfiguration(server.uri());

            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT)
                    .withProxyConfiguration(proxyConfiguration)
                    .build()) {

                assertEquals(200, connection.get(URI.create("http://target.invalid/v1/get"), headers("X-Test", "1"), STATUS_CODE));
            }

            assertEquals(1, server.requestCount());
            RecordedRequest request = server.requests().get(0);
            // a proxy gets the full address of the target
            assertEquals("GET http://target.invalid/v1/get HTTP/1.1", request.getRequestLine());
            assertEquals("target.invalid", request.getHeader("Host"));
            assertNull(request.getHeader("Proxy-Authorization"));
            assertEquals("1", request.getHeader("X-Test"));
            // the request is the same as any other: it does not ask the server to switch protocols
            assertNull(request.getHeader("Upgrade"));
            assertTrue(request.getHeader("Connection") == null || !Objects.requireNonNull(request.getHeader("Connection")).toLowerCase().contains("upgrade"));
            Wire.record("proxy-get", request);
        }

        @Test
        void testProxyWithAuthentication() throws Exception {
            ProxyConfiguration proxyConfiguration = new ProxyConfiguration(server.uri(), "test-username", "test-password");

            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT)
                    .withProxyConfiguration(proxyConfiguration)
                    .build()) {

                assertEquals(200, connection.get(URI.create("http://target.invalid/v1/get"), null, STATUS_CODE));
            }

            // the credentials are sent with the first request, without waiting for the proxy to ask for them
            assertEquals(1, server.requestCount());
            RecordedRequest request = server.requests().get(0);
            assertEquals("GET http://target.invalid/v1/get HTTP/1.1", request.getRequestLine());
            String expected = "Basic " + Base64.getEncoder().encodeToString("test-username:test-password".getBytes(StandardCharsets.UTF_8));
            assertEquals(expected, request.getHeader("Proxy-Authorization"));
            Wire.record("proxy-get-authenticated", request);
        }

        @Test
        void testProxyWithAuthenticationAndMultipleRequests() throws Exception {
            ProxyConfiguration proxyConfiguration = new ProxyConfiguration(server.uri(), "test-username", "test-password");

            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT)
                    .withProxyConfiguration(proxyConfiguration)
                    .build()) {

                for (int i = 0; i < 3; i++) {
                    assertEquals(200, connection.post(URI.create("http://target.invalid/v1/post"), null, "{}", STATUS_CODE));
                }
            }

            assertEquals(3, server.requestCount());
            for (RecordedRequest request : server.requests()) {
                assertNotNull(request.getHeader("Proxy-Authorization"));
            }
        }

        @Test
        void testSystemProxy() throws Exception {
            String[] properties = { "http.proxyHost", "http.proxyPort", "http.nonProxyHosts" };
            Map<String, String> previous = new LinkedHashMap<>();
            for (String property : properties) {
                previous.put(property, System.getProperty(property));
            }
            System.setProperty("http.proxyHost", server.host());
            System.setProperty("http.proxyPort", Integer.toString(server.port()));
            System.setProperty("http.nonProxyHosts", "");
            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).build()) {
                assertEquals(200, connection.get(URI.create("http://target.invalid/v1/get"), null, STATUS_CODE));
            } finally {
                previous.forEach((property, value) -> {
                    if (value == null) {
                        System.clearProperty(property);
                    } else {
                        System.setProperty(property, value);
                    }
                });
            }

            assertEquals(1, server.requestCount());
            assertEquals("GET http://target.invalid/v1/get HTTP/1.1", server.requests().get(0).getRequestLine());
        }

        @Test
        void testExplicitProxyWinsOverSystemProxy() throws Exception {
            try (TestServer systemProxy = new TestServer().start().respond(plainResponse(502, "system proxy used"))) {
                String[] properties = { "http.proxyHost", "http.proxyPort", "http.nonProxyHosts" };
                Map<String, String> previous = new LinkedHashMap<>();
                for (String property : properties) {
                    previous.put(property, System.getProperty(property));
                }
                System.setProperty("http.proxyHost", systemProxy.host());
                System.setProperty("http.proxyPort", Integer.toString(systemProxy.port()));
                System.setProperty("http.nonProxyHosts", "");
                try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT)
                        .withProxyConfiguration(new ProxyConfiguration(server.uri()))
                        .build()) {
                    assertEquals(200, connection.get(URI.create("http://target.invalid/v1/get"), null, STATUS_CODE));
                } finally {
                    previous.forEach((property, value) -> {
                        if (value == null) {
                            System.clearProperty(property);
                        } else {
                            System.setProperty(property, value);
                        }
                    });
                }

                assertEquals(0, systemProxy.requestCount());
            }
            assertEquals(1, server.requestCount());
        }

        @Test
        void testReadTimeoutWhenNothingIsSent() throws Exception {
            server.respond(delayed(plainResponse(200, "ok"), 600));

            long start = System.nanoTime();
            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, 200).build()) {
                CommunicationException exception = assertThrows(CommunicationException.class,
                        () -> connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));

                assertInstanceOf(SocketTimeoutException.class, exception.getCause());
                Wire.observe("read-timeout", "cause", causes(exception.getCause()));
            }
            long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

            assertTrue(elapsed >= 150 && elapsed < 550, "elapsed " + elapsed);
        }

        @Test
        void testSocketTimeoutAppliesToEachReadAndNotToTheWholeResponse() throws Exception {
            // ten bytes, one every 80 ms: the response takes about 800 ms, each wait is shorter than the socket timeout
            String body = "0123456789";
            server.respond(request -> {
                MockResponse response = plainResponse(200, body).apply(request);
                response.throttleBody(1, 80, TimeUnit.MILLISECONDS);
                return response;
            });

            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, 400).build()) {
                assertEquals(body, connection.get(server.uri().resolve("/v1/get"), null, BODY));
            }
        }

        @Test
        void testConnectTimeout() throws Exception {
            // a server that never accepts: once its backlog is full, further connection attempts wait
            try (ServerSocket serverSocket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
                List<Socket> fillers = new ArrayList<>();
                try {
                    for (int i = 0; i < 4; i++) {
                        Socket filler = new Socket();
                        fillers.add(filler);
                        try {
                            filler.connect(serverSocket.getLocalSocketAddress(), 200);
                        } catch (IOException e) {
                            // the backlog is full
                            break;
                        }
                    }

                    long start = System.nanoTime();
                    try (Connection connection = new DefaultConnectionBuilder(300, SOCKET_TIMEOUT).build()) {
                        CommunicationException exception = assertThrows(CommunicationException.class,
                                () -> connection.get(URI.create("http://localhost:" + serverSocket.getLocalPort() + "/v1/get"), null, STATUS_CODE));

                        assertInstanceOf(IOException.class, exception.getCause());
                        Wire.observe("connect-timeout", "cause", causes(exception.getCause()));
                    }
                    long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

                    assertTrue(elapsed < 5000, "elapsed " + elapsed);
                } finally {
                    for (Socket filler : fillers) {
                        filler.close();
                    }
                }
            }
        }

        @Test
        void testConnectionRefused() throws Exception {
            int port;
            try (ServerSocket serverSocket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
                port = serverSocket.getLocalPort();
            }

            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).build()) {
                CommunicationException exception = assertThrows(CommunicationException.class,
                        () -> connection.get(URI.create("http://localhost:" + port + "/v1/get"), null, STATUS_CODE));

                assertInstanceOf(IOException.class, exception.getCause());
                Wire.observe("connection-refused", "cause", causes(exception.getCause()));
            }
        }

        // utility methods

        private List<Integer> sequenceNumbers() {
            List<Integer> result = new ArrayList<>();
            for (RecordedRequest request : server.requests()) {
                result.add(request.getSequenceNumber());
            }
            return result;
        }
    }

    // TLS

    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class Tls {

        private TestCertificate certificate;
        private TestServer server;

        @BeforeAll
        void createCertificate() throws Exception {
            certificate = TestCertificate.createForLocalhost();
        }

        @AfterEach
        void shutdown() throws Exception {
            if (server != null) {
                server.close();
            }
        }

        private URI uri() {
            return server.uri().resolve("/v1/get");
        }

        @Test
        void testHttpsWithTrustedCertificate() throws Exception {
            server = new TestServer().startHttps(certificate.serverContext(), "TLSv1.2").respond(plainResponse(200, "ok"));

            try (Connection connection = TlsSupport.tls(new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT), certificate.clientContext(), null, null).build()) {
                assertEquals(200, connection.get(uri(), null, STATUS_CODE));
            }

            assertEquals(1, server.requestCount());
            assertEquals("TLS_1_2", server.requests().get(0).getTlsVersion().name());
        }

        @Test
        void testHttpsWithDefaultProtocols() throws Exception {
            server = new TestServer().startHttps(certificate.serverContext(), "TLSv1.2").respond(plainResponse(200, "ok"));

            try (Connection connection = TlsSupport.tls(new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT), certificate.clientContext(),
                    CommunicatorConfiguration.DEFAULT_HTTPS_PROTOCOLS, null).build()) {
                assertEquals(200, connection.get(uri(), null, STATUS_CODE));
            }
        }

        @Test
        void testHttpsWithEmptyProtocolsUsesTheDefaults() throws Exception {
            server = new TestServer().startHttps(certificate.serverContext(), "TLSv1.2").respond(plainResponse(200, "ok"));

            try (Connection connection = TlsSupport.tls(new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT), certificate.clientContext(),
                    Collections.emptySet(), null).build()) {
                assertEquals(200, connection.get(uri(), null, STATUS_CODE));
            }
        }

        @Test
        void testHttpsWithProtocolThatTheServerDoesNotOffer() throws Exception {
            server = new TestServer().startHttps(certificate.serverContext(), "TLSv1.2").respond(plainResponse(200, "ok"));

            Set<String> protocols = new HashSet<>(Collections.singletonList("TLSv1.1"));
            try (Connection connection = TlsSupport.tls(new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT), certificate.clientContext(), protocols, null).build()) {
                CommunicationException exception = assertThrows(CommunicationException.class, () -> connection.get(uri(), null, STATUS_CODE));

                Wire.observe("tls-protocol-mismatch", "cause", causes(exception.getCause()));
            }

            assertEquals(0, server.requestCount());
        }

        @Test
        void testHttpsHostNameVerificationIsStrictByDefault() throws Exception {
            server = new TestServer().startHttps(certificate.serverContext(), "TLSv1.2").respond(plainResponse(200, "ok"));

            // the certificate is for localhost, not for the address
            URI uri = server.uri("https", "127.0.0.1").resolve("/v1/get");
            try (Connection connection = TlsSupport.tls(new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT), certificate.clientContext(), null, null).build()) {
                CommunicationException exception = assertThrows(CommunicationException.class, () -> connection.get(uri, null, STATUS_CODE));

                Wire.observe("tls-hostname-mismatch", "cause", causes(exception.getCause()));
            }

            assertEquals(0, server.requestCount());
        }

        @Test
        void testHttpsWithOwnHostNameVerifier() throws Exception {
            server = new TestServer().startHttps(certificate.serverContext(), "TLSv1.2").respond(plainResponse(200, "ok"));

            URI uri = server.uri("https", "127.0.0.1").resolve("/v1/get");
            try (Connection connection = TlsSupport.tls(new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT), certificate.clientContext(), null,
                    (hostname, session) -> true).build()) {
                assertEquals(200, connection.get(uri, null, STATUS_CODE));
            }
        }

        @Test
        void testHttpsWithCertificateThatIsNotTrusted() throws Exception {
            server = new TestServer().startHttps(certificate.serverContext(), "TLSv1.2").respond(plainResponse(200, "ok"));

            // the default trust of the JVM does not know the self-signed certificate
            try (Connection connection = new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).build()) {
                CommunicationException exception = assertThrows(CommunicationException.class, () -> connection.get(uri(), null, STATUS_CODE));

                Wire.observe("tls-untrusted", "cause", causes(exception.getCause()));
            }

            assertEquals(0, server.requestCount());
        }

        @Test
        void testHttpsProtocolsAreAcceptedByTheBuilder() {
            Set<String> protocols = new HashSet<>(Arrays.asList("TLSv1", "TLSv1.1", "TLSv1.2"));

            // null and an empty set mean the defaults of the SDK
            new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withHttpsProtocols(protocols).build();
            new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withHttpsProtocols(Collections.emptySet()).build();
            new DefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withHttpsProtocols(null).build();
        }
    }

    // what the HTTP client library decides on its own, on the wire

    @Nested
    class OnTheWire {

        private TestServer server;

        @BeforeEach
        void setup() throws Exception {
            server = new TestServer().start().respond(plainResponse(200, "ok"));
        }

        @AfterEach
        void shutdown() throws Exception {
            server.close();
        }

        @Test
        void testRequestHeadersOfGetAndDelete() throws Exception {
            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.get(server.uri().resolve("/v1/get?a=b"), headers("X-Test", "1", "Authorization", "Bearer x"), STATUS_CODE);
                connection.delete(server.uri().resolve("/v1/delete"), headers("X-Test", "2"), STATUS_CODE);
            }

            List<RecordedRequest> requests = server.requests();
            assertEquals(2, requests.size());

            RecordedRequest get = requests.get(0);
            assertEquals("GET", get.getMethod());
            assertEquals("/v1/get?a=b", get.getPath());
            assertEquals("1", get.getHeader("X-Test"));
            assertEquals("Bearer x", get.getHeader("Authorization"));
            assertEquals(server.host() + ":" + server.port(), get.getHeader("Host"));
            assertEquals(0, get.getBodySize());
            Wire.record("get", get);

            RecordedRequest delete = requests.get(1);
            assertEquals("DELETE", delete.getMethod());
            assertEquals("2", delete.getHeader("X-Test"));
            Wire.record("delete", delete);
        }

        @Test
        void testRequestHeadersOfPostAndPutWithJson() throws Exception {
            String body = "{\"name\":\"é€\"}";

            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.post(server.uri().resolve("/v1/post"), headers("X-Test", "1"), body, STATUS_CODE);
                connection.put(server.uri().resolve("/v1/put"), headers("X-Test", "2"), body, STATUS_CODE);
            }

            byte[] expected = body.getBytes(StandardCharsets.UTF_8);
            List<RecordedRequest> requests = server.requests();
            assertEquals(2, requests.size());
            for (RecordedRequest request : requests) {
                assertEquals("application/json; charset=UTF-8", request.getHeader("Content-Type"));
                assertEquals(Integer.toString(expected.length), request.getHeader("Content-Length"));
                assertNull(request.getHeader("Transfer-Encoding"));
                assertArrayEquals(expected, request.getBody().readByteArray());
            }
            assertEquals("POST", requests.get(0).getMethod());
            assertEquals("PUT", requests.get(1).getMethod());
            Wire.record("post-json", requests.get(0));
            Wire.record("put-json", requests.get(1));
        }

        @Test
        void testPostWithoutBody() throws Exception {
            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.post(server.uri().resolve("/v1/post"), null, (String) null, STATUS_CODE);
            }

            RecordedRequest request = server.requests().get(0);
            assertEquals(0, request.getBodySize());
            Wire.record("post-without-body", request);
        }

        @Test
        void testMultipartWithKnownLength() throws Exception {
            byte[] data = new byte[2048];
            new Random(1).nextBytes(data);
            MultipartFormDataObject multipart = new MultipartFormDataObject();
            multipart.addValue("name", "value");
            multipart.addFile("file", new UploadableFile("dummy.bin", new ByteArrayInputStream(data), "application/octet-stream", data.length));

            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.post(server.uri().resolve("/v1/upload"), null, multipart, STATUS_CODE);
            }

            RecordedRequest request = server.requests().get(0);
            assertEquals(multipart.getContentType(), request.getHeader("Content-Type"));
            assertNotNull(request.getHeader("Content-Length"));
            assertNull(request.getHeader("Transfer-Encoding"));
            assertEquals(Long.parseLong(Objects.requireNonNull(request.getHeader("Content-Length"))), request.getBodySize());
            assertMultipartBody(request.getBody().readByteArray(), multipart.getBoundary(), data, "multipart-known-length");
            Wire.record("multipart-known-length", request);
        }

        @Test
        void testMultipartWithUnknownLength() throws Exception {
            byte[] data = new byte[2048];
            new Random(2).nextBytes(data);
            MultipartFormDataObject multipart = new MultipartFormDataObject();
            multipart.addFile("file", new UploadableFile("dummy.bin", new ByteArrayInputStream(data), "application/octet-stream"));

            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.put(server.uri().resolve("/v1/upload"), null, multipart, STATUS_CODE);
            }

            RecordedRequest request = server.requests().get(0);
            assertEquals("PUT", request.getMethod());
            assertEquals(multipart.getContentType(), request.getHeader("Content-Type"));
            assertNull(request.getHeader("Content-Length"));
            assertEquals("chunked", request.getHeader("Transfer-Encoding"));
            assertMultipartBody(request.getBody().readByteArray(), multipart.getBoundary(), data, "multipart-unknown-length");
            Wire.record("multipart-unknown-length", request);
        }

        @Test
        void testMultipartFileNamesAreSentAsTheyAre() throws Exception {
            // the name is not percent-encoded, and non-ASCII characters are sent in UTF-8, as with the previous HTTP client
            String[] names = { "invoice_12345.pdf", "my file (1).pdf", "Rechnung Größe é中.pdf", "a+b&c=d;e.pdf", "50%.pdf", "say \"hi\".pdf" };

            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                for (String name : names) {
                    MultipartFormDataObject multipart = new MultipartFormDataObject();
                    multipart.addFile("file", new UploadableFile(name, new ByteArrayInputStream(new byte[] { 1, 2, 3 }), "application/pdf", 3));
                    connection.post(server.uri().resolve("/v1/upload"), null, multipart, STATUS_CODE);
                }
            }

            assertEquals(names.length, server.requestCount());
            for (int i = 0; i < names.length; i++) {
                String body = new String(server.requests().get(i).getBody().readByteArray(), StandardCharsets.UTF_8);
                String expected = "Content-Disposition: form-data; name=\"file\"; filename=\"" + names[i].replace("\"", "\\\"") + "\"\r\n";
                assertTrue(body.contains(expected), "the name '" + names[i] + "' was not sent as it is: " + body);
                assertFalse(body.contains("filename*"), body);
            }
        }

        @Test
        void testGetThatGotNoResponseIsNotSentAgain() throws Exception {
            server.respond(request -> new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));

            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                CommunicationException exception = assertThrows(CommunicationException.class,
                        () -> connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));

                Wire.observe("get-without-response", "cause", causes(exception.getCause()));
            }

            // the HTTP client library does not repeat the request on its own, so the caller decides whether to do so
            assertEquals(1, server.requestCount());
            Wire.observe("get-without-response", "requests received", server.requestCount());
        }

        @Test
        void testPostThatGotNoResponseIsNotSentAgain() throws Exception {
            server.respond(request -> new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));

            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                CommunicationException exception = assertThrows(CommunicationException.class,
                        () -> connection.post(server.uri().resolve("/v1/post"), null, "{}", STATUS_CODE));

                Wire.observe("post-without-response", "cause", causes(exception.getCause()));
            }

            assertEquals(1, server.requestCount());
            Wire.observe("post-without-response", "requests received", server.requestCount());
        }

        @Test
        void testServiceUnavailableIsNotRetried() throws Exception {
            server.respond(request -> {
                MockResponse response = plainResponse(503, "unavailable").apply(request);
                response.addHeader("Retry-After", "1");
                return response;
            });

            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                assertEquals(503, connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
                assertEquals(503, connection.post(server.uri().resolve("/v1/post"), null, "{}", STATUS_CODE));
            }

            // the platform decides whether a call is repeated, not the connection
            assertEquals(2, server.requestCount());
        }

        @Test
        void testTooManyRequestsIsNotRetried() throws Exception {
            server.respond(request -> {
                MockResponse response = plainResponse(429, "slow down").apply(request);
                response.addHeader("Retry-After", "1");
                return response;
            });

            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                assertEquals(429, connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
            }

            assertEquals(1, server.requestCount());
        }

        @Test
        void testRedirectOfAGet() throws Exception {
            server.respond(request -> {
                if ("/v1/start".equals(request.getPath())) {
                    MockResponse response = TestServer.emptyResponse(302);
                    response.addHeader("Location", "/v1/target");
                    response.addHeader("Date", date());
                    response.addHeader("Content-Length", "0");
                    return response;
                }
                return plainResponse(200, "target").apply(request);
            });

            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                int status = connection.get(server.uri().resolve("/v1/start"), null, STATUS_CODE);

                // a GET is sent again to the address that the server gave
                assertEquals(200, status);
                assertEquals(2, server.requestCount());
                Wire.observe("redirect-get", "final status", status);
                Wire.observe("redirect-get", "requests received", server.requestCount());
            }
        }

        @Test
        void testRedirectOfAPost() throws Exception {
            server.respond(request -> {
                if ("/v1/start".equals(request.getPath())) {
                    MockResponse response = TestServer.emptyResponse(307);
                    response.addHeader("Location", "/v1/target");
                    response.addHeader("Date", date());
                    response.addHeader("Content-Length", "0");
                    return response;
                }
                return plainResponse(200, "target").apply(request);
            });

            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                int status = connection.post(server.uri().resolve("/v1/start"), null, "{}", STATUS_CODE);

                // a request with a body is not sent again: the caller gets the redirect response
                assertEquals(307, status);
                assertEquals(1, server.requestCount());
                Wire.observe("redirect-post", "final status", status);
                Wire.observe("redirect-post", "requests received", server.requestCount());
            }
        }

        @Test
        void testGzipResponseIsDecoded() throws Exception {
            String body = "{\"result\":\"OK\"}";
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
                gzip.write(body.getBytes(StandardCharsets.UTF_8));
            }
            server.respond(request -> {
                MockResponse response = TestServer.emptyResponse(200);
                response.addHeader("Content-Type", "application/json");
                response.addHeader("Content-Encoding", "gzip");
                response.addHeader("Date", date());
                response.setBody(new Buffer().write(compressed.toByteArray()));
                return response;
            });

            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                String received = connection.get(server.uri().resolve("/v1/get"), null, BODY);

                // the handler gets the readable body
                assertEquals(body, received);
            }

            RecordedRequest request = server.requests().get(0);
            Wire.observe("gzip", "request Accept-Encoding", request.getHeader("Accept-Encoding"));
            Wire.observe("gzip", "request User-Agent", request.getHeader("User-Agent"));
        }

        @Test
        void testResponseHeadersAreDeliveredWithTheirCase() throws Exception {
            server.respond(request -> {
                MockResponse response = plainResponse(200, "ok").apply(request);
                response.addHeader("X-Custom-Header", "custom");
                response.addHeader("X-Repeated", "one");
                response.addHeader("X-Repeated", "two");
                return response;
            });

            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                List<ResponseHeader> received = connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> {
                    readFully(bodyStream);
                    return headers;
                });

                assertThat(received, hasItems(
                        new ResponseHeaderMatcher("X-Custom-Header", "custom"),
                        new ResponseHeaderMatcher("X-Repeated", "one"),
                        new ResponseHeaderMatcher("X-Repeated", "two"),
                        new ResponseHeaderMatcher("Content-Type", "text/plain")));
            }
        }

        @Test
        void testResponseHandlerRuntimeExceptionIsNotWrapped() throws Exception {
            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                IllegalStateException thrown = new IllegalStateException("from the handler");

                IllegalStateException exception = assertThrows(IllegalStateException.class, () -> connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> {
                    throw thrown;
                }));

                assertSame(exception, thrown);
            }
        }

        @Test
        void testUnknownHostIsACommunicationException() throws Exception {
            try (Connection connection = new DefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                CommunicationException exception = assertThrows(CommunicationException.class,
                        () -> connection.get(URI.create("http://unknown-host.invalid/v1/get"), null, STATUS_CODE));

                assertInstanceOf(IOException.class, exception.getCause());
                Wire.observe("unknown-host", "cause", causes(exception.getCause()));
            }
        }

        private void assertMultipartBody(byte[] body, String boundary, byte[] expectedFile, String scenario) {
            String text = new String(body, StandardCharsets.ISO_8859_1);
            // the headers of each part are recorded, because the HTTP client library writes them
            Matcher partHeaders = Pattern.compile("--" + Pattern.quote(boundary) + "\r\n(.*?)\r\n\r\n", Pattern.DOTALL).matcher(text);
            while (partHeaders.find()) {
                Wire.observe(scenario, "part headers", partHeaders.group(1).replace("\r\n", " / "));
            }
            assertTrue(text.startsWith("--" + boundary), "the body does not start with the boundary");
            assertTrue(text.contains("name=\"file\""));
            assertTrue(text.contains("filename=\"dummy.bin\""));
            assertTrue(text.trim().endsWith("--" + boundary + "--"), "the body does not end with the closing boundary");
            assertTrue(text.contains(new String(expectedFile, StandardCharsets.ISO_8859_1)), "the file content is not in the body");
        }
    }

    // utility methods for the concurrency tests

    private static void getConcurrently(Connection connection, URI uri, int count) throws Exception {
        List<URI> uris = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            uris.add(uri);
        }
        getConcurrently(connection, uris);
    }

    private static void getConcurrently(Connection connection, List<URI> uris) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(uris.size());
        try {
            CountDownLatch ready = new CountDownLatch(uris.size());
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (URI uri : uris) {
                Callable<Integer> task = () -> {
                    ready.countDown();
                    go.await();
                    return connection.get(uri, null, STATUS_CODE);
                };
                results.add(executor.submit(task));
            }
            ready.await();
            go.countDown();
            for (Future<Integer> result : results) {
                assertEquals(200, result.get(60, TimeUnit.SECONDS));
            }
        } finally {
            executor.shutdownNow();
        }
    }
}
