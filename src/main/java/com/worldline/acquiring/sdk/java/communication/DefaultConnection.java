package com.worldline.acquiring.sdk.java.communication;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;

import org.apache.hc.client5.http.auth.AuthCache;
import org.apache.hc.client5.http.classic.methods.HttpDelete;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.classic.methods.HttpPut;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.protocol.HttpClientContext;
import org.apache.hc.core5.http.ClassicHttpRequest;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.ConnectionReuseStrategy;
import org.apache.hc.core5.http.EntityDetails;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpException;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.HttpRequest;
import org.apache.hc.core5.http.HttpRequestInterceptor;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.HttpResponseInterceptor;
import org.apache.hc.core5.http.io.entity.BufferedHttpEntity;
import org.apache.hc.core5.http.message.BasicHeader;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.util.TimeValue;

import com.worldline.acquiring.sdk.java.CommunicatorConfiguration;
import com.worldline.acquiring.sdk.java.ProxyConfiguration;
import com.worldline.acquiring.sdk.java.logging.BodyObfuscator;
import com.worldline.acquiring.sdk.java.logging.CommunicatorLogger;
import com.worldline.acquiring.sdk.java.logging.HeaderObfuscator;

/**
 * Default implementation of the {@link Connection} interface.
 * <p>
 * Instances of this class are thread safe, and can be used to send requests from multiple threads at the same time.
 * Instances should be closed when they are no longer needed. Connections are pooled and, unless connection reuse is turned off, reused.
 * <p>
 * Use {@link DefaultConnectionBuilder} to create instances with other settings than the defaults.
 */
public final class DefaultConnection implements PooledConnection {

    private static final Charset CHARSET = StandardCharsets.UTF_8;

    private static final String REQUEST_ID_ATTRIBUTE = DefaultConnection.class.getName() + ".requestId";
    private static final String START_TIME_ATTRIBUTE = DefaultConnection.class.getName() + ".startTime";

    // CloseableHttpClient is marked to be thread safe
    private final CloseableHttpClient httpClient;

    // PoolingHttpClientConnectionManager, the implementation used, is marked to be thread safe
    private final PoolingHttpClientConnectionManager connectionManager;

    // BasicAuthCache is thread safe; it is null if there is no proxy with credentials
    private final AuthCache proxyAuthCache;

    private final ConnectionLogging logging = new ConnectionLogging();

    /**
     * Creates a new connection with the given timeouts, the default number of maximum connections, no proxy and the default HTTPS protocols.
     *
     * @see CommunicatorConfiguration#DEFAULT_MAX_CONNECTIONS
     * @see CommunicatorConfiguration#DEFAULT_HTTPS_PROTOCOLS
     */
    public DefaultConnection(int connectTimeout, int socketTimeout) {
        this(
                connectTimeout,
                socketTimeout,
                CommunicatorConfiguration.DEFAULT_MAX_CONNECTIONS,
                true,
                null,
                null,
                CommunicatorConfiguration.DEFAULT_HTTPS_PROTOCOLS,
                null
        );
    }

    DefaultConnection(DefaultConnectionBuilder builder) {
        this(
                builder.connectTimeout,
                builder.socketTimeout,
                builder.maxConnections,
                builder.connectionReuse,
                builder.proxyConfiguration,
                builder.sslContext,
                builder.httpsProtocols,
                builder.hostnameVerifier
        );
    }

    private DefaultConnection(int connectTimeout, int socketTimeout, int maxConnections, boolean connectionReuse,
            ProxyConfiguration proxyConfiguration, SSLContext sslContext, Set<String> httpsProtocols, HostnameVerifier hostnameVerifier) {

        connectionManager = createConnectionManager(connectTimeout, socketTimeout, maxConnections, sslContext, httpsProtocols, hostnameVerifier);
        proxyAuthCache = ClientSettings.createProxyAuthCache(proxyConfiguration);
        httpClient = createHttpClient(proxyConfiguration, connectionReuse);
    }

