package com.worldline.acquiring.sdk.java.communication;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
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
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import com.worldline.acquiring.sdk.java.CommunicatorConfiguration;
import com.worldline.acquiring.sdk.java.ProxyConfiguration;
import com.worldline.acquiring.sdk.java.domain.UploadableFile;
import com.worldline.acquiring.sdk.java.logging.BodyObfuscator;
import com.worldline.acquiring.sdk.java.logging.CommunicatorLogger;
import com.worldline.acquiring.sdk.java.logging.HeaderObfuscator;
import com.worldline.acquiring.sdk.java.util.TestCertificate;
import com.worldline.acquiring.sdk.java.util.TestFutures;
import com.worldline.acquiring.sdk.java.util.TestServer;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;
import okio.Buffer;

/**
 * Tests the asynchronous connection through its public API and a local server: what it sends, what the futures do, the threads that run the handlers,
 * cancelling, closing and the limits.
 */
class AsyncDefaultConnectionTest {

    private static final int CONNECT_TIMEOUT = 10000;
    private static final int SOCKET_TIMEOUT = 20000;
    private static final long WAIT_SECONDS = 30;

    private static final ResponseHandler<Integer> STATUS_CODE = (statusCode, bodyStream, headers) -> {
        readFully(bodyStream);
        return statusCode;
    };

    private static final ResponseHandler<String> BODY = (statusCode, bodyStream, headers) -> new String(readFully(bodyStream), StandardCharsets.UTF_8);

    // utility methods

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

    private static <T> T await(CompletableFuture<T> future) throws Exception {
        return future.get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    private static Throwable failureOf(CompletableFuture<?> future) {
        ExecutionException exception = assertThrows(ExecutionException.class, () -> future.get(WAIT_SECONDS, TimeUnit.SECONDS));
        return exception.getCause();
    }

    private static String date() {
        return ZonedDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.RFC_1123_DATE_TIME);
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

    private static Function<RecordedRequest, MockResponse> jsonResponse(int statusCode, String body) {
        return request -> {
            MockResponse response = TestServer.emptyResponse(statusCode);
            response.addHeader("Content-Type", "application/json");
            response.addHeader("Date", date());
            response.setBody(body);
            return response;
        };
    }

    private static Function<RecordedRequest, MockResponse> voidResponse() {
        return request -> {
            MockResponse response = TestServer.emptyResponse(204);
            response.addHeader("Date", date());
            return response;
        };
    }

    private static List<RequestHeader> headers(String... namesAndValues) {
        List<RequestHeader> result = new ArrayList<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            result.add(new RequestHeader(namesAndValues[i], namesAndValues[i + 1]));
        }
        return result;
    }

    /**
     * An input stream that notes that it was closed, and that can fail when it is read.
     */
    private static final class ClosingStream extends InputStream {

        private final ByteArrayInputStream content;
        private final boolean failing;
        private final AtomicInteger reads = new AtomicInteger();
        private volatile boolean closed;

        ClosingStream(int size, boolean failing) {
            this.content = new ByteArrayInputStream(new byte[size]);
            this.failing = failing;
        }

        @Override
        public int read() throws IOException {
            reads.incrementAndGet();
            if (failing) {
                throw new IOException("cannot read");
            }
            return content.read();
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            reads.incrementAndGet();
            if (failing) {
                throw new IOException("cannot read");
            }
            return content.read(buffer, offset, length);
        }

        @Override
        public void close() {
            closed = true;
        }

        boolean isClosed() {
            return closed;
        }

        int reads() {
            return reads.get();
        }
    }

    /**
     * A stream of the given size that can wait in the middle, or fail, and records the thread that reads it.
     */
    private static final class ScriptedStream extends InputStream {

        private final long size;
        private final long failAt;
        private final long gateAt;
        private final Callable<Boolean> gate;
        private final AtomicReference<Thread> readingThread = new AtomicReference<>();
        private final CountDownLatch firstRead = new CountDownLatch(1);
        private long position;
        private boolean gated;
        private volatile boolean closed;

        /**
         * @param failAt after this number of bytes the stream fails, or -1 for never
         * @param gateAt at this number of bytes the stream waits until the gate returns true, or -1 for never
         */
        ScriptedStream(long size, long failAt, long gateAt, Callable<Boolean> gate) {
            this.size = size;
            this.failAt = failAt;
            this.gateAt = gateAt;
            this.gate = gate;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int count = read(one, 0, 1);
            return count == -1 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            readingThread.compareAndSet(null, Thread.currentThread());
            firstRead.countDown();
            if (failAt >= 0 && position >= failAt) {
                throw new IOException("cannot read");
            }
            if (gateAt >= 0 && !gated && position >= gateAt) {
                waitForTheGate();
                gated = true;
            }
            if (position >= size) {
                return -1;
            }
            long limit = size;
            if (failAt >= 0) {
                limit = Math.min(limit, failAt);
            }
            if (gateAt >= 0 && !gated) {
                limit = Math.min(limit, gateAt);
            }
            int count = (int) Math.min(length, limit - position);
            Arrays.fill(buffer, offset, offset + count, (byte) 'x');
            position += count;
            return count;
        }

        private void waitForTheGate() throws IOException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            try {
                while (!gate.call()) {
                    if (System.nanoTime() > deadline) {
                        throw new IOException("the gate did not open: the request is not sent while the file is read");
                    }
                    Thread.sleep(10);
                }
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException(e);
            }
        }

        @Override
        public void close() {
            closed = true;
        }

        boolean isClosed() {
            return closed;
        }

