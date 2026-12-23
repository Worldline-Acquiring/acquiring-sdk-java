package com.worldline.acquiring.sdk.java.communication;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;

import org.apache.hc.client5.http.async.methods.SimpleHttpRequest;
import org.apache.hc.client5.http.async.methods.SimpleRequestProducer;
import org.apache.hc.client5.http.auth.AuthCache;
import org.apache.hc.client5.http.config.TlsConfig;
import org.apache.hc.client5.http.impl.async.CloseableHttpAsyncClient;
import org.apache.hc.client5.http.impl.async.HttpAsyncClientBuilder;
import org.apache.hc.client5.http.impl.async.HttpAsyncClients;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManager;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder;
import org.apache.hc.client5.http.protocol.HttpClientContext;
import org.apache.hc.core5.concurrent.FutureCallback;
import org.apache.hc.core5.http.ConnectionReuseStrategy;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpMessage;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.Message;
import org.apache.hc.core5.http.Method;
import org.apache.hc.core5.http.message.BasicHttpRequest;
import org.apache.hc.core5.http.nio.AsyncRequestProducer;
import org.apache.hc.core5.http.nio.entity.AbstractBinAsyncEntityConsumer;
import org.apache.hc.core5.http.nio.support.BasicRequestProducer;
import org.apache.hc.core5.http.nio.support.BasicResponseConsumer;
import org.apache.hc.core5.http2.HttpVersionPolicy;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.reactor.IOReactorConfig;
import org.apache.hc.core5.util.TimeValue;

import com.worldline.acquiring.sdk.java.CommunicatorConfiguration;
import com.worldline.acquiring.sdk.java.ProxyConfiguration;
import com.worldline.acquiring.sdk.java.logging.BodyObfuscator;
import com.worldline.acquiring.sdk.java.logging.CommunicatorLogger;
import com.worldline.acquiring.sdk.java.logging.HeaderObfuscator;

/**
 * Default implementation of the {@link AsyncConnection} interface, on the asynchronous client of Apache HttpClient.
 * <p>
 * Instances of this class are thread safe, and can be used to send requests from multiple threads at the same time.
 * Instances should be closed when they are no longer needed. Connections are pooled and, unless connection reuse is turned off, reused.
 * <p>
 * Use {@link AsyncDefaultConnectionBuilder} to create instances with other settings than the defaults.
 */
public final class AsyncDefaultConnection implements AsyncPooledConnection {

    private static final Charset CHARSET = StandardCharsets.UTF_8;

    private static final AtomicInteger POOL_NUMBER = new AtomicInteger();

    private final CloseableHttpAsyncClient httpClient;

    private final PoolingAsyncClientConnectionManager connectionManager;

    // BasicAuthCache is thread safe; it is null if there is no proxy with credentials
    private final AuthCache proxyAuthCache;

    private final Executor completionExecutor;

    // the largest response body that is accepted: a response is kept in memory
    private final int maxBodySize;

    // the executor that this connection created and has to stop; null if the executor was given
    private final ThreadPoolExecutor ownedExecutor;

    // reads the files of the multipart requests that are being sent: reading a file blocks, so that is not done on an I/O thread. A thread is used only
    // while a request sends its files, so at most one for each connection that is in use.
    private final ThreadPoolExecutor uploadExecutor;

    private final ConnectionLogging logging = new ConnectionLogging();

    private final AtomicBoolean closed = new AtomicBoolean();

    // the futures of the requests that are running: closing the connection fails them
    private final Set<CompletableFuture<?>> running = ConcurrentHashMap.newKeySet();