    private static PoolingHttpClientConnectionManager createConnectionManager(int connectTimeout, int socketTimeout, int maxConnections,
            SSLContext sslContext, Set<String> httpsProtocols, HostnameVerifier hostnameVerifier) {

        return PoolingHttpClientConnectionManagerBuilder.create()
                .setTlsSocketStrategy(ClientSettings.createTlsStrategyBuilder(sslContext, httpsProtocols, hostnameVerifier).buildClassic())
                .setMaxConnPerRoute(maxConnections)
                .setMaxConnTotal(maxConnections + 20)
                .setDefaultConnectionConfig(ClientSettings.createConnectionConfig(connectTimeout, socketTimeout))
                .build();
    }

    private CloseableHttpClient createHttpClient(ProxyConfiguration proxyConfiguration, boolean connectionReuse) {

        // automatic retries are turned off, so a request is never repeated without the caller knowing
        HttpClientBuilder builder = HttpClients.custom()
                .setConnectionManager(connectionManager)
                .setDefaultRequestConfig(ClientSettings.createRequestConfig())
                .setRedirectStrategy(new ClientSettings.SafeMethodsRedirectStrategy())
                .disableAutomaticRetries();

        // add logging - last for requests, first for responses
        LoggingInterceptor loggingInterceptor = new LoggingInterceptor();
        builder = builder.addRequestInterceptorLast(loggingInterceptor);
        builder = builder.addResponseInterceptorFirst(loggingInterceptor);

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
        httpClient.close();
    }

    @Override
    public <R> R get(URI uri, List<RequestHeader> requestHeaders, ResponseHandler<R> responseHandler) {
        HttpGet httpGet = new HttpGet(uri);
        addHeaders(httpGet, requestHeaders);
        return executeRequest(httpGet, responseHandler);
    }

    @Override
    public <R> R delete(URI uri, List<RequestHeader> requestHeaders, ResponseHandler<R> responseHandler) {
        HttpDelete httpDelete = new HttpDelete(uri);
        addHeaders(httpDelete, requestHeaders);
        return executeRequest(httpDelete, responseHandler);
    }

    @Override
    public <R> R post(URI uri, List<RequestHeader> requestHeaders, String body, ResponseHandler<R> responseHandler) {
        HttpEntity requestEntity = createRequestEntity(body);
        return post(uri, requestHeaders, requestEntity, responseHandler);
    }

    @Override
    public <R> R post(URI uri, List<RequestHeader> requestHeaders, MultipartFormDataObject multipart, ResponseHandler<R> responseHandler) {
        HttpEntity requestEntity = createRequestEntity(multipart);
        return post(uri, requestHeaders, requestEntity, responseHandler);
    }

    private <R> R post(URI uri, List<RequestHeader> requestHeaders, HttpEntity requestEntity, ResponseHandler<R> responseHandler) {
        HttpPost httpPost = new HttpPost(uri);
        addHeaders(httpPost, requestHeaders);
        if (requestEntity != null) {
            httpPost.setEntity(requestEntity);
        }
        return executeRequest(httpPost, responseHandler);
    }

    @Override
    public <R> R put(URI uri, List<RequestHeader> requestHeaders, String body, ResponseHandler<R> responseHandler) {
        HttpEntity requestEntity = createRequestEntity(body);
        return put(uri, requestHeaders, requestEntity, responseHandler);
    }

    @Override
    public <R> R put(URI uri, List<RequestHeader> requestHeaders, MultipartFormDataObject multipart, ResponseHandler<R> responseHandler) {
        HttpEntity requestEntity = createRequestEntity(multipart);
        return put(uri, requestHeaders, requestEntity, responseHandler);
    }

    private <R> R put(URI uri, List<RequestHeader> requestHeaders, HttpEntity requestEntity, ResponseHandler<R> responseHandler) {
        HttpPut httpPut = new HttpPut(uri);
        addHeaders(httpPut, requestHeaders);
        if (requestEntity != null) {
            httpPut.setEntity(requestEntity);
        }
        return executeRequest(httpPut, responseHandler);
    }

