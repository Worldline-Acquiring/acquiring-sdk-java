package com.worldline.acquiring.sdk.java.util;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

/**
 * A small local HTTP(S) server for the connection tests, on MockWebServer. It records every request, counts how many requests are being handled at the
 * same time, and answers each request with the response of the current handler.
 */
public final class TestServer implements AutoCloseable {

    private final MockWebServer server = new MockWebServer();
    private final List<RecordedRequest> requests = Collections.synchronizedList(new ArrayList<>());
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger maxInFlight = new AtomicInteger();

    private volatile Function<RecordedRequest, MockResponse> handler = request -> new MockResponse().setResponseCode(500);
    private volatile int handlingDelayMillis;
    private volatile boolean https;

    public TestServer() {
        server.setDispatcher(new Dispatcher() {

            @Override
            public MockResponse dispatch(RecordedRequest request) throws InterruptedException {
                requests.add(request);
                int current = inFlight.incrementAndGet();
                maxInFlight.accumulateAndGet(current, Math::max);
                try {
                    if (handlingDelayMillis > 0) {
                        Thread.sleep(handlingDelayMillis);
                    }
                    return handler.apply(request);
                } finally {
                    inFlight.decrementAndGet();
                }
            }
        });
    }

    /**
     * Starts the server as an HTTP server.
     */
    public TestServer start() throws IOException {
        server.start(InetAddress.getByName("127.0.0.1"), 0);
        return this;
    }

    /**
     * Starts the server as an HTTPS server that only offers the given protocols.
     *
     * @param protocols The TLS protocols to enable; null to leave the defaults.
     */
    public TestServer startHttps(SSLContext sslContext, String... protocols) throws IOException {
        SSLSocketFactory socketFactory = sslContext.getSocketFactory();
        https = true;
        server.useHttps(protocols != null && protocols.length > 0 ? new RestrictedProtocols(socketFactory, protocols) : socketFactory, false);
        return start();
    }

    /**
     * Sets the handler that creates the response for each request. It runs on a server thread.
     */
    public TestServer respond(Function<RecordedRequest, MockResponse> handler) {
        this.handler = handler;
        return this;
    }

    /**
     * Makes the server wait this long before it handles each request; the request counts as being in flight during that time.
     */
    public TestServer delayEachRequest(int millis) {
        this.handlingDelayMillis = millis;
        return this;
    }

    /**
     * @return The host name to use in URIs. The server listens on the IPv4 loopback address, which "localhost" resolves to.
     */
    public String host() {
        return "localhost";
    }

    public int port() {
        return server.getPort();
    }

    public URI uri() {
        return URI.create((https ? "https" : "http") + "://" + host() + ":" + port());
    }

    public URI uri(String scheme, String host) {
        return URI.create(scheme + "://" + host + ":" + port());
    }

    public List<RecordedRequest> requests() {
        synchronized (requests) {
            return new ArrayList<>(requests);
        }
    }

    public int requestCount() {
        return requests.size();
    }

    /**
     * @return The highest number of requests that were being handled at the same time.
     */
    public int maxInFlight() {
        return maxInFlight.get();
    }

    @Override
    public void close() throws IOException {
        server.shutdown();
    }

    // response utility methods

    /**
     * @return An empty response that has no headers yet, not even a content length. The order in which headers are added is the order on the wire.
     */
    public static MockResponse emptyResponse(int statusCode) {
        MockResponse response = new MockResponse().setResponseCode(statusCode);
        response.removeHeader("Content-Length");
        return response;
    }

    public static byte[] readResource(Class<?> owner, String resource) throws IOException {
        try (InputStream stream = owner.getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IOException("Resource not found: " + resource);
            }
            java.io.ByteArrayOutputStream result = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int len;
            while ((len = stream.read(buffer)) != -1) {
                result.write(buffer, 0, len);
            }
            return result.toByteArray();
        }
    }

    private static final class RestrictedProtocols extends SSLSocketFactory {

        private final SSLSocketFactory delegate;
        private final String[] protocols;

        RestrictedProtocols(SSLSocketFactory delegate, String[] protocols) {
            this.delegate = delegate;
            this.protocols = protocols.clone();
        }

        private Socket restrict(Socket socket) {
            ((SSLSocket) socket).setEnabledProtocols(protocols);
            return socket;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return delegate.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return delegate.getSupportedCipherSuites();
        }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            return restrict(delegate.createSocket(s, host, port, autoClose));
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return restrict(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return restrict(delegate.createSocket(host, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return restrict(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return restrict(delegate.createSocket(address, port, localAddress, localPort));
        }
    }
}
