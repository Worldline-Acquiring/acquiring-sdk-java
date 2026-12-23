package com.worldline.acquiring.sdk.java.it;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.worldline.acquiring.sdk.java.AsyncCommunicator;
import com.worldline.acquiring.sdk.java.AsyncCommunicatorBuilder;
import com.worldline.acquiring.sdk.java.communication.AsyncDefaultConnectionBuilder;
import com.worldline.acquiring.sdk.java.communication.MetadataProvider;
import com.worldline.acquiring.sdk.java.communication.MultipartFormDataObject;
import com.worldline.acquiring.sdk.java.communication.MultipartFormDataRequest;
import com.worldline.acquiring.sdk.java.communication.ResponseException;
import com.worldline.acquiring.sdk.java.domain.UploadableFile;
import com.worldline.acquiring.sdk.java.json.DefaultMarshaller;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

/**
 * The asynchronous twin of a subset of {@link MultipartFormDataTest}: it verifies the multipart/form-data requests that the asynchronous communicator puts on
 * the wire, using a local {@link MockWebServer}.
 */
class AsyncMultipartFormDataTest {

    private static final String AUTHORIZATION = "Bearer test-token";
    private static final String OK_RESPONSE_BODY = "{\"status\": \"ok\"}";
    private static final long REQUEST_TIMEOUT_SECONDS = 5;
    private static final long FUTURE_TIMEOUT_SECONDS = 30;

    private static final Pattern NAME_PATTERN = Pattern.compile("\\bname=\"([^\"]*)\"");
    private static final Pattern FILENAME_PATTERN = Pattern.compile("\\bfilename=\"([^\"]*)\"");