    /**
     * Creates a new connection with the given timeouts, the default number of maximum connections, no proxy and the default HTTPS protocols.
     *
     * @see CommunicatorConfiguration#DEFAULT_MAX_CONNECTIONS
     * @see CommunicatorConfiguration#DEFAULT_HTTPS_PROTOCOLS
     */
    public AsyncDefaultConnection(int connectTimeout, int socketTimeout) {
        this(
                connectTimeout,
                socketTimeout,
                CommunicatorConfiguration.DEFAULT_MAX_CONNECTIONS,
                true,
                null,
                null,
                CommunicatorConfiguration.DEFAULT_HTTPS_PROTOCOLS,
                null,
                null,
                AsyncDefaultConnectionBuilder.DEFAULT_IO_THREADS,
                AsyncDefaultConnectionBuilder.DEFAULT_MAX_BODY_SIZE
        );
    }

    AsyncDefaultConnection(AsyncDefaultConnectionBuilder builder) {
        this(
                builder.connectTimeout,
                builder.socketTimeout,
                builder.maxConnections,
                builder.connectionReuse,
                builder.proxyConfiguration,
                builder.sslContext,
                builder.httpsProtocols,
                builder.hostnameVerifier,
                builder.completionExecutor,
                builder.ioThreads,
                builder.maxBodySize
        );
    }

    private AsyncDefaultConnection(int connectTimeout, int socketTimeout, int maxConnections, boolean connectionReuse,
            ProxyConfiguration proxyConfiguration, SSLContext sslContext, Set<String> httpsProtocols, HostnameVerifier hostnameVerifier,
            Executor completionExecutor, int ioThreads, int maxBodySize) {

        this.maxBodySize = maxBodySize;

        int poolNumber = POOL_NUMBER.incrementAndGet();
        String threadNamePrefix = "acquiring-sdk-async-" + poolNumber;

        if (completionExecutor != null) {
            this.completionExecutor = completionExecutor;
            this.ownedExecutor = null;
        } else {
            this.ownedExecutor = createCompletionExecutor(threadNamePrefix + "-completion-");
            this.completionExecutor = ownedExecutor;
        }

        uploadExecutor = createUploadExecutor(threadNamePrefix + "-upload-");

        connectionManager = createConnectionManager(connectTimeout, socketTimeout, maxConnections, sslContext, httpsProtocols, hostnameVerifier);
        proxyAuthCache = ClientSettings.createProxyAuthCache(proxyConfiguration);
        httpClient = createHttpClient(proxyConfiguration, connectionReuse, ioThreads, threadNamePrefix + "-io-");
        httpClient.start();
    }

    private static ThreadPoolExecutor createCompletionExecutor(String threadNamePrefix) {
        // a small, bounded pool: the threads stop when they have nothing to do
        int threads = 4;
        ThreadPoolExecutor executor = new ThreadPoolExecutor(threads, threads, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), daemonThreads(threadNamePrefix));
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    private static ThreadPoolExecutor createUploadExecutor(String threadNamePrefix) {
        // no threads until a file is uploaded, and the threads stop when they have nothing to do
        return new ThreadPoolExecutor(0, Integer.MAX_VALUE, 30, TimeUnit.SECONDS, new SynchronousQueue<>(), daemonThreads(threadNamePrefix));
    }