        Thread readingThread() {
            return readingThread.get();
        }
    }

    /**
     * A server on a plain socket that answers some requests with an empty 200 response, on the same connection if the client reuses it, and then holds a
     * request until the client closes the connection.
     */
    private static final class HoldingServer implements AutoCloseable {

        private final ServerSocket serverSocket;
        private final int answered;
        private final AtomicInteger connections = new AtomicInteger();
        private final AtomicInteger requests = new AtomicInteger();
        private final CountDownLatch heldRequestReceived = new CountDownLatch(1);
        private final CountDownLatch clientClosed = new CountDownLatch(1);

        /**
         * @param answered the number of requests that are answered; the request after them is held
         */
        HoldingServer(int answered) throws IOException {
            this.serverSocket = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
            this.answered = answered;
            Thread acceptor = new Thread(this::acceptConnections);
            acceptor.setDaemon(true);
            acceptor.start();
        }

        URI uri() {
            return URI.create("http://localhost:" + serverSocket.getLocalPort() + "/v1/get");
        }

        private void acceptConnections() {
            try {
                while (true) {
                    Socket socket = serverSocket.accept();
                    connections.incrementAndGet();
                    Thread handler = new Thread(() -> handle(socket));
                    handler.setDaemon(true);
                    handler.start();
                }
            } catch (IOException e) {
                // the server was closed
                return;
            }
        }

        private void handle(Socket socket) {
            try (Socket connection = socket) {
                InputStream input = connection.getInputStream();
                while (readRequestHead(input)) {
                    if (requests.incrementAndGet() <= answered) {
                        connection.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                        connection.getOutputStream().flush();
                    } else {
                        heldRequestReceived.countDown();
                        // nothing is sent back; a read that ends tells that the client closed the socket
                        if (input.read() == -1) {
                            clientClosed.countDown();
                        }
                        return;
                    }
                }
            } catch (IOException e) {
                clientClosed.countDown();
            }
        }

        private static boolean readRequestHead(InputStream input) throws IOException {
            int count = 0;
            while (count < 4) {
                int b = input.read();
                if (b == -1) {
                    return false;
                }
                count = (b == '\r' || b == '\n') ? count + 1 : 0;
            }
            return true;
        }

        int connections() {
            return connections.get();
        }

        boolean awaitHeldRequest() throws InterruptedException {
            return heldRequestReceived.await(WAIT_SECONDS, TimeUnit.SECONDS);
        }

        boolean awaitClientClosed() throws InterruptedException {
            return clientClosed.await(5, TimeUnit.SECONDS);
        }

        @Override
        public void close() throws IOException {
            serverSocket.close();
        }
    }

    /**
     * A server on a plain socket that reads one request, counts the bytes of its body while they arrive, and answers 200 when the body is complete.
     */
    private static final class UploadServer implements AutoCloseable {

        private final ServerSocket serverSocket;
        private final AtomicLong received = new AtomicLong();
        private final AtomicReference<String> head = new AtomicReference<>();
        private final CountDownLatch finished = new CountDownLatch(1);
        private volatile boolean complete;

        UploadServer() throws IOException {
            this.serverSocket = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
            Thread acceptor = new Thread(this::serve);
            acceptor.setDaemon(true);
            acceptor.start();
        }

        URI uri() {
            return URI.create("http://localhost:" + serverSocket.getLocalPort() + "/v1/upload");
        }

        private void serve() {
            try (Socket socket = serverSocket.accept()) {
                InputStream input = socket.getInputStream();
                String requestHead = readHead(input);
                if (requestHead == null) {
                    return;
                }
                head.set(requestHead);

                long contentLength = -1;
                for (String line : requestHead.split("\r\n")) {
                    if (line.regionMatches(true, 0, "Content-Length:", 0, "Content-Length:".length())) {
                        contentLength = Long.parseLong(line.substring("Content-Length:".length()).trim());
                    }
                }

                byte[] buffer = new byte[8192];
                byte[] last = new byte[5];
                int len;
                while ((len = input.read(buffer)) != -1) {
                    received.addAndGet(len);
                    for (int i = 0; i < len; i++) {
                        System.arraycopy(last, 1, last, 0, 4);
                        last[4] = buffer[i];
                    }
                    // the end of the body: the length that was announced, or the last chunk
                    boolean ended = contentLength >= 0
                            ? received.get() >= contentLength
                            : "0\r\n\r\n".equals(new String(last, StandardCharsets.ISO_8859_1));
                    if (ended) {
                        complete = true;
                        socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                        socket.getOutputStream().flush();
                        return;
                    }
                }
            } catch (IOException e) {
                // the client closed the connection
                return;
            } finally {
                finished.countDown();
            }
        }

        private static String readHead(InputStream input) throws IOException {
            StringBuilder requestHead = new StringBuilder();
            while (!requestHead.toString().endsWith("\r\n\r\n")) {
                int b = input.read();
                if (b == -1) {
                    return null;
                }
                requestHead.append((char) b);
            }
            return requestHead.toString();
        }

        long received() {
            return received.get();
        }

        String head() {
            return head.get();
        }

        /**
         * Waits until the connection has ended, one way or the other.
         *
         * @return Whether the body was received completely.
         */
        boolean awaitFinished() throws InterruptedException {
            return finished.await(WAIT_SECONDS, TimeUnit.SECONDS) && complete;
        }

        boolean isComplete() {
            return complete;
        }

        @Override
        public void close() throws IOException {
            serverSocket.close();
        }
    }

    private static final class TestLogger implements CommunicatorLogger {

        private final List<String> messages = Collections.synchronizedList(new ArrayList<>());
        private final List<Throwable> thrown = Collections.synchronizedList(new ArrayList<>());
        private final List<String> threads = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void log(String message) {
            log(message, null);
        }

        @Override
        public void log(String message, Throwable throwable) {
            messages.add(message);
            thrown.add(throwable);
            threads.add(Thread.currentThread().getName());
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

    // the requests and the results

    @Nested
    class Requests {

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
        void testGet() throws Exception {
            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                String body = await(connection.get(server.uri().resolve("/v1/get?a=b"), headers("X-Test", "1", "Authorization", "Bearer x"), BODY));

                assertEquals("ok", body);
            }

            assertEquals(1, server.requestCount());
            RecordedRequest request = server.requests().get(0);
            assertEquals("GET", request.getMethod());
            assertEquals("/v1/get?a=b", request.getPath());
            assertEquals("1", request.getHeader("X-Test"));
            assertEquals("Bearer x", request.getHeader("Authorization"));
            assertEquals(server.host() + ":" + server.port(), request.getHeader("Host"));
            assertEquals(0, request.getBodySize());
            assertTrue(request.getRequestLine().endsWith("HTTP/1.1"));
        }

        @Test
        void testDelete() throws Exception {
            server.respond(voidResponse());

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                assertEquals(204, await(connection.delete(server.uri().resolve("/v1/delete"), null, STATUS_CODE)));
            }

            assertEquals("DELETE", server.requests().get(0).getMethod());
        }

        @Test
        void testPostAndPutWithJson() throws Exception {
            String body = "{\"name\":\"é€\"}";
            byte[] expected = body.getBytes(StandardCharsets.UTF_8);

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                assertEquals(200, await(connection.post(server.uri().resolve("/v1/post"), headers("X-Test", "1"), body, STATUS_CODE)));
                assertEquals(200, await(connection.put(server.uri().resolve("/v1/put"), headers("X-Test", "2"), body, STATUS_CODE)));
            }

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
        }

        @Test
        void testPostWithoutBody() throws Exception {
            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                assertEquals(200, await(connection.post(server.uri().resolve("/v1/post"), null, (String) null, STATUS_CODE)));
            }

            assertEquals(0, server.requests().get(0).getBodySize());
        }

        @Test
        void testMultipartPostAndPut() throws Exception {
            byte[] data = new byte[2048];
            new Random(1).nextBytes(data);

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                MultipartFormDataObject post = new MultipartFormDataObject();
                post.addValue("name", "value");
                post.addFile("file", new UploadableFile("dummy.bin", new ByteArrayInputStream(data), "application/octet-stream", data.length));
                assertEquals(200, await(connection.post(server.uri().resolve("/v1/upload"), null, post, STATUS_CODE)));

                // the length of the file does not have to be known
                MultipartFormDataObject put = new MultipartFormDataObject();
                put.addFile("file", new UploadableFile("dummy.bin", new ByteArrayInputStream(data), "application/octet-stream"));
                assertEquals(200, await(connection.put(server.uri().resolve("/v1/upload"), null, put, STATUS_CODE)));

                List<RecordedRequest> requests = server.requests();
                assertEquals(2, requests.size());
                assertEquals("POST", requests.get(0).getMethod());
                assertEquals("PUT", requests.get(1).getMethod());
                // like the synchronous connection: a length when the length of every file is known, else chunks
                assertMultipart(requests.get(0), post.getContentType(), post.getBoundary(), data, true);
                assertMultipart(requests.get(1), put.getContentType(), put.getBoundary(), data, false);
            }
        }

        private void assertMultipart(RecordedRequest request, String contentType, String boundary, byte[] file, boolean lengthKnown) {
            // the content type is exactly the one of the multipart object, which was used for the authentication
            assertEquals(contentType, request.getHeader("Content-Type"));
            byte[] body = request.getBody().readByteArray();
            if (lengthKnown) {
                assertNotNull(request.getHeader("Content-Length"));
                assertNull(request.getHeader("Transfer-Encoding"));
                assertEquals(Long.parseLong(Objects.requireNonNull(request.getHeader("Content-Length"))), body.length);
            } else {
                assertNull(request.getHeader("Content-Length"));
                assertEquals("chunked", request.getHeader("Transfer-Encoding"));
            }
            String text = new String(body, StandardCharsets.ISO_8859_1);
            assertTrue(text.startsWith("--" + boundary));
            assertTrue(text.contains("name=\"file\"; filename=\"dummy.bin\""));
            assertTrue(text.trim().endsWith("--" + boundary + "--"));
            assertTrue(text.contains(new String(file, StandardCharsets.ISO_8859_1)));
        }

        @Test
        void testMultipartFileNamesAreSentAsTheyAre() throws Exception {
            // the name is not percent-encoded, and non-ASCII characters are sent in UTF-8, like the synchronous connection does
            String[] names = { "invoice_12345.pdf", "my file (1).pdf", "Rechnung Größe é中.pdf", "a+b&c=d;e.pdf", "50%.pdf", "say \"hi\".pdf" };

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                for (String name : names) {
                    MultipartFormDataObject multipart = new MultipartFormDataObject();
                    multipart.addFile("file", new UploadableFile(name, new ByteArrayInputStream(new byte[] { 1, 2, 3 }), "application/pdf", 3));
                    assertEquals(200, await(connection.post(server.uri().resolve("/v1/upload"), null, multipart, STATUS_CODE)));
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
        void testStreamsOfUploadedFilesAreClosed() throws Exception {
            ClosingStream first = new ClosingStream(100, false);
            ClosingStream second = new ClosingStream(100, false);
            MultipartFormDataObject multipart = new MultipartFormDataObject();
            multipart.addFile("first", new UploadableFile("first.bin", first, "application/octet-stream"));
            multipart.addFile("second", new UploadableFile("second.bin", second, "application/octet-stream"));

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                assertEquals(200, await(connection.post(server.uri().resolve("/v1/upload"), null, multipart, STATUS_CODE)));
            }

            // the synchronous connection closes them too
            assertTrue(first.isClosed());
            assertTrue(second.isClosed());
        }

        @Test
        void testStreamsOfUploadedFilesAreClosedWhenReadingAFileFails() throws Exception {
            ClosingStream failing = new ClosingStream(100, true);
            ClosingStream next = new ClosingStream(100, false);
            MultipartFormDataObject multipart = new MultipartFormDataObject();
            multipart.addFile("failing", new UploadableFile("failing.bin", failing, "application/octet-stream"));
            multipart.addFile("next", new UploadableFile("next.bin", next, "application/octet-stream"));

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                CompletableFuture<Integer> future = connection.post(server.uri().resolve("/v1/upload"), null, multipart, STATUS_CODE);

                assertInstanceOf(CommunicationException.class, failureOf(future));
            }

            assertTrue(failing.isClosed());
            assertTrue(next.isClosed(), "the stream of the file after the failing one");
        }

        @Test
        void testHandlerGetsStatusHeadersAndBody() throws Exception {
            server.respond(request -> {
                MockResponse response = plainResponse(201, "created").apply(request);
                response.addHeader("X-Custom-Header", "custom");
                response.addHeader("X-Repeated", "one");
                response.addHeader("X-Repeated", "two");
                return response;
            });

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                List<String> received = await(connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> {
                    List<String> result = new ArrayList<>();
                    result.add(Integer.toString(statusCode));
                    result.add(new String(readFully(bodyStream), StandardCharsets.UTF_8));
                    for (ResponseHeader header : headers) {
                        result.add(header.getName() + "=" + header.getValue());
                    }
                    return result;
                }));

                assertEquals("201", received.get(0));
                assertEquals("created", received.get(1));
                assertTrue(received.contains("X-Custom-Header=custom"));
                assertTrue(received.contains("X-Repeated=one"));
                assertTrue(received.contains("X-Repeated=two"));
                assertTrue(received.contains("Content-Type=text/plain"));
            }
        }

        @Test
        void testEmptyBodyGivesAnEmptyStream() throws Exception {
            server.respond(voidResponse());

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                int first = await(connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> {
                    try {
                        return bodyStream.read();
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    }
                }));

                assertEquals(-1, first);
            }
        }

        @Test
        void testBinaryResponse() throws Exception {
            byte[] data = new byte[100_000];
            new Random(3).nextBytes(data);
            server.respond(request -> {
                MockResponse response = TestServer.emptyResponse(200);
                response.addHeader("Content-Type", "application/octet-stream");
                response.setBody(new Buffer().write(data));
                return response;
            });

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                byte[] received = await(connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> readFully(bodyStream)));

                assertArrayEquals(data, received);
            }
        }

        @Test
        void testErrorStatusIsAResultForTheHandler() throws Exception {
            server.respond(jsonResponse(500, "{\"error\":true}"));

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                // deciding what a status means is up to the handler
                assertEquals("500", await(connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> Integer.toString(statusCode))));
            }
        }

        @Test
        void testGzipResponseIsDecoded() throws Exception {
            String body = "{\"result\":\"OK\"}";
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            try (java.util.zip.GZIPOutputStream gzip = new java.util.zip.GZIPOutputStream(compressed)) {
                gzip.write(body.getBytes(StandardCharsets.UTF_8));
            }
            server.respond(request -> {
                MockResponse response = TestServer.emptyResponse(200);
                response.addHeader("Content-Type", "application/json");
                response.addHeader("Content-Encoding", "gzip");
                response.setBody(new Buffer().write(compressed.toByteArray()));
                return response;
            });

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                assertEquals(body, await(connection.get(server.uri().resolve("/v1/get"), null, BODY)));
            }
        }
    }

    // the threads and the futures

    @Nested
    class Threads {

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
        void testHandlerRunsOnACompletionThreadAndNotOnAnIoThread() throws Exception {
            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                String thread = await(connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> Thread.currentThread().getName()));

                assertThat(thread, containsString("acquiring-sdk-async-"));
                assertThat(thread, containsString("-completion-"));
                assertThat(thread, not(containsString("-io-")));

                // the stages that depend on the future run there too
                AtomicReference<String> dependent = new AtomicReference<>();
                CompletableFuture<String> future = connection.get(server.uri().resolve("/v1/get"), null, BODY);
                future.thenAccept(value -> dependent.set(Thread.currentThread().getName())).get(WAIT_SECONDS, TimeUnit.SECONDS);
                assertNotNull(dependent.get());
            }
        }

        @Test
        void testThreadsAreDaemonThreads() throws Exception {
            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                boolean[] daemon = new boolean[1];
                await(connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> {
                    daemon[0] = Thread.currentThread().isDaemon();
                    return null;
                }));
                assertTrue(daemon[0]);

                for (Thread thread : Thread.getAllStackTraces().keySet()) {
                    if (thread.getName().startsWith("acquiring-sdk-async-") && thread.isAlive()) {
                        assertTrue(thread.isDaemon(), thread.getName());
                    }
                }
            }
        }

        @Test
        void testNumberOfIoThreads() throws Exception {
            assertThrows(IllegalArgumentException.class, () -> new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withIoThreads(0));
            assertThrows(IllegalArgumentException.class, () -> new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withIoThreads(-1));

            // the I/O threads, and a thread of the I/O reactor that hands the connections to them, which is always one
            Set<Thread> one = startedIoThreads(new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withIoThreads(1));
            assertEquals(1 + 1, one.size(), one.toString());

            if (AsyncDefaultConnectionBuilder.DEFAULT_IO_THREADS > 1) {
                Set<Thread> byDefault = startedIoThreads(new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT));
                assertEquals(AsyncDefaultConnectionBuilder.DEFAULT_IO_THREADS + 1, byDefault.size(), byDefault.toString());
            }
        }

        /**
         * @return The I/O threads that a connection starts when it sends many requests at the same time.
         */
        private Set<Thread> startedIoThreads(AsyncDefaultConnectionBuilder builder) throws Exception {
            server.delayEachRequest(50);
            Set<Thread> before = ioThreads();
            try (AsyncConnection connection = builder.withMaxConnections(10).build()) {
                List<CompletableFuture<Integer>> futures = new ArrayList<>();
                for (int i = 0; i < 40; i++) {
                    futures.add(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
                }
                for (CompletableFuture<Integer> future : futures) {
                    assertEquals(200, await(future));
                }
                Set<Thread> started = ioThreads();
                started.removeAll(before);
                return started;
            }
        }

        private Set<Thread> ioThreads() {
            Set<Thread> result = new HashSet<>();
            for (Thread thread : Thread.getAllStackTraces().keySet()) {
                if (thread.isAlive() && thread.getName().startsWith("acquiring-sdk-async-") && thread.getName().contains("-io-")) {
                    result.add(thread);
                }
            }
            return result;
        }

        @Test
        void testOwnedThreadsStopWhenTheConnectionIsClosed() throws Exception {
            AsyncDefaultConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT);
            String thread = await(connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> Thread.currentThread().getName()));
            String prefix = thread.substring(0, thread.indexOf("-completion-"));

            connection.close();

            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            boolean running = true;
            while (running && System.nanoTime() < deadline) {
                running = false;
                for (Thread alive : Thread.getAllStackTraces().keySet()) {
                    if (alive.getName().startsWith(prefix) && alive.isAlive()) {
                        running = true;
                    }
                }
                if (running) {
                    Thread.sleep(50);
                }
            }
            assertFalse(running, "the threads of the connection are still running");
        }

        @Test
        void testGivenExecutorIsUsedAndNotStopped() throws Exception {
            ExecutorService executor = Executors.newFixedThreadPool(2, runnable -> {
                Thread thread = new Thread(runnable, "test-completion");
                thread.setDaemon(true);
                return thread;
            });
            try {
                try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withCompletionExecutor(executor).build()) {
                    String thread = await(connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> Thread.currentThread().getName()));

                    assertEquals("test-completion", thread);
                }
                assertFalse(executor.isShutdown());
            } finally {
                executor.shutdownNow();
            }
        }

        @Test
        void testBlockedHandlerDoesNotBlockTheNetwork() throws Exception {
            ExecutorService executor = Executors.newFixedThreadPool(2);
            CountDownLatch handlerStarted = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withCompletionExecutor(executor).build()) {
                CompletableFuture<String> blocked = connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> {
                    handlerStarted.countDown();
                    try {
                        release.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return "released";
                });
                assertTrue(handlerStarted.await(WAIT_SECONDS, TimeUnit.SECONDS));

                // while a handler is stuck, other requests are still sent and answered
                for (int i = 0; i < 5; i++) {
                    assertEquals(200, await(connection.get(server.uri().resolve("/v1/other"), null, STATUS_CODE)));
                }
                assertFalse(blocked.isDone());

                release.countDown();
                assertEquals("released", await(blocked));
            } finally {
                release.countDown();
                executor.shutdownNow();
            }
        }

        @Test
        void testHandlerExceptionCompletesTheFutureWithThatException() throws Exception {
            IllegalStateException thrown = new IllegalStateException("from the handler");

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                CompletableFuture<Object> future = connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> {
                    throw thrown;
                });

                assertSame(thrown, failureOf(future));
                // join wraps the exception, as it does for every future
                java.util.concurrent.CompletionException wrapped = assertThrows(java.util.concurrent.CompletionException.class, future::join);
                assertSame(thrown, wrapped.getCause());
            }
        }

        @Test
        void testManyRequestsAtTheSameTime() throws Exception {
            server.delayEachRequest(100);

            try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withMaxConnections(5).build()) {
                List<CompletableFuture<Integer>> futures = new ArrayList<>();
                for (int i = 0; i < 100; i++) {
                    futures.add(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
                }
                for (CompletableFuture<Integer> future : futures) {
                    assertEquals(200, await(future));
                }
            }

            assertEquals(100, server.requestCount());
            assertEquals(5, server.maxInFlight());
        }
    }

    // uploads

    @Nested
    class Uploads {

        @Test
        void testPostDoesNotReadTheFilesOnTheCallingThread() throws Exception {
            CountDownLatch release = new CountDownLatch(1);
            ScriptedStream stream = new ScriptedStream(1000, -1, 0, () -> release.await(WAIT_SECONDS, TimeUnit.SECONDS));
            MultipartFormDataObject multipart = new MultipartFormDataObject();
            multipart.addFile("file", new UploadableFile("slow.bin", stream, "application/octet-stream", 1000));

            try (UploadServer uploadServer = new UploadServer();
                    AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                long start = System.nanoTime();

                // the stream does not give data until it is released: the method returns, so it did not wait for the stream
                CompletableFuture<Integer> future = connection.post(uploadServer.uri(), null, multipart, STATUS_CODE);

                assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start) < 5, "post waited for the file");
                assertFalse(future.isDone());
                assertTrue(stream.firstRead.await(WAIT_SECONDS, TimeUnit.SECONDS));
                release.countDown();
                assertEquals(200, await(future));

                Thread reader = stream.readingThread();
                assertNotNull(reader);
                assertTrue(reader != Thread.currentThread());
                assertTrue(reader.getName().contains("-upload-"), reader.getName());
                assertTrue(stream.isClosed());
            }
        }

        @Test
        void testFilesAreSentWhileTheyAreRead() throws Exception {
            // The stream waits, in the middle of the file, until the server has received part of the request. If the file was read before the request
            // was sent, the server would never receive anything, and the stream would fail the request.
            try (UploadServer uploadServer = new UploadServer();
                    AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                long size = 8L * 1024 * 1024;
                ScriptedStream stream = new ScriptedStream(size, -1, 4L * 1024 * 1024, () -> uploadServer.received() > 1024 * 1024);
                MultipartFormDataObject multipart = new MultipartFormDataObject();
                multipart.addFile("file", new UploadableFile("big.bin", stream, "application/octet-stream", size));

                assertEquals(200, await(connection.post(uploadServer.uri(), null, multipart, STATUS_CODE)));

                assertTrue(uploadServer.awaitFinished());
                assertTrue(uploadServer.received() > size);
                assertTrue(stream.isClosed());
            }
        }

        @Test
        void testFileOverTheMaxBodySizeIsSent() throws Exception {
            try (UploadServer uploadServer = new UploadServer();
                    AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                int size = AsyncDefaultConnectionBuilder.DEFAULT_MAX_BODY_SIZE + 1;
                MultipartFormDataObject multipart = new MultipartFormDataObject();
                multipart.addFile("file", new UploadableFile("big.bin", new ClosingStream(size, false), "application/octet-stream", size));

                assertEquals(200, await(connection.post(uploadServer.uri(), null, multipart, STATUS_CODE)));

                assertTrue(uploadServer.awaitFinished());
                assertTrue(uploadServer.received() > size);
            }
        }

        @Test
        void testLengthIsSentWhenItIsKnownAndChunksWhenItIsNot() throws Exception {
            try (UploadServer known = new UploadServer();
                    UploadServer unknown = new UploadServer();
                    AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                MultipartFormDataObject withLength = new MultipartFormDataObject();
                withLength.addFile("file", new UploadableFile("a.bin", new ClosingStream(100, false), "application/octet-stream", 100));
                MultipartFormDataObject withoutLength = new MultipartFormDataObject();
                withoutLength.addFile("file", new UploadableFile("a.bin", new ClosingStream(100, false), "application/octet-stream"));

                assertEquals(200, await(connection.post(known.uri(), null, withLength, STATUS_CODE)));
                assertEquals(200, await(connection.post(unknown.uri(), null, withoutLength, STATUS_CODE)));

                assertTrue(known.head().contains("Content-Length: "), known.head());
                assertFalse(known.head().contains("Transfer-Encoding"), known.head());
                assertTrue(unknown.head().contains("Transfer-Encoding: chunked"), unknown.head());
                assertFalse(unknown.head().contains("Content-Length"), unknown.head());
            }
        }

        @Test
        void testFailureWhileReadingAFileFailsTheRequestAndDoesNotEndTheBodyInTheNormalWay() throws Exception {
            // the request is in the middle of the body: it must not be ended like a request that was sent completely, or the server would take the part
            // of the file for the whole file
            for (boolean lengthKnown : new boolean[] { false, true }) {
                try (UploadServer uploadServer = new UploadServer();
                        AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                    ScriptedStream failing = new ScriptedStream(1000000, 100000, -1, null);
                    ClosingStream next = new ClosingStream(100, false);
                    MultipartFormDataObject multipart = new MultipartFormDataObject();
                    multipart.addFile("failing", lengthKnown
                            ? new UploadableFile("failing.bin", failing, "application/octet-stream", 1000000)
                            : new UploadableFile("failing.bin", failing, "application/octet-stream"));
                    multipart.addFile("next", new UploadableFile("next.bin", next, "application/octet-stream", 100));

                    Throwable failure = failureOf(connection.post(uploadServer.uri(), null, multipart, STATUS_CODE));

                    assertInstanceOf(CommunicationException.class, failure);
                    assertInstanceOf(IOException.class, failure.getCause());
                    assertFalse(uploadServer.awaitFinished(), "known length: " + lengthKnown);
                    assertFalse(uploadServer.isComplete(), "known length: " + lengthKnown);
                    assertTrue(failing.isClosed());
                    assertTrue(next.isClosed(), "the stream of the file after the failing one");
                }
            }
        }

        @Test
        void testRequestThatWaitsForAConnectionDoesNotReadItsFilesAndClosesThemWhenItIsCancelled() throws Exception {
            try (TestServer server = new TestServer().start().respond(plainResponse(200, "ok")).delayEachRequest(1500);
                    AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withMaxConnections(1).build()) {

                // the first request uses the only connection, so the second one waits for it
                CompletableFuture<Integer> first = connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE);
                Thread.sleep(200);
                ClosingStream file = new ClosingStream(100, false);
                MultipartFormDataObject multipart = new MultipartFormDataObject();
                multipart.addFile("file", new UploadableFile("waiting.bin", file, "application/octet-stream", 100));
                CompletableFuture<Integer> second = connection.post(server.uri().resolve("/v1/upload"), null, multipart, STATUS_CODE);
                Thread.sleep(200);

                assertFalse(second.isDone());
                assertEquals(0, file.reads(), "the file of a request that has not been sent is read");

                second.cancel(true);

                assertEquals(200, await(first));
                assertTrue(file.isClosed());
                assertEquals(0, file.reads());
                assertEquals(1, server.requestCount());
            }
        }

        @Test
        void testStreamsAreClosedWhenTheConnectionIsClosed() throws Exception {
            ClosingStream file = new ClosingStream(100, false);
            MultipartFormDataObject multipart = new MultipartFormDataObject();
            multipart.addFile("file", new UploadableFile("closed.bin", file, "application/octet-stream", 100));
            AsyncDefaultConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT);
            connection.close();

            CompletableFuture<Integer> future = connection.post(URI.create("http://localhost:1/v1/upload"), null, multipart, STATUS_CODE);

            assertInstanceOf(IllegalStateException.class, failureOf(future));
            assertTrue(file.isClosed());
            assertEquals(0, file.reads());
        }
    }

    // cancelling and closing

    @Nested
    class CancelAndClose {

        @Test
        void testCancellingTheFutureClosesTheConnectionToTheServer() throws Exception {
            // a server that reads the request and then waits until the client closes the socket
            try (ServerSocket serverSocket = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))) {
                CountDownLatch requestReceived = new CountDownLatch(1);
                CountDownLatch clientClosed = new CountDownLatch(1);
                Thread serverThread = new Thread(() -> {
                    try (Socket socket = serverSocket.accept()) {
                        InputStream input = socket.getInputStream();
                        int count = 0;
                        // read up to the end of the request headers
                        while (count < 4) {
                            int b = input.read();
                            if (b == -1) {
                                return;
                            }
                            count = (b == '\r' || b == '\n') ? count + 1 : 0;
                        }
                        requestReceived.countDown();
                        // nothing is sent back; a read that ends tells that the client closed the socket
                        if (input.read() == -1) {
                            clientClosed.countDown();
                        }
                    } catch (IOException e) {
                        clientClosed.countDown();
                    }
                });
                serverThread.setDaemon(true);
                serverThread.start();

                try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                    CompletableFuture<Integer> future = connection.get(URI.create("http://localhost:" + serverSocket.getLocalPort() + "/v1/get"), null, STATUS_CODE);
                    assertTrue(requestReceived.await(WAIT_SECONDS, TimeUnit.SECONDS));

                    assertTrue(future.cancel(true));

                    assertTrue(future.isCancelled());
                    // long before the socket timeout of the connection (20 seconds) would have closed it
                    assertTrue(clientClosed.await(5, TimeUnit.SECONDS), "the socket to the server was not closed");
                    assertThrows(java.util.concurrent.CancellationException.class, () -> future.get(WAIT_SECONDS, TimeUnit.SECONDS));
                }
            }
        }

        @Test
        void testCancellingBeforeTheHandlerRunsDoesNotCallTheHandler() throws Exception {
            try (TestServer server = new TestServer().start().respond(plainResponse(200, "ok")).delayEachRequest(300);
                    AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {

                AtomicReference<Boolean> handlerCalled = new AtomicReference<>(false);
                CompletableFuture<Integer> future = connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> {
                    handlerCalled.set(true);
                    return statusCode;
                });
                Thread.sleep(50);
                future.cancel(true);

                Thread.sleep(600);
                assertFalse(handlerCalled.get());
                assertTrue(future.isCancelled());
            }
        }

        @Test
        void testCancellingTheFutureReleasesAReusedConnection() throws Exception {
            // the first request is answered, so the second one is sent on the same connection: that connection has to be closed when it is cancelled
            try (HoldingServer server = new HoldingServer(1);
                    AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                assertEquals(200, await(connection.get(server.uri(), null, STATUS_CODE)));

                CompletableFuture<Integer> future = connection.get(server.uri(), null, STATUS_CODE);
                assertTrue(server.awaitHeldRequest());
                assertEquals(1, server.connections(), "the connection was not reused");

                assertTrue(future.cancel(true));

                assertTrue(server.awaitClientClosed(), "the reused connection was not closed");
            }
        }

        @Test
        void testTimingOutTheFutureClosesTheConnectionToTheServer() throws Exception {
            try (HoldingServer server = new HoldingServer(0);
                    AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                CompletableFuture<Integer> future = TestFutures.orTimeout(connection.get(server.uri(), null, STATUS_CODE), 300, TimeUnit.MILLISECONDS);

                assertInstanceOf(TimeoutException.class, failureOf(future));

                // long before the socket timeout of the connection (20 seconds) would have closed it
                assertTrue(server.awaitClientClosed(), "the request went on after the timeout");
            }
        }

        @Test
        void testTimingOutTheFutureReleasesAReusedConnection() throws Exception {
            try (HoldingServer server = new HoldingServer(1);
                    AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                assertEquals(200, await(connection.get(server.uri(), null, STATUS_CODE)));

                CompletableFuture<Integer> future = TestFutures.orTimeout(connection.get(server.uri(), null, STATUS_CODE), 300, TimeUnit.MILLISECONDS);

                assertInstanceOf(TimeoutException.class, failureOf(future));
                assertEquals(1, server.connections(), "the connection was not reused");
                assertTrue(server.awaitClientClosed(), "the request went on after the timeout");
            }
        }

        @Test
        void testCompletingTheFutureInAnotherWayClosesTheConnectionToTheServer() throws Exception {
            try (HoldingServer server = new HoldingServer(0);
                    AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                CompletableFuture<Integer> future = connection.get(server.uri(), null, STATUS_CODE);
                assertTrue(server.awaitHeldRequest());

                assertTrue(future.complete(-1));

                assertTrue(server.awaitClientClosed(), "the request went on after the future was completed");
            }
        }

        @Test
        void testCompletedRequestsAreNotAffectedByTheCancellationOfTheirFuture() throws Exception {
            // a request that has ended does not close its connection when its future is cancelled afterwards: the next request reuses the connection
            try (HoldingServer server = new HoldingServer(2);
                    AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                CompletableFuture<Integer> first = connection.get(server.uri(), null, STATUS_CODE);
                assertEquals(200, await(first));
                first.cancel(true);

                assertEquals(200, await(connection.get(server.uri(), null, STATUS_CODE)));

                assertEquals(1, server.connections());
            }
        }

        @Test
        void testCloseIsIdempotent() throws Exception {
            AsyncDefaultConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT);

            connection.close();
            connection.close();
            connection.close();
        }

        @Test
        void testRequestAfterCloseFails() throws Exception {
            try (TestServer server = new TestServer().start().respond(plainResponse(200, "ok"))) {
                AsyncDefaultConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT);
                connection.close();

                CompletableFuture<Integer> future = connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE);

                assertInstanceOf(IllegalStateException.class, failureOf(future));
                assertEquals(0, server.requestCount());
            }
        }

        @Test
        void testClosingFailsRequestsThatAreRunning() throws Exception {
            try (TestServer server = new TestServer().start().respond(plainResponse(200, "ok")).delayEachRequest(1500)) {
                AsyncDefaultConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT);
                CompletableFuture<Integer> future = connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE);
                Thread.sleep(200);

                connection.close();

                Throwable failure = failureOf(future);
                assertInstanceOf(CommunicationException.class, failure);
            }
        }
    }

    // the limits

    @Nested
    class Limits {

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
        void testResponseUpToTheLimitIsAccepted() throws Exception {
            byte[] data = new byte[AsyncDefaultConnectionBuilder.DEFAULT_MAX_BODY_SIZE];
            server.respond(request -> {
                MockResponse response = TestServer.emptyResponse(200);
                response.addHeader("Content-Type", "application/octet-stream");
                response.setBody(new Buffer().write(data));
                return response;
            });

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                int length = await(connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> readFully(bodyStream).length));

                assertEquals(data.length, length);
            }
        }

        @Test
        void testResponseOverTheLimitFailsTheFuture() throws Exception {
            byte[] data = new byte[AsyncDefaultConnectionBuilder.DEFAULT_MAX_BODY_SIZE + 1];
            server.respond(request -> {
                MockResponse response = TestServer.emptyResponse(200);
                response.addHeader("Content-Type", "application/octet-stream");
                response.setBody(new Buffer().write(data));
                return response;
            });

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                CompletableFuture<Integer> future = connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE);

                Throwable failure = failureOf(future);
                assertInstanceOf(CommunicationException.class, failure);
                assertInstanceOf(IOException.class, failure.getCause());
            }
        }

        @Test
        void testMaxBodySizeCanBeSet() throws Exception {
            assertThrows(IllegalArgumentException.class, () -> new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withMaxBodySize(0));
            assertThrows(IllegalArgumentException.class, () -> new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withMaxBodySize(-1));

            int limit = 1000;
            server.respond(request -> {
                MockResponse response = TestServer.emptyResponse(200);
                response.addHeader("Content-Type", "application/octet-stream");
                response.setBody(new Buffer().write(new byte[limit + 1]));
                return response;
            });
            try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withMaxBodySize(limit).build()) {
                // a response over the limit fails
                assertInstanceOf(CommunicationException.class, failureOf(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));
            }

            // up to the limit is accepted, also if that is more than the default
            server.respond(request -> {
                MockResponse response = TestServer.emptyResponse(200);
                response.addHeader("Content-Type", "application/octet-stream");
                response.setBody(new Buffer().write(new byte[limit]));
                return response;
            });
            try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withMaxBodySize(limit).build()) {
                int length = await(connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> readFully(bodyStream).length));
                assertEquals(limit, length);
            }
        }

        @Test
        void testFilesAreNotLimitedByTheMaxBodySize() throws Exception {
            // the files of a multipart request are not kept in memory, so they are not limited like a response is
            try (UploadServer uploadServer = new UploadServer();
                    AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withMaxBodySize(1000).build()) {
                int size = 100 * 1000;
                MultipartFormDataObject multipart = new MultipartFormDataObject();
                multipart.addFile("file", new UploadableFile("big.bin", new ClosingStream(size, false), "application/octet-stream", size));

                assertEquals(200, await(connection.post(uploadServer.uri(), null, multipart, STATUS_CODE)));

                assertTrue(uploadServer.awaitFinished());
                assertTrue(uploadServer.received() > size);
            }
        }

        @Test
        void testMaxConnections() throws Exception {
            server.delayEachRequest(300);

            try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withMaxConnections(3).build()) {
                List<CompletableFuture<Integer>> futures = new ArrayList<>();
                for (int i = 0; i < 12; i++) {
                    futures.add(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
                }
                for (CompletableFuture<Integer> future : futures) {
                    assertEquals(200, await(future));
                }
            }

            assertEquals(12, server.requestCount());
            assertEquals(3, server.maxInFlight());
        }

        @Test
        void testDefaultMaxConnections() throws Exception {
            server.delayEachRequest(300);

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                List<CompletableFuture<Integer>> futures = new ArrayList<>();
                for (int i = 0; i < CommunicatorConfiguration.DEFAULT_MAX_CONNECTIONS * 3; i++) {
                    futures.add(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
                }
                for (CompletableFuture<Integer> future : futures) {
                    assertEquals(200, await(future));
                }
            }

            assertEquals(CommunicatorConfiguration.DEFAULT_MAX_CONNECTIONS, server.maxInFlight());
        }

        @Test
        void testMaxTotalConnectionsIsTwentyMoreThanMaxConnections() throws Exception {
            server.delayEachRequest(400);

            ProxyConfiguration proxyConfiguration = new ProxyConfiguration(server.uri());
            try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT)
                    .withMaxConnections(1)
                    .withProxyConfiguration(proxyConfiguration)
                    .build()) {

                List<CompletableFuture<Integer>> futures = new ArrayList<>();
                for (int i = 0; i < 30; i++) {
                    futures.add(connection.get(URI.create("http://target" + i + ".invalid/v1/get"), null, STATUS_CODE));
                }
                for (CompletableFuture<Integer> future : futures) {
                    assertEquals(200, await(future));
                }
            }

            assertEquals(21, server.maxInFlight());
        }
    }

    // the same settings as the synchronous connection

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

        private List<Integer> sequenceNumbers() {
            List<Integer> result = new ArrayList<>();
            for (RecordedRequest request : server.requests()) {
                result.add(request.getSequenceNumber());
            }
            return result;
        }

        @Test
        void testConnectionsAreReusedByDefault() throws Exception {
            try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).build()) {
                for (int i = 0; i < 3; i++) {
                    assertEquals(200, await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));
                }
            }

            assertEquals(Arrays.asList(0, 1, 2), sequenceNumbers());
        }

        @Test
        void testConnectionReuseOff() throws Exception {
            try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withConnectionReuse(false).build()) {
                for (int i = 0; i < 3; i++) {
                    assertEquals(200, await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));
                }
            }

            assertEquals(Arrays.asList(0, 0, 0), sequenceNumbers());
        }

        @Test
        void testCloseIdleConnections() throws Exception {
            try (AsyncPooledConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).build()) {
                assertEquals(200, await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));

                connection.closeIdleConnections(0, TimeUnit.MILLISECONDS);

                assertEquals(200, await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));
            }

            assertEquals(Arrays.asList(0, 0), sequenceNumbers());
        }

        @Test
        void testNegativeTimeoutsMeanNoTimeout() throws Exception {
            // the previous HTTP client accepted a negative timeout, as 'undefined'
            try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(-1, -1).build()) {
                assertEquals(200, await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));
            }
        }

        @Test
        void testNegativeIdleTimeClosesAllIdleConnections() throws Exception {
            try (AsyncPooledConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).build()) {
                assertEquals(200, await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));

                connection.closeIdleConnections(-1, TimeUnit.MILLISECONDS);

                assertEquals(200, await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));
            }

            assertEquals(Arrays.asList(0, 0), sequenceNumbers());
        }

        @Test
        void testCloseExpiredConnections() throws Exception {
            server.respond(request -> {
                MockResponse response = plainResponse(200, "ok").apply(request);
                response.addHeader("Keep-Alive", "timeout=1");
                return response;
            });

            try (AsyncPooledConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).build()) {
                assertEquals(200, await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));

                Thread.sleep(1500);
                connection.closeExpiredConnections();

                assertEquals(200, await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));
            }

            assertEquals(Arrays.asList(0, 0), sequenceNumbers());
        }

        @Test
        void testProxyWithoutAuthentication() throws Exception {
            try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT)
                    .withProxyConfiguration(new ProxyConfiguration(server.uri()))
                    .build()) {

                assertEquals(200, await(connection.get(URI.create("http://target.invalid/v1/get"), headers("X-Test", "1"), STATUS_CODE)));
            }

            RecordedRequest request = server.requests().get(0);
            assertEquals("GET http://target.invalid/v1/get HTTP/1.1", request.getRequestLine());
            assertEquals("target.invalid", request.getHeader("Host"));
            assertNull(request.getHeader("Proxy-Authorization"));
            assertNull(request.getHeader("Upgrade"));
            assertTrue(request.getHeader("Connection") == null || !Objects.requireNonNull(request.getHeader("Connection")).toLowerCase().contains("upgrade"));
        }

        @Test
        void testProxyWithAuthentication() throws Exception {
            ProxyConfiguration proxyConfiguration = new ProxyConfiguration(server.uri(), "test-username", "test-password");

            try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).withProxyConfiguration(proxyConfiguration).build()) {
                for (int i = 0; i < 3; i++) {
                    assertEquals(200, await(connection.post(URI.create("http://target.invalid/v1/post"), null, "{}", STATUS_CODE)));
                }
            }

            assertEquals(3, server.requestCount());
            String expected = "Basic " + Base64.getEncoder().encodeToString("test-username:test-password".getBytes(StandardCharsets.UTF_8));
            for (RecordedRequest request : server.requests()) {
                assertEquals(expected, request.getHeader("Proxy-Authorization"));
            }
        }

        @Test
        void testSystemProxy() throws Exception {
            String[] properties = { "http.proxyHost", "http.proxyPort", "http.nonProxyHosts" };
            String[] previous = new String[properties.length];
            for (int i = 0; i < properties.length; i++) {
                previous[i] = System.getProperty(properties[i]);
            }
            System.setProperty("http.proxyHost", server.host());
            System.setProperty("http.proxyPort", Integer.toString(server.port()));
            System.setProperty("http.nonProxyHosts", "");
            try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT).build()) {
                assertEquals(200, await(connection.get(URI.create("http://target.invalid/v1/get"), null, STATUS_CODE)));
            } finally {
                for (int i = 0; i < properties.length; i++) {
                    if (previous[i] == null) {
                        System.clearProperty(properties[i]);
                    } else {
                        System.setProperty(properties[i], previous[i]);
                    }
                }
            }

            assertEquals("GET http://target.invalid/v1/get HTTP/1.1", server.requests().get(0).getRequestLine());
        }

        @Test
        void testReadTimeoutWhenNothingIsSent() throws Exception {
            server.respond(request -> {
                try {
                    Thread.sleep(600);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return plainResponse(200, "ok").apply(request);
            });

            long start = System.nanoTime();
            try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, 200).build()) {
                Throwable failure = failureOf(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));

                assertInstanceOf(CommunicationException.class, failure);
                assertInstanceOf(SocketTimeoutException.class, failure.getCause());
            }
            long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

            assertTrue(elapsed >= 150 && elapsed < 550, "elapsed " + elapsed);
        }

        @Test
        void testSocketTimeoutAppliesToEachReadAndNotToTheWholeResponse() throws Exception {
            String body = "0123456789";
            server.respond(request -> {
                MockResponse response = plainResponse(200, body).apply(request);
                response.throttleBody(1, 80, TimeUnit.MILLISECONDS);
                return response;
            });

            try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, 400).build()) {
                assertEquals(body, await(connection.get(server.uri().resolve("/v1/get"), null, BODY)));
            }
        }

        @Test
        void testConnectionRefused() throws Exception {
            int port;
            try (ServerSocket serverSocket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
                port = serverSocket.getLocalPort();
            }

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                Throwable failure = failureOf(connection.get(URI.create("http://localhost:" + port + "/v1/get"), null, STATUS_CODE));

                assertInstanceOf(CommunicationException.class, failure);
                assertInstanceOf(IOException.class, failure.getCause());
            }
        }

        @Test
        void testUnknownHost() throws Exception {
            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                Throwable failure = failureOf(connection.get(URI.create("http://unknown-host.invalid/v1/get"), null, STATUS_CODE));

                assertInstanceOf(CommunicationException.class, failure);
                assertInstanceOf(java.net.UnknownHostException.class, failure.getCause());
            }
        }

        @Test
        void testGetThatGotNoResponseIsNotSentAgain() throws Exception {
            server.respond(request -> new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                assertInstanceOf(CommunicationException.class, failureOf(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));
            }

            assertEquals(1, server.requestCount());
        }

        @Test
        void testPostThatGotNoResponseIsNotSentAgain() throws Exception {
            server.respond(request -> new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                assertInstanceOf(CommunicationException.class, failureOf(connection.post(server.uri().resolve("/v1/post"), null, "{}", STATUS_CODE)));
            }

            assertEquals(1, server.requestCount());
        }

        @Test
        void testServiceUnavailableAndTooManyRequestsAreNotRetried() throws Exception {
            server.respond(request -> {
                MockResponse response = plainResponse(503, "unavailable").apply(request);
                response.addHeader("Retry-After", "1");
                return response;
            });

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                assertEquals(503, await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));
                assertEquals(503, await(connection.post(server.uri().resolve("/v1/post"), null, "{}", STATUS_CODE)));
            }

            assertEquals(2, server.requestCount());
        }

        @Test
        void testRedirects() throws Exception {
            server.respond(request -> {
                if ("/v1/start".equals(request.getPath())) {
                    assertNotNull(request.getMethod());
                    MockResponse response = TestServer.emptyResponse(request.getMethod().equals("GET") ? 302 : 307);
                    response.addHeader("Location", "/v1/target");
                    response.addHeader("Content-Length", "0");
                    return response;
                }
                return plainResponse(200, "target").apply(request);
            });

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                // a GET follows the redirect, a request with a body does not
                assertEquals(200, await(connection.get(server.uri().resolve("/v1/start"), null, STATUS_CODE)));
                assertEquals(2, server.requestCount());
                assertEquals(307, await(connection.post(server.uri().resolve("/v1/start"), null, "{}", STATUS_CODE)));
                assertEquals(3, server.requestCount());
            }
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

        private AsyncDefaultConnectionBuilder builder() {
            return new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, SOCKET_TIMEOUT);
        }

        @Test
        void testHttpsWithTrustedCertificate() throws Exception {
            server = new TestServer().startHttps(certificate.serverContext(), "TLSv1.2").respond(plainResponse(200, "ok"));

            try (AsyncConnection connection = builder().withSslContext(certificate.clientContext()).build()) {
                assertEquals(200, await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));
            }

            assertEquals("TLS_1_2", server.requests().get(0).getTlsVersion().name());
            // the platform is reached with HTTP/1.1 also over TLS
            assertTrue(server.requests().get(0).getRequestLine().endsWith("HTTP/1.1"));
        }

        @Test
        void testHttpsProtocols() throws Exception {
            server = new TestServer().startHttps(certificate.serverContext(), "TLSv1.2").respond(plainResponse(200, "ok"));

            Set<String> defaults = CommunicatorConfiguration.DEFAULT_HTTPS_PROTOCOLS;
            for (Set<String> protocols : Arrays.<Set<String>>asList(defaults, Collections.<String>emptySet(), null)) {
                try (AsyncConnection connection = builder().withSslContext(certificate.clientContext()).withHttpsProtocols(protocols).build()) {
                    assertEquals(200, await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));
                }
            }

            Set<String> notOffered = new HashSet<>(Collections.singletonList("TLSv1.1"));
            try (AsyncConnection connection = builder().withSslContext(certificate.clientContext()).withHttpsProtocols(notOffered).build()) {
                assertInstanceOf(CommunicationException.class, failureOf(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));
            }
        }

        @Test
        void testHostNameVerification() throws Exception {
            server = new TestServer().startHttps(certificate.serverContext(), "TLSv1.2").respond(plainResponse(200, "ok"));
            URI byAddress = server.uri("https", "127.0.0.1").resolve("/v1/get");

            try (AsyncConnection connection = builder().withSslContext(certificate.clientContext()).build()) {
                assertInstanceOf(CommunicationException.class, failureOf(connection.get(byAddress, null, STATUS_CODE)));
            }
            assertEquals(0, server.requestCount());

            try (AsyncConnection connection = builder().withSslContext(certificate.clientContext()).withHostnameVerifier((hostname, session) -> true).build()) {
                assertEquals(200, await(connection.get(byAddress, null, STATUS_CODE)));
            }
        }

        @Test
        void testCertificateThatIsNotTrusted() throws Exception {
            server = new TestServer().startHttps(certificate.serverContext(), "TLSv1.2").respond(plainResponse(200, "ok"));

            try (AsyncConnection connection = builder().build()) {
                assertInstanceOf(CommunicationException.class, failureOf(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));
            }
            assertEquals(0, server.requestCount());
        }
    }

    // logging

    @Nested
    class Logging {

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
        void testGetIsLoggedAsRequestAndResponse() throws Exception {
            TestLogger logger = new TestLogger();
            server.respond(jsonResponse(200, "{\"result\":\"OK\"}"));

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.enableLogging(logger);

                await(connection.get(server.uri().resolve("/v1/get?a=b"), headers("X-Test", "1", "Authorization", "Bearer secret"), STATUS_CODE));
            }

            assertEquals(2, logger.messages.size());
            String request = logger.messages.get(0);
            String response = logger.messages.get(1);
            assertThat(request, containsString("method:       'GET'"));
            assertThat(request, containsString("uri:          '/v1/get?a=b'"));
            assertThat(request, containsString("X-Test=\"1\""));
            assertThat(request, containsString("Authorization=\"********\""));
            assertThat(request, not(containsString("secret")));
            assertThat(request, not(containsString("body:")));
            assertThat(response, containsString("status-code:  '200'"));
            assertThat(response, containsString("content-type: 'application/json'"));
            assertThat(response, containsString("{\"result\":\"OK\"}"));
            // both messages have the same request id
            assertEquals(requestId(request), requestId(response));
            // the response is logged on a thread of the completion executor, never on an I/O thread
            assertThat(logger.threads.get(1), containsString("-completion-"));
        }

        @Test
        void testPostBodyIsObfuscated() throws Exception {
            TestLogger logger = new TestLogger();
            server.respond(jsonResponse(201, "{\"payment\":{\"id\":\"1\"}}"));

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.enableLogging(logger);
                connection.setBodyObfuscator(BodyObfuscator.custom()
                        .obfuscateAll("cardSecurityCode")
                        .obfuscateAllButLast(4, "cardNumber")
                        .obfuscateAllButLast(4, "expiryDate")
                        .build());

                String body = "{\"card\":{\"cardSecurityCode\":\"123\",\"cardNumber\":\"1234567890123456\",\"expiryDate\":\"122024\"}}";
                await(connection.post(server.uri().resolve("/v1/created"), null, body, STATUS_CODE));
            }

            String request = logger.messages.get(0);
            assertThat(request, containsString("method:       'POST'"));
            assertThat(request, containsString("content-type: 'application/json; charset=UTF-8'"));
            assertThat(request, containsString("Content-Type=\"application/json; charset=UTF-8\""));
            assertThat(request, containsString("Content-Length="));
            assertThat(request, containsString("\"cardSecurityCode\":\"***\""));
            assertThat(request, containsString("\"cardNumber\":\"************3456\""));
            assertThat(request, containsString("\"expiryDate\":\"**2024\""));
        }

        @Test
        void testBinaryContentIsNotLogged() throws Exception {
            TestLogger logger = new TestLogger();
            byte[] data = new byte[1024];
            new Random(4).nextBytes(data);
            server.respond(request -> {
                MockResponse response = TestServer.emptyResponse(200);
                response.addHeader("Content-Type", "application/octet-stream");
                response.setBody(new Buffer().write(data));
                return response;
            });

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.enableLogging(logger);

                MultipartFormDataObject multipart = new MultipartFormDataObject();
                multipart.addFile("file", new UploadableFile("dummy.bin", new ByteArrayInputStream(data), "application/octet-stream", data.length));
                await(connection.post(server.uri().resolve("/binaryRequest"), null, multipart, STATUS_CODE));
            }

            assertThat(logger.messages.get(0), containsString("body:         '<binary content>'"));
            assertThat(logger.messages.get(0), containsString("Content-Length="));
            assertThat(logger.messages.get(1), containsString("body:         '<binary content>'"));
        }

        @Test
        void testVoidResponseIsLoggedWithAnEmptyBody() throws Exception {
            TestLogger logger = new TestLogger();
            server.respond(voidResponse());

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.enableLogging(logger);

                await(connection.delete(server.uri().resolve("/v1/void"), null, STATUS_CODE));
            }

            assertThat(logger.messages.get(1), containsString("status-code:  '204'"));
            assertThat(logger.messages.get(1), containsString("body:         ''"));
        }

        @Test
        void testErrorIsLoggedWithTheException() throws Exception {
            TestLogger logger = new TestLogger();
            server.respond(request -> {
                try {
                    Thread.sleep(300);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return plainResponse(200, "ok").apply(request);
            });

            try (AsyncConnection connection = new AsyncDefaultConnectionBuilder(CONNECT_TIMEOUT, 100).build()) {
                connection.enableLogging(logger);

                assertInstanceOf(CommunicationException.class, failureOf(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));
            }

            assertEquals(2, logger.messages.size());
            assertThat(logger.messages.get(1), containsString("Error occurred for outgoing request (requestId='" + requestId(logger.messages.get(0)) + "'"));
            assertInstanceOf(SocketTimeoutException.class, logger.thrown.get(1));
            assertThat(logger.threads.get(1), containsString("-completion-"));
        }

        @Test
        void testHandlerExceptionIsNotLogged() throws Exception {
            TestLogger logger = new TestLogger();

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.enableLogging(logger);

                failureOf(connection.get(server.uri().resolve("/v1/get"), null, (statusCode, bodyStream, headers) -> {
                    throw new IllegalStateException("from the handler");
                }));
            }

            // the request and the response, and no error
            assertEquals(2, logger.messages.size());
            assertNull(logger.thrown.get(0));
            assertNull(logger.thrown.get(1));
        }

        @Test
        void testLoggerThatThrowsDoesNotReplaceTheErrorOfTheCall() throws Exception {
            ThrowingLogger throwingLogger = new ThrowingLogger();
            URI refused;
            try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
                refused = URI.create("http://localhost:" + socket.getLocalPort() + "/v1/get");
            }

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.enableLogging(throwingLogger);

                // the error of the call is reported, and not the one of the logger
                Throwable failure = failureOf(connection.get(refused, null, STATUS_CODE));
                assertInstanceOf(CommunicationException.class, failure);
                assertInstanceOf(java.net.ConnectException.class, failure.getCause());
            }

            // the request and the message that it could not be logged, the error and the message that it could not be logged
            assertTrue(throwingLogger.calls.get() >= 3, "logger calls: " + throwingLogger.calls.get());
        }

        @Test
        void testLoggerThatThrowsDoesNotFailTheCall() throws Exception {
            ThrowingLogger throwingLogger = new ThrowingLogger();

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.enableLogging(throwingLogger);

                // the platform has processed the request: the result must not get lost because of the logger
                assertEquals(200, await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE)));
            }

            assertEquals(1, server.requestCount());
            // the request and the response, and for each the message that it could not be logged
            assertEquals(4, throwingLogger.calls.get());
        }

        @Test
        void testCustomObfuscators() throws Exception {
            TestLogger logger = new TestLogger();
            server.respond(request -> {
                MockResponse response = TestServer.emptyResponse(200);
                response.addHeader("Content-Type", "application/json");
                response.addHeader("X-Secret", "response-secret");
                response.setBody("{\"secret\":\"response-secret\",\"other\":\"response-visible\"}");
                return response;
            });

            try (AsyncConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                connection.enableLogging(logger);
                connection.setHeaderObfuscator(HeaderObfuscator.custom().obfuscateAll("X-Secret").build());
                connection.setBodyObfuscator(BodyObfuscator.custom().obfuscateAll("secret").build());

                String body = "{\"secret\":\"request-secret\",\"other\":\"request-visible\"}";
                await(connection.post(server.uri().resolve("/v1/post"), headers("X-Secret", "request-secret"), body, STATUS_CODE));
            }

            String request = logger.messages.get(0);
            String response = logger.messages.get(1);
            assertThat(request, containsString("X-Secret=\"" + stars("request-secret") + "\""));
            assertThat(request, containsString("\"secret\":\"" + stars("request-secret") + "\""));
            assertThat(request, containsString("request-visible"));
            assertThat(request, not(containsString("request-secret")));
            assertThat(response, containsString("X-Secret=\"" + stars("response-secret") + "\""));
            assertThat(response, containsString("response-visible"));
            assertThat(response, not(containsString("response-secret")));
        }

        @Test
        void testLoggingCanBeSwitchedOffAndOn() throws Exception {
            TestLogger logger = new TestLogger();

            try (AsyncDefaultConnection connection = new AsyncDefaultConnection(CONNECT_TIMEOUT, SOCKET_TIMEOUT)) {
                await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
                assertEquals(0, logger.messages.size());

                connection.enableLogging(logger);
                await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
                assertEquals(2, logger.messages.size());

                connection.disableLogging();
                await(connection.get(server.uri().resolve("/v1/get"), null, STATUS_CODE));
                assertEquals(2, logger.messages.size());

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

        private String requestId(String message) {
            java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("requestId='([-a-zA-Z0-9]+)'").matcher(message);
            assertTrue(matcher.find(), message);
            return matcher.group(1);
        }
    }
}