    private MockWebServer server;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
    }

    @AfterEach
    void tearDown() throws IOException {
        server.shutdown();
    }

    @Nested
    class WhenPostingMultipartFormData {

        @Nested
        class WithMultipartFormDataObject {

            @Test
            void shouldPostWithResponse() throws Exception {
                server.enqueue(jsonResponse());

                try (AsyncCommunicator communicator = createCommunicator();
                        InputStream content = createTestFileStream("file content")) {

                    MultipartFormDataObject multipart = new MultipartFormDataObject();
                    multipart.addFile("file", new UploadableFile("file.txt", content, "text/plain"));
                    multipart.addValue("value", "Hello World");

                    @SuppressWarnings("unchecked")
                    Map<String, Object> response = await(communicator.post("/post", null, null, multipart, Map.class, null));

                    assertOkResponse(response);
                }

                Map<String, Part> parts = takeMultipartRequest("POST", "/post");
                assertEquals(2, parts.size());
                assertFilePart(parts, "file", "file.txt", "text/plain", "file content");
                assertValuePart(parts);
            }

            @Test
            void shouldPostWithBodyHandler() throws Exception {
                server.enqueue(jsonResponse());

                AtomicBoolean handled = new AtomicBoolean();

                try (AsyncCommunicator communicator = createCommunicator();
                        InputStream content = createTestFileStream("file content")) {

                    MultipartFormDataObject multipart = new MultipartFormDataObject();
                    multipart.addFile("file", new UploadableFile("file.txt", content, "text/plain"));
                    multipart.addValue("value", "Hello World");

                    await(communicator.post("/post", null, null, multipart, (bodyStream, headers) -> {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> response = DefaultMarshaller.INSTANCE.unmarshal(bodyStream, Map.class);

                        assertOkResponse(response);
                        handled.set(true);
                    }, null));
                }

                assertTrue(handled.get(), "body handler was not called");

                Map<String, Part> parts = takeMultipartRequest("POST", "/post");
                assertEquals(2, parts.size());
                assertFilePart(parts, "file", "file.txt", "text/plain", "file content");
                assertValuePart(parts);
            }

            @Test
            void shouldPostTwoFiles() throws Exception {
                server.enqueue(jsonResponse());

                try (AsyncCommunicator communicator = createCommunicator();
                        InputStream firstContent = createTestFileStream("firstContent");
                        InputStream secondContent = createTestFileStream("secondContent")) {

                    MultipartFormDataObject multipart = new MultipartFormDataObject();
                    multipart.addFile("firstFile", new UploadableFile("first.txt", firstContent, "text/plain"));
                    multipart.addFile("secondFile", new UploadableFile("second.txt", secondContent, "text/plain"));

                    @SuppressWarnings("unchecked")
                    Map<String, Object> response = await(communicator.post("/post", null, null, multipart, Map.class, null));

                    assertOkResponse(response);
                }

                Map<String, Part> parts = takeMultipartRequest("POST", "/post");
                assertEquals(2, parts.size());
                assertFilePart(parts, "firstFile", "first.txt", "text/plain", "firstContent");
                assertFilePart(parts, "secondFile", "second.txt", "text/plain", "secondContent");
            }

            @Test
            void shouldPostThreeFilesWithDifferentTypes() throws Exception {
                server.enqueue(jsonResponse());

                try (AsyncCommunicator communicator = createCommunicator();
                        InputStream textContent = createTestFileStream("text");
                        InputStream jsonContent = createTestFileStream("{\"key\": \"json\"}");
                        InputStream xmlContent = createTestFileStream("<key>xml</key>")) {

                    MultipartFormDataObject multipart = new MultipartFormDataObject();
                    multipart.addFile("textFile", new UploadableFile("file.txt", textContent, "text/plain"));
                    multipart.addFile("jsonFile", new UploadableFile("file.json", jsonContent, "application/json"));
                    multipart.addFile("xmlFile", new UploadableFile("file.xml", xmlContent, "application/xml"));

                    @SuppressWarnings("unchecked")
                    Map<String, Object> response = await(communicator.post("/post", null, null, multipart, Map.class, null));

                    assertOkResponse(response);
                }

                Map<String, Part> parts = takeMultipartRequest("POST", "/post");
                assertEquals(3, parts.size());
                assertFilePart(parts, "textFile", "file.txt", "text/plain", "text");
                assertFilePart(parts, "jsonFile", "file.json", "application/json", "{\"key\": \"json\"}");
                assertFilePart(parts, "xmlFile", "file.xml", "application/xml", "<key>xml</key>");
            }
        }

        @Nested
        class WithMultipartFormDataRequest {

            @Test
            void shouldPostWithResponse() throws Exception {
                server.enqueue(jsonResponse());

                try (AsyncCommunicator communicator = createCommunicator();
                        InputStream content = createTestFileStream("file content")) {

                    MultipartFormDataObject multipart = new MultipartFormDataObject();
                    multipart.addFile("file", new UploadableFile("file.txt", content, "text/plain"));
                    multipart.addValue("value", "Hello World");
                    MultipartFormDataRequest request = () -> multipart;

                    @SuppressWarnings("unchecked")
                    Map<String, Object> response = await(communicator.post("/post", null, null, request, Map.class, null));

                    assertOkResponse(response);
                }

                Map<String, Part> parts = takeMultipartRequest("POST", "/post");
                assertEquals(2, parts.size());
                assertFilePart(parts, "file", "file.txt", "text/plain", "file content");
                assertValuePart(parts);
            }

            @Test
            void shouldPostWithBodyHandler() throws Exception {
                server.enqueue(jsonResponse());

                AtomicBoolean handled = new AtomicBoolean();

                try (AsyncCommunicator communicator = createCommunicator();
                        InputStream content = createTestFileStream("file content")) {

                    MultipartFormDataObject multipart = new MultipartFormDataObject();
                    multipart.addFile("file", new UploadableFile("file.txt", content, "text/plain"));
                    multipart.addValue("value", "Hello World");
                    MultipartFormDataRequest request = () -> multipart;

                    await(communicator.post("/post", null, null, request, (bodyStream, headers) -> {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> response = DefaultMarshaller.INSTANCE.unmarshal(bodyStream, Map.class);

                        assertOkResponse(response);
                        handled.set(true);
                    }, null));
                }

                assertTrue(handled.get(), "body handler was not called");

                Map<String, Part> parts = takeMultipartRequest("POST", "/post");
                assertEquals(2, parts.size());
                assertFilePart(parts, "file", "file.txt", "text/plain", "file content");
                assertValuePart(parts);
            }
        }

        @Nested
        class WithAnErrorResponse {

            /**
             * The future fails, and the call does not throw: the failure of the server is only seen when the result of the future is asked for.
             */
            @Test
            void shouldFailTheFutureWithTheResponseException() throws Exception {
                server.enqueue(new MockResponse()
                        .setResponseCode(400)
                        .addHeader("Content-Type", "application/json")
                        .setBody("{\"error\": \"bad\"}"));

                try (AsyncCommunicator communicator = createCommunicator();
                        InputStream content = createTestFileStream("file content")) {

                    MultipartFormDataObject multipart = new MultipartFormDataObject();
                    multipart.addFile("file", new UploadableFile("file.txt", content, "text/plain"));

                    @SuppressWarnings("rawtypes")
                    CompletableFuture<Map> future = communicator.post("/post", null, null, multipart, Map.class, null);

                    ExecutionException exception = assertThrows(ExecutionException.class, () -> future.get(FUTURE_TIMEOUT_SECONDS, TimeUnit.SECONDS));
                    ResponseException responseException = assertInstanceOf(ResponseException.class, exception.getCause());
                    assertEquals(400, responseException.getStatusCode());
                    assertEquals("{\"error\": \"bad\"}", responseException.getBody());
                }

                // the request was sent as it is for a successful call
                Map<String, Part> parts = takeMultipartRequest("POST", "/post");
                assertEquals(1, parts.size());
                assertFilePart(parts, "file", "file.txt", "text/plain", "file content");
            }
        }
    }

    @Nested
    class WhenPuttingMultipartFormData {

        @Test
        void shouldPutWithResponse() throws Exception {
            server.enqueue(jsonResponse());

            try (AsyncCommunicator communicator = createCommunicator();
                    InputStream content = createTestFileStream("file content")) {

                MultipartFormDataObject multipart = new MultipartFormDataObject();
                multipart.addFile("file", new UploadableFile("file.txt", content, "text/plain"));
                multipart.addValue("value", "Hello World");

                @SuppressWarnings("unchecked")
                Map<String, Object> response = await(communicator.put("/put", null, null, multipart, Map.class, null));

                assertOkResponse(response);
            }

            Map<String, Part> parts = takeMultipartRequest("PUT", "/put");
            assertEquals(2, parts.size());
            assertFilePart(parts, "file", "file.txt", "text/plain", "file content");
            assertValuePart(parts);
        }

        @Test
        void shouldPutWithBodyHandler() throws Exception {
            server.enqueue(jsonResponse());

            AtomicBoolean handled = new AtomicBoolean();

            try (AsyncCommunicator communicator = createCommunicator();
                    InputStream content = createTestFileStream("file content")) {

                MultipartFormDataObject multipart = new MultipartFormDataObject();
                multipart.addFile("file", new UploadableFile("file.txt", content, "text/plain"));
                multipart.addValue("value", "Hello World");

                await(communicator.put("/put", null, null, multipart, (bodyStream, headers) -> {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> response = DefaultMarshaller.INSTANCE.unmarshal(bodyStream, Map.class);

                    assertOkResponse(response);
                    handled.set(true);
                }, null));
            }

            assertTrue(handled.get(), "body handler was not called");

            Map<String, Part> parts = takeMultipartRequest("PUT", "/put");
            assertEquals(2, parts.size());
            assertFilePart(parts, "file", "file.txt", "text/plain", "file content");
            assertValuePart(parts);
        }
    }

    private AsyncCommunicator createCommunicator() throws URISyntaxException {
        URI apiEndpoint = new URI("http", null, server.getHostName(), server.getPort(), null, null, null);
        return new AsyncCommunicatorBuilder()
                .withAPIEndpoint(apiEndpoint)
                .withConnection(new AsyncDefaultConnectionBuilder(5000, 10000).build())
                .withAuthenticator((httpMethod, resourceUri, requestHeaders) -> CompletableFuture.completedFuture(AUTHORIZATION))
                .withMetadataProvider(new MetadataProvider("Worldline"))
                .withMarshaller(DefaultMarshaller.INSTANCE)
                .build();
    }

    private static <T> T await(CompletableFuture<T> future) throws Exception {
        return future.get(FUTURE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    private static MockResponse jsonResponse() {
        return new MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody(AsyncMultipartFormDataTest.OK_RESPONSE_BODY);
    }

    private static InputStream createTestFileStream(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }

    private static void assertOkResponse(Map<String, Object> response) {
        assertNotNull(response);
        assertEquals("ok", response.get("status"));
    }

    private RecordedRequest takeRequest() throws InterruptedException {
        RecordedRequest recordedRequest = server.takeRequest(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertNotNull(recordedRequest, "no request was received by the mock server");
        return recordedRequest;
    }

    private Map<String, Part> takeMultipartRequest(String expectedMethod, String expectedPath) throws InterruptedException {
        return parseMultipartRequest(takeRequest(), expectedMethod, expectedPath);
    }

    /**
     * Verifies the request line and headers of a multipart/form-data request, and parses its body into parts keyed by parameter name.
     */
    private static Map<String, Part> parseMultipartRequest(RecordedRequest recordedRequest, String expectedMethod, String expectedPath) {
        assertEquals(expectedMethod, recordedRequest.getMethod());
        assertEquals(expectedPath, recordedRequest.getPath());
        assertEquals(AUTHORIZATION, recordedRequest.getHeader("Authorization"));

        String contentType = recordedRequest.getHeader("Content-Type");
        assertNotNull(contentType, "Content-Type header is missing");
        String contentTypePrefix = "multipart/form-data; boundary=";
        assertTrue(contentType.startsWith(contentTypePrefix), "unexpected Content-Type: " + contentType);
        String boundary = contentType.substring(contentTypePrefix.length());
        assertFalse(boundary.isEmpty(), "boundary is empty");

        String body = new String(recordedRequest.getBody().readByteArray(), StandardCharsets.ISO_8859_1);
        String delimiter = "--" + boundary;
        String closeDelimiter = delimiter + "--";
        assertTrue(body.startsWith(delimiter + "\r\n"), "body does not start with the boundary delimiter");
        assertTrue(body.endsWith(closeDelimiter + "\r\n") || body.endsWith(closeDelimiter),
                "body does not end with the closing boundary delimiter");

        Map<String, Part> parts = new LinkedHashMap<>();
        String[] segments = body.substring(0, body.lastIndexOf(closeDelimiter)).split(Pattern.quote(delimiter), -1);
        assertEquals("", segments[0]);
        for (int i = 1; i < segments.length; i++) {
            Part part = Part.parse(segments[i]);
            assertNull(parts.put(part.name, part), "duplicate part: " + part.name);
        }

        return parts;
    }

    private static void assertFilePart(Map<String, Part> parts, String name, String fileName, String contentType, String content) {
        assertFilePart(parts, name, fileName, contentType, content.getBytes(StandardCharsets.UTF_8));
    }

    private static void assertFilePart(Map<String, Part> parts, String name, String fileName, String contentType, byte[] content) {
        Part part = parts.get(name);
        assertNotNull(part, "missing part: " + name);
        assertEquals(fileName, part.fileName);
        assertEquals(contentType, part.getMimeType());
        assertArrayEquals(content, part.content);
    }

    private static void assertValuePart(Map<String, Part> parts) {
        Part part = parts.get("value");
        assertNotNull(part, "missing part: " + "value");
        assertNull(part.fileName, "value part should not have a filename");
        assertEquals("text/plain", part.getMimeType());
        assertEquals("utf-8", lowerCase(part.getCharset()));
        assertEquals("Hello World", new String(part.content, StandardCharsets.UTF_8));
    }

    private static String lowerCase(String value) {
        return value != null ? value.toLowerCase(Locale.ROOT) : null;
    }

    private static final class Part {

        private final String name;
        private final String fileName;
        private final Map<String, String> headers;
        private final byte[] content;

        private Part(String name, String fileName, Map<String, String> headers, byte[] content) {
            this.name = name;
            this.fileName = fileName;
            this.headers = headers;
            this.content = content;
        }

        /**
         * Parses the text between two boundary delimiters: CRLF, headers, CRLF CRLF, content, CRLF.
         */
        private static Part parse(String segment) {
            assertTrue(segment.startsWith("\r\n"), "part does not start with CRLF");
            assertTrue(segment.endsWith("\r\n"), "part does not end with CRLF");
            String rawPart = segment.substring(2, segment.length() - 2);

            int headerEnd = rawPart.indexOf("\r\n\r\n");
            assertTrue(headerEnd >= 0, "part has no header separator");

            Map<String, String> headers = new LinkedHashMap<>();
            for (String headerLine : rawPart.substring(0, headerEnd).split("\r\n")) {
                int colon = headerLine.indexOf(':');
                assertTrue(colon > 0, "invalid part header: " + headerLine);
                headers.put(lowerCase(headerLine.substring(0, colon).trim()), headerLine.substring(colon + 1).trim());
            }

            String contentDisposition = headers.get("content-disposition");
            assertNotNull(contentDisposition, "part has no Content-Disposition header");
            assertTrue(contentDisposition.startsWith("form-data;"), "unexpected Content-Disposition: " + contentDisposition);

            Matcher nameMatcher = NAME_PATTERN.matcher(contentDisposition);
            assertTrue(nameMatcher.find(), "Content-Disposition has no name: " + contentDisposition);
            Matcher fileNameMatcher = FILENAME_PATTERN.matcher(contentDisposition);
            String fileName = fileNameMatcher.find() ? fileNameMatcher.group(1) : null;

            byte[] content = rawPart.substring(headerEnd + 4).getBytes(StandardCharsets.ISO_8859_1);
            return new Part(nameMatcher.group(1), fileName, headers, content);
        }

        private String getMimeType() {
            String contentType = headers.get("content-type");
            assertNotNull(contentType, "part " + name + " has no Content-Type header");
            int semicolon = contentType.indexOf(';');
            return (semicolon >= 0 ? contentType.substring(0, semicolon) : contentType).trim();
        }

        private String getCharset() {
            String contentType = headers.get("content-type");
            assertNotNull(contentType, "part " + name + " has no Content-Type header");
            for (String parameter : contentType.split(";")) {
                String trimmed = parameter.trim();
                if (lowerCase(trimmed).startsWith("charset=")) {
                    return trimmed.substring("charset=".length());
                }
            }
            return null;
        }
    }
}