    private static ThreadFactory daemonThreads(String namePrefix) {
        AtomicInteger number = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, namePrefix + number.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    private static PoolingAsyncClientConnectionManager createConnectionManager(int connectTimeout, int socketTimeout, int maxConnections,
            SSLContext sslContext, Set<String> httpsProtocols, HostnameVerifier hostnameVerifier) {

        // the platform is reached with HTTP/1.1, as with the synchronous connection
        TlsConfig tlsConfig = TlsConfig.custom()
                .setVersionPolicy(HttpVersionPolicy.FORCE_HTTP_1)
                .build();

        return PoolingAsyncClientConnectionManagerBuilder.create()
                .setTlsStrategy(ClientSettings.createTlsStrategyBuilder(sslContext, httpsProtocols, hostnameVerifier).buildAsync())
                .setDefaultTlsConfig(tlsConfig)
                .setMaxConnPerRoute(maxConnections)
                .setMaxConnTotal(maxConnections + 20)
                .setDefaultConnectionConfig(ClientSettings.createConnectionConfig(connectTimeout, socketTimeout))
                .build();
    }

    private CloseableHttpAsyncClient createHttpClient(ProxyConfiguration proxyConfiguration, boolean connectionReuse, int ioThreads,
            String threadNamePrefix) {

        // automatic retries are turned off, so a request is never repeated without the caller knowing
        HttpAsyncClientBuilder builder = HttpAsyncClients.custom()
                .setConnectionManager(connectionManager)
                .setIOReactorConfig(IOReactorConfig.custom()
                        .setIoThreadCount(ioThreads)
                        // timeouts are checked at this interval; the default of one second would make a timeout of a few hundred milliseconds late
                        .setSelectInterval(TimeValue.ofMilliseconds(100))
                        .build())
                .setThreadFactory(daemonThreads(threadNamePrefix))
                .setDefaultRequestConfig(ClientSettings.createRequestConfig())
                .setRedirectStrategy(new ClientSettings.SafeMethodsRedirectStrategy())
                .disableAutomaticRetries();

        if (!connectionReuse) {
            ConnectionReuseStrategy noConnectionReuse = (request, response, context) -> false;
            builder = builder.setConnectionReuseStrategy(noConnectionReuse);
        }

        return builder
                .setRoutePlanner(ClientSettings.createRoutePlanner(proxyConfiguration))
                .setDefaultCredentialsProvider(ClientSettings.createCredentialsProvider(proxyConfiguration))
                .build();
    }

    @Override
    public void close() throws IOException {
        if (closed.compareAndSet(false, true)) {
            // requests that are still running fail
            httpClient.close(CloseMode.IMMEDIATE);
            for (CompletableFuture<?> future : running) {
                future.completeExceptionally(new CommunicationException(new IOException("The connection was closed")));
            }
            uploadExecutor.shutdown();
            if (ownedExecutor != null) {
                ownedExecutor.shutdown();
            }
        }
    }

    @Override
    public <R> CompletableFuture<R> get(URI uri, List<RequestHeader> requestHeaders, ResponseHandler<R> responseHandler) {
        return execute(Method.GET, uri, requestHeaders, null, responseHandler);
    }

    @Override
    public <R> CompletableFuture<R> delete(URI uri, List<RequestHeader> requestHeaders, ResponseHandler<R> responseHandler) {
        return execute(Method.DELETE, uri, requestHeaders, null, responseHandler);
    }

    @Override
    public <R> CompletableFuture<R> post(URI uri, List<RequestHeader> requestHeaders, String body, ResponseHandler<R> responseHandler) {
        return execute(Method.POST, uri, requestHeaders, createJsonBody(body), responseHandler);
    }

    @Override
    public <R> CompletableFuture<R> post(URI uri, List<RequestHeader> requestHeaders, MultipartFormDataObject multipart, ResponseHandler<R> responseHandler) {
        return executeMultipart(Method.POST, uri, requestHeaders, multipart, responseHandler);
    }

    @Override
    public <R> CompletableFuture<R> put(URI uri, List<RequestHeader> requestHeaders, String body, ResponseHandler<R> responseHandler) {
        return execute(Method.PUT, uri, requestHeaders, createJsonBody(body), responseHandler);
    }

    @Override
    public <R> CompletableFuture<R> put(URI uri, List<RequestHeader> requestHeaders, MultipartFormDataObject multipart, ResponseHandler<R> responseHandler) {
        return executeMultipart(Method.PUT, uri, requestHeaders, multipart, responseHandler);
    }

    private static RequestBody createJsonBody(String body) {
        if (body == null) {
            return null;
        }
        ContentType contentType = ContentType.create(ContentType.APPLICATION_JSON.getMimeType(), CHARSET);
        return new RequestBody(body.getBytes(CHARSET), contentType, ConnectionLogging.LogBody.text(body));
    }

    private <R> CompletableFuture<R> executeMultipart(Method method, URI uri, List<RequestHeader> requestHeaders, MultipartFormDataObject multipart,
            ResponseHandler<R> responseHandler) {

        // nothing is read here: the files are read, and sent, when the request is sent on a connection
        MultipartEntityProducer producer = new MultipartEntityProducer(multipart, uploadExecutor);
        ContentType contentType = ContentType.parse(multipart.getContentType());
        return execute(method, uri, requestHeaders, new RequestBody(producer, contentType, producer.getContentLength(), ConnectionLogging.LogBody.binary()),
                responseHandler);
    }

    private <R> CompletableFuture<R> execute(Method method, URI uri, List<RequestHeader> requestHeaders, RequestBody body, ResponseHandler<R> responseHandler) {
        if (closed.get()) {
            release(body);
            return failed(new IllegalStateException("The connection is closed"));
        }

        String requestId = UUID.randomUUID().toString();
        long startTime = System.currentTimeMillis();

        AsyncRequestProducer requestProducer = createRequestProducer(method, uri, requestHeaders, body);

        try {
            logRequest(method, uri, requestHeaders, body, requestId);
        } catch (RuntimeException e) {
            // the logger failed: the call fails, with a future like every other problem
            release(body);
            return failed(e);
        }

        HttpClientContext context = HttpClientContext.create();
        if (proxyAuthCache != null) {
            context.setAuthCache(proxyAuthCache);
        }

        CompletableFuture<R> result = new CompletableFuture<>();
        running.add(result);
        result.whenComplete((value, error) -> running.remove(result));

        FutureCallback<Message<HttpResponse, byte[]>> callback = new FutureCallback<Message<HttpResponse, byte[]>>() {

            @Override
            public void completed(Message<HttpResponse, byte[]> message) {
                // this is an I/O thread: only hand over
                dispatch(result, () -> handleResponse(message, requestId, startTime, responseHandler, result));
            }

            @Override
            public void failed(Exception e) {
                dispatch(result, () -> handleFailure(e, requestId, startTime, result));
            }

            @Override
            public void cancelled() {
                result.cancel(false);
            }
        };

        Future<?> exchange;
        try {
            exchange = httpClient.execute(requestProducer, new BasicResponseConsumer<>(new BoundedBytesConsumer(maxBodySize)), context, callback);
        } catch (RuntimeException e) {
            // for instance when the client has been closed in the mean time
            release(body);
            result.completeExceptionally(e);
            return result;
        }

        // when the future is completed before the exchange is, the exchange is cancelled, and releases its connection. That is when the caller cancels the
        // future, but also when it completes it in another way, for instance with orTimeout. Cancelling an exchange that has ended does nothing.
        result.whenComplete((value, error) -> exchange.cancel(true));
        return result;
    }

    private static AsyncRequestProducer createRequestProducer(Method method, URI uri, List<RequestHeader> requestHeaders, RequestBody body) {
        if (body != null && body.producer != null) {
            // the files are sent while they are read
            BasicHttpRequest request = new BasicHttpRequest(method, uri);
            addHeaders(request, requestHeaders);
            return new BasicRequestProducer(request, body.producer);
        }

        SimpleHttpRequest request = SimpleHttpRequest.create(method, uri);
        addHeaders(request, requestHeaders);
        if (body != null) {
            request.setBody(body.content, body.contentType);
        }
        return SimpleRequestProducer.create(request);
    }

    private static void addHeaders(HttpMessage request, List<RequestHeader> requestHeaders) {
        if (requestHeaders != null) {
            for (RequestHeader requestHeader : requestHeaders) {
                request.addHeader(requestHeader.getName(), requestHeader.getValue());
            }
        }
    }

    /**
     * Releases the body of a request that was not given to the HTTP client, so the streams of the files that it would have sent are closed.
     */
    private static void release(RequestBody body) {
        if (body != null && body.producer != null) {
            body.producer.releaseResources();
        }
    }

    private static <R> CompletableFuture<R> failed(Throwable error) {
        CompletableFuture<R> result = new CompletableFuture<>();
        result.completeExceptionally(error);
        return result;
    }

    /**
     * Runs the task on the completion executor. If that is not possible, because the executor was stopped, the future fails.
     */
    private void dispatch(CompletableFuture<?> result, Runnable task) {
        try {
            completionExecutor.execute(task);
        } catch (RejectedExecutionException e) {
            result.completeExceptionally(new CommunicationException(e));
        }
    }

    private <R> void handleResponse(Message<HttpResponse, byte[]> message, String requestId, long startTime, ResponseHandler<R> responseHandler,
            CompletableFuture<R> result) {

        if (result.isDone()) {
            // cancelled or closed while the response waited for a completion thread: the handler and the logger are not needed any more
            return;
        }

        try {
            HttpResponse response = message.getHead();
            byte[] content = message.getBody();

            int statusCode = response.getCode();
            List<ResponseHeader> headers = new ArrayList<>();
            for (Header header : response.getHeaders()) {
                headers.add(new ResponseHeader(header.getName(), header.getValue()));
            }
            InputStream bodyStream = new ByteArrayInputStream(content != null ? content : new byte[0]);

            CommunicatorLogger logger = logging.getLogger();
            if (logger != null) {
                logResponse(logger, requestId, startTime, response, statusCode, headers, content);
            }

            result.complete(responseHandler.handleResponse(statusCode, bodyStream, headers));
        } catch (RuntimeException | Error e) {
            // exceptions of the response handler are not communication errors, so they are not logged. An exception of the logger fails the future too:
            // the future must always be completed, or the caller waits for ever
            result.completeExceptionally(e);
        }
    }

    private void handleFailure(Exception error, String requestId, long startTime, CompletableFuture<?> result) {
        if (result.isDone()) {
            return;
        }
        // a logger that fails does not matter here: the error of the call is the one that is reported, and the future is always completed
        ConnectionLogging.logError(logging.getLogger(), requestId, error, startTime);
        if (error instanceof RuntimeException) {
            result.completeExceptionally(error);
        } else {
            result.completeExceptionally(new CommunicationException(error));
        }
    }

    @Override
    public Executor getCompletionExecutor() {
        return completionExecutor;
    }

    @Override
    public void closeIdleConnections(long idleTime, TimeUnit timeUnit) {
        connectionManager.closeIdle(TimeValue.of(idleTime, timeUnit));
    }

    @Override
    public void closeExpiredConnections() {
        connectionManager.closeExpired();
    }

    @Override
    public void setBodyObfuscator(BodyObfuscator bodyObfuscator) {
        logging.setBodyObfuscator(bodyObfuscator);
    }

    @Override
    public void setHeaderObfuscator(HeaderObfuscator headerObfuscator) {
        logging.setHeaderObfuscator(headerObfuscator);
    }

    @Override
    public void enableLogging(CommunicatorLogger communicatorLogger) {
        logging.enableLogging(communicatorLogger);
    }

    @Override
    public void disableLogging() {
        logging.disableLogging();
    }

    // logging code: the messages are written by ConnectionLogging. The request is logged when it is sent, on the thread of the caller, with the
    // headers that the caller gave plus the headers that describe the body. The HTTP client adds a few of its own, which are not shown.

    private void logRequest(Method method, URI uri, List<RequestHeader> requestHeaders, RequestBody body, String requestId) {
        CommunicatorLogger logger = logging.getLogger();
        if (logger == null) {
            return;
        }
        try {
            List<RequestHeader> headers = new ArrayList<>();
            boolean hasContentType = false;
            if (requestHeaders != null) {
                for (RequestHeader header : requestHeaders) {
                    headers.add(header);
                    hasContentType |= "Content-Type".equalsIgnoreCase(header.getName());
                }
            }
            String contentType = null;
            ConnectionLogging.LogBody logBody = ConnectionLogging.LogBody.none();
            if (body != null) {
                contentType = body.contentType.toString();
                if (!hasContentType) {
                    headers.add(new RequestHeader("Content-Type", contentType));
                }
                if (body.contentLength >= 0) {
                    headers.add(new RequestHeader("Content-Length", Long.toString(body.contentLength)));
                } else {
                    headers.add(new RequestHeader("Transfer-Encoding", "chunked"));
                }
                logBody = body.logBody;
            } else if (method == Method.POST || method == Method.PUT) {
                logBody = ConnectionLogging.LogBody.empty();
            }

            String rawPath = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
            String requestUri = uri.getRawQuery() != null ? rawPath + "?" + uri.getRawQuery() : rawPath;

            logging.logRequest(logger, requestId, method.name(), requestUri, headers, contentType, logBody);

        } catch (Exception e) {
            ConnectionLogging.logRequestFailure(logger, requestId, e);
        }
    }

    private void logResponse(CommunicatorLogger logger, String requestId, long startTime, HttpResponse response, int statusCode,
            List<ResponseHeader> headers, byte[] content) {
        try {
            Header contentTypeHeader = response.getFirstHeader("Content-Type");
            String contentType = contentTypeHeader != null ? contentTypeHeader.getValue() : null;

            ConnectionLogging.LogBody logBody;
            if (content == null) {
                logBody = ConnectionLogging.LogBody.empty();
            } else if (ConnectionLogging.isBinaryContent(contentType)) {
                logBody = ConnectionLogging.LogBody.binary();
            } else {
                logBody = ConnectionLogging.LogBody.stream(new ByteArrayInputStream(content));
            }

            logging.logResponse(logger, requestId, startTime, statusCode, headers, contentType, logBody);

        } catch (Exception e) {
            ConnectionLogging.logResponseFailure(logger, requestId, e);
        }
    }

    /**
     * The body of a request: in memory, or the files of a multipart request, which are sent while they are read.
     */
    private static final class RequestBody {

        private final byte[] content;
        private final MultipartEntityProducer producer;

        private final ContentType contentType;
        private final long contentLength;
        private final ConnectionLogging.LogBody logBody;

        private RequestBody(byte[] content, ContentType contentType, ConnectionLogging.LogBody logBody) {
            this.content = content;
            this.producer = null;
            this.contentType = contentType;
            this.contentLength = content.length;
            this.logBody = logBody;
        }

        private RequestBody(MultipartEntityProducer producer, ContentType contentType, long contentLength, ConnectionLogging.LogBody logBody) {
            this.content = null;
            this.producer = producer;
            this.contentType = contentType;
            this.contentLength = contentLength;
            this.logBody = logBody;
        }
    }

    /**
     * Collects the body of a response in memory, and fails when it is larger than the maximum body size.
     */
    private static final class BoundedBytesConsumer extends AbstractBinAsyncEntityConsumer<byte[]> {

        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private final int maxBodySize;

        private BoundedBytesConsumer(int maxBodySize) {
            this.maxBodySize = maxBodySize;
        }

        @Override
        protected void streamStart(ContentType contentType) {
            // nothing to prepare
        }

        @Override
        protected int capacityIncrement() {
            return Integer.MAX_VALUE;
        }

        @Override
        protected void data(ByteBuffer src, boolean endOfStream) throws IOException {
            int length = src.remaining();
            if (buffer.size() + (long) length > maxBodySize) {
                throw new IOException("The response body is larger than " + maxBodySize + " bytes");
            }
            byte[] bytes = new byte[length];
            src.get(bytes);
            buffer.write(bytes, 0, length);
        }

        @Override
        protected byte[] generateContent() {
            return buffer.toByteArray();
        }

        @Override
        public void releaseResources() {
            buffer.reset();
        }
    }
}