    private static HttpEntity createRequestEntity(String body) {
        return body != null ? new JsonEntity(body, CHARSET) : null;
    }

    private static HttpEntity createRequestEntity(MultipartFormDataObject multipart) {
        return new MultipartFormDataEntity(multipart);
    }

    @SuppressWarnings("resource")
    private <R> R executeRequest(ClassicHttpRequest request, ResponseHandler<R> responseHandler) {
        String requestId = UUID.randomUUID().toString();
        long startTime = System.currentTimeMillis();

        HttpClientContext context = HttpClientContext.create();
        context.setAttribute(REQUEST_ID_ATTRIBUTE, requestId);
        context.setAttribute(START_TIME_ATTRIBUTE, startTime);
        if (proxyAuthCache != null) {
            context.setAuthCache(proxyAuthCache);
        }

        boolean logRuntimeExceptions = true;

        try {
            ClassicHttpResponse httpResponse = httpClient.executeOpen(null, request, context);
            InputStream bodyStream = EmptyInputStream.INSTANCE;
            try {
                HttpEntity entity = httpResponse.getEntity();

                int statusCode = httpResponse.getCode();
                List<ResponseHeader> headers = getHeaders(httpResponse);

                bodyStream = entity == null ? null : entity.getContent();
                if (bodyStream == null) {
                    bodyStream = EmptyInputStream.INSTANCE;
                }

                // do not log runtime exceptions that originate from the response handler, as those are not communication errors
                logRuntimeExceptions = false;

                return responseHandler.handleResponse(statusCode, bodyStream, headers);

            } finally {
                /*
                 * Ensure that the content stream is closed so the connection can be reused.
                 * Closing the stream releases the connection back to the pool, after the rest of the body has been read.
                 * Closing the response afterwards does nothing if that happened, and closes the connection if it did not.
                 * Note that the body stream will always be set; closing the EmptyInputStream instance will do nothing.
                 */
                try {
                    if (bodyStream != null) {
                        bodyStream.close();
                    }
                } finally {
                    httpResponse.close();
                }
            }
        } catch (IOException e) {
            ConnectionLogging.logError(logging.getLogger(), requestId, e, startTime);
            throw new CommunicationException(e);
        } catch (CommunicationException e) {
            ConnectionLogging.logError(logging.getLogger(), requestId, e, startTime);
            throw e;
        } catch (RuntimeException e) {
            if (logRuntimeExceptions) {
                ConnectionLogging.logError(logging.getLogger(), requestId, e, startTime);
            }
            throw e;
        }
    }

    private static void addHeaders(HttpUriRequestBase httpRequestBase, List<RequestHeader> requestHeaders) {
        if (requestHeaders != null) {
            for (RequestHeader requestHeader : requestHeaders) {
                httpRequestBase.addHeader(new BasicHeader(requestHeader.getName(), requestHeader.getValue()));
            }
        }
    }

    private static List<ResponseHeader> getHeaders(HttpResponse httpResponse) {
        Header[] headers = httpResponse.getHeaders();
        List<ResponseHeader> result = new ArrayList<>(headers.length);
        for (Header header : headers) {
            result.add(new ResponseHeader(header.getName(), header.getValue()));
        }
        return result;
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

    // logging code: the messages are written by ConnectionLogging, this only reads the request and the response of the HTTP client

    private void logRequest(HttpRequest request, String requestId, CommunicatorLogger logger) {
        try {
            String method = request.getMethod();
            String uri = request.getRequestUri();
            List<RequestHeader> headers = new ArrayList<>();
            for (Header header : request.getHeaders()) {
                headers.add(new RequestHeader(header.getName(), header.getValue()));
            }

            String contentType = null;
            ConnectionLogging.LogBody body = ConnectionLogging.LogBody.none();

            if (request instanceof ClassicHttpRequest && canHaveBody((ClassicHttpRequest) request)) {
                ClassicHttpRequest classicRequest = (ClassicHttpRequest) request;

                HttpEntity entity = classicRequest.getEntity();

                contentType = getContentType(entity, () -> request.getFirstHeader(HttpHeaders.CONTENT_TYPE));
                boolean isBinaryContent = ConnectionLogging.isBinaryContent(contentType);

                if (entity != null && !entity.isRepeatable() && !isBinaryContent) {
                    entity = new BufferedHttpEntity(entity);
                    classicRequest.setEntity(entity);
                }

                body = toLogBody(entity, isBinaryContent);
            }

            logging.logRequest(logger, requestId, method, uri, headers, contentType, body);

        } catch (Exception e) {
            ConnectionLogging.logRequestFailure(logger, requestId, e);
        }
    }

    private void logResponse(HttpResponse response, String requestId, long startTime, CommunicatorLogger logger) {
        try {
            int statusCode = response.getCode();
            List<ResponseHeader> headers = getHeaders(response);

            HttpEntity entity = response instanceof ClassicHttpResponse ? ((ClassicHttpResponse) response).getEntity() : null;

            String contentType = getContentType(entity, () -> response.getFirstHeader(HttpHeaders.CONTENT_TYPE));
            boolean isBinaryContent = ConnectionLogging.isBinaryContent(contentType);

            if (entity != null && !entity.isRepeatable() && !isBinaryContent) {
                entity = new BufferedHttpEntity(entity);
                ((ClassicHttpResponse) response).setEntity(entity);
            }

            logging.logResponse(logger, requestId, startTime, statusCode, headers, contentType, toLogBody(entity, isBinaryContent));

        } catch (Exception e) {
            ConnectionLogging.logResponseFailure(logger, requestId, e);
        }
    }

    private static boolean canHaveBody(ClassicHttpRequest request) {
        // requests that have an entity, and the methods that are meant to have one even if it is empty
        String method = request.getMethod();
        return request.getEntity() != null || "POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method);
    }

    private static String getContentType(HttpEntity entity, Supplier<Header> defaultHeaderSupplier) {
        String contentType = entity != null ? entity.getContentType() : null;
        if (contentType == null) {
            Header contentTypeHeader = defaultHeaderSupplier.get();
            contentType = contentTypeHeader != null ? contentTypeHeader.getValue() : null;
        }

        return contentType;
    }

    private static ConnectionLogging.LogBody toLogBody(HttpEntity entity, boolean isBinaryContent) throws IOException {
        if (entity == null) {
            return ConnectionLogging.LogBody.empty();

        } else if (entity instanceof JsonEntity) {
            return ConnectionLogging.LogBody.text(((JsonEntity) entity).getString());

        } else if (isBinaryContent) {
            return ConnectionLogging.LogBody.binary();

        } else {
            @SuppressWarnings("resource")
            InputStream body = entity.getContent();
            return ConnectionLogging.LogBody.stream(body);
        }
    }

    private final class LoggingInterceptor implements HttpRequestInterceptor, HttpResponseInterceptor {

        @Override
        public void process(HttpRequest request, EntityDetails entity, HttpContext context) throws HttpException, IOException {
            CommunicatorLogger logger = logging.getLogger();
            if (logger != null) {
                String requestId = (String) context.getAttribute(REQUEST_ID_ATTRIBUTE);
                if (requestId != null) {
                    logRequest(request, requestId, logger);
                }
                // else the context was not sent through executeRequest
            }
        }

        @Override
        public void process(HttpResponse response, EntityDetails entity, HttpContext context) throws HttpException, IOException {
            CommunicatorLogger logger = logging.getLogger();
            if (logger != null) {
                String requestId = (String) context.getAttribute(REQUEST_ID_ATTRIBUTE);
                Long startTime = (Long) context.getAttribute(START_TIME_ATTRIBUTE);
                if (requestId != null && startTime != null) {
                    logResponse(response, requestId, startTime, logger);
                }
                // else the context was not sent through executeRequest
            }
        }
    }

    private static final class EmptyInputStream extends ByteArrayInputStream {

        private static final EmptyInputStream INSTANCE = new EmptyInputStream();

        private EmptyInputStream() {
            super(new byte[0]);
        }

        @Override
        public void close() {
            // nothing to close
        }
    }
}
