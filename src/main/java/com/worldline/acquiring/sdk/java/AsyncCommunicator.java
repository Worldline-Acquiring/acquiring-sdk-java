package com.worldline.acquiring.sdk.java;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.net.URIBuilder;

import com.worldline.acquiring.sdk.java.authentication.AsyncAuthenticator;
import com.worldline.acquiring.sdk.java.communication.AsyncConnection;
import com.worldline.acquiring.sdk.java.communication.AsyncPooledConnection;
import com.worldline.acquiring.sdk.java.communication.CancellableFutures;
import com.worldline.acquiring.sdk.java.communication.CommunicationException;
import com.worldline.acquiring.sdk.java.communication.MetadataProvider;
import com.worldline.acquiring.sdk.java.communication.MultipartFormDataObject;
import com.worldline.acquiring.sdk.java.communication.MultipartFormDataRequest;
import com.worldline.acquiring.sdk.java.communication.NotFoundException;
import com.worldline.acquiring.sdk.java.communication.ParamRequest;
import com.worldline.acquiring.sdk.java.communication.RequestHeader;
import com.worldline.acquiring.sdk.java.communication.RequestParam;
import com.worldline.acquiring.sdk.java.communication.ResponseException;
import com.worldline.acquiring.sdk.java.communication.ResponseHandler;
import com.worldline.acquiring.sdk.java.communication.ResponseHeader;
import com.worldline.acquiring.sdk.java.json.Marshaller;
import com.worldline.acquiring.sdk.java.logging.BodyObfuscator;
import com.worldline.acquiring.sdk.java.logging.CommunicatorLogger;
import com.worldline.acquiring.sdk.java.logging.HeaderObfuscator;
import com.worldline.acquiring.sdk.java.logging.LoggingCapable;
import com.worldline.acquiring.sdk.java.logging.ObfuscationCapable;

/**
 * Used to communicate with the Worldline Acquiring platform web services without blocking a thread.
 * <p>
 * It contains all the logic to transform a request object to a HTTP request and
 * a HTTP response to a response object. It is the asynchronous twin of {@link Communicator}.
 * <p>
 * Every method returns a {@link CompletableFuture} at once. Whatever goes wrong in this class, also a request that cannot be built, is reported by the
 * future and never by an exception from the method:
 * <ul>
 * <li>{@link CommunicationException} when an exception occurred communicating with the Worldline Acquiring platform</li>
 * <li>{@link ResponseException} when an error response was received from the Worldline Acquiring platform</li>
 * <li>{@link IllegalArgumentException} when the arguments cannot be turned into a request</li>
 * </ul>
 * Calling {@link CompletableFuture#join()} wraps these in a {@link java.util.concurrent.CompletionException}.
 * Cancelling a returned future cancels the request.
 * <p>
 * Thread-safe.
 */
public final class AsyncCommunicator implements Closeable, LoggingCapable, ObfuscationCapable {

    private static final String CONTENT_TYPE_HEADER = "Content-Type";
    private static final String CONTENT_TYPE_JSON = "application/json";
    private static final String CONTENT_TYPE_PROBLEM_JSON = "application/problem+json";

    private static final Charset CHARSET = StandardCharsets.UTF_8;

    private final URI apiEndpoint;

    private final AsyncConnection connection;

    private final AsyncAuthenticator authenticator;

    private final MetadataProvider metadataProvider;

    private final Marshaller marshaller;

    private final AtomicBoolean closed = new AtomicBoolean();

    // the futures of the calls that wait for their authorization: when this object is closed, they must fail, and not wait for ever
    private final Set<CompletableFuture<?>> awaitingAuthorization = ConcurrentHashMap.newKeySet();

    public AsyncCommunicator(URI apiEndpoint,
            AsyncConnection connection,
            AsyncAuthenticator authenticator,
            MetadataProvider metadataProvider,
            Marshaller marshaller) {

        if (apiEndpoint == null) {
            throw new IllegalArgumentException("apiEndpoint is required");
        }
        if (apiEndpoint.getPath() != null && !apiEndpoint.getPath().isEmpty()) {
            throw new IllegalArgumentException("apiEndpoint should not contain a path");
        }
        if (apiEndpoint.getUserInfo() != null
                || apiEndpoint.getQuery() != null
                || apiEndpoint.getFragment() != null) {

            throw new IllegalArgumentException("apiEndpoint should not contain user info, query or fragment");
        }

        if (connection == null) {
            throw new IllegalArgumentException("connection is required");
        }
        if (authenticator == null) {
            throw new IllegalArgumentException("authenticator is required");
        }
        if (metadataProvider == null) {
            throw new IllegalArgumentException("metadataProvider is required");
        }
        if (marshaller == null) {
            throw new IllegalArgumentException("marshaller is required");
        }

        this.apiEndpoint = apiEndpoint;
        this.connection = connection;
        this.authenticator = authenticator;
        this.metadataProvider = metadataProvider;
        this.marshaller = marshaller;
    }

    /**
     * Releases any system resources associated with this object: the authenticator, if it needs it, and the connection.
     * The authenticator is first: the calls that wait for it then fail or go on to a connection that is still open, so that the calls that are running
     * all fail the same way when the connection is closed, with a {@link CommunicationException}.
     */
    @Override
    public void close() throws IOException {
        closed.set(true);
        for (CompletableFuture<?> waiting : awaitingAuthorization) {
            waiting.completeExceptionally(closedWhileRunning());
        }
        try {
            if (authenticator instanceof Closeable) {
                ((Closeable) authenticator).close();
            }
        } finally {
            connection.close();
        }
    }

    private static CommunicationException closedWhileRunning() {
        return new CommunicationException(new IllegalStateException("The communicator was closed while the call was running"));
    }

    /**
     * Corresponds to the HTTP GET method.
     *
     * @param relativePath The path to call, relative to the base URI.
     * @param requestHeaders An optional list of request headers.
     * @param requestParameters An optional set of request parameters.
     * @param responseType The type of response to return.
     * @param context The optional call context to use.
     * @return A future for the response object.
     */
    public <O> CompletableFuture<O> get(String relativePath, List<RequestHeader> requestHeaders, ParamRequest requestParameters,
            Class<O> responseType, CallContext context) {

        return execute("GET", relativePath, requestHeaders, requestParameters, null, null, context, connection::get,
                (statusCode, bodyStream, headers) -> processResponse(statusCode, bodyStream, headers, responseType, relativePath, context));
    }

    /**
     * Corresponds to the HTTP GET method.
     *
     * @param relativePath The path to call, relative to the base URI.
     * @param requestHeaders An optional list of request headers.
     * @param requestParameters An optional set of request parameters.
     * @param bodyHandler The handler for the response body.
     * @param context The optional call context to use.
     * @return A future that completes when the body handler is done. If the body handler throws an {@link IOException},
     *         the future fails with a {@link BodyHandlerException}.
     */
    public CompletableFuture<Void> get(String relativePath, List<RequestHeader> requestHeaders, ParamRequest requestParameters,
            BodyHandler bodyHandler, CallContext context) {

        return execute("GET", relativePath, requestHeaders, requestParameters, null, null, context, connection::get,
                (statusCode, bodyStream, headers) -> {
                    processResponse(statusCode, bodyStream, headers, bodyHandler, relativePath, context);
                    return null;
                });
    }

    /**
     * Corresponds to the HTTP DELETE method.
     *
     * @param relativePath The path to call, relative to the base URI.
     * @param requestHeaders An optional list of request headers.
     * @param requestParameters An optional set of request parameters.
     * @param responseType The type of response to return.
     * @param context The optional call context to use.
     * @return A future for the response object.
     */
    public <O> CompletableFuture<O> delete(String relativePath, List<RequestHeader> requestHeaders, ParamRequest requestParameters,
            Class<O> responseType, CallContext context) {

        return execute("DELETE", relativePath, requestHeaders, requestParameters, null, null, context, connection::delete,
                (statusCode, bodyStream, headers) -> processResponse(statusCode, bodyStream, headers, responseType, relativePath, context));
    }

    /**
     * Corresponds to the HTTP DELETE method.
     *
     * @param relativePath The path to call, relative to the base URI.
     * @param requestHeaders An optional list of request headers.
     * @param requestParameters An optional set of request parameters.
     * @param bodyHandler The handler for the response body.
     * @param context The optional call context to use.
     * @return A future that completes when the body handler is done.
     */
    public CompletableFuture<Void> delete(String relativePath, List<RequestHeader> requestHeaders, ParamRequest requestParameters,
            BodyHandler bodyHandler, CallContext context) {

        return execute("DELETE", relativePath, requestHeaders, requestParameters, null, null, context, connection::delete,
                (statusCode, bodyStream, headers) -> {
                    processResponse(statusCode, bodyStream, headers, bodyHandler, relativePath, context);
                    return null;
                });
    }

    /**
     * Corresponds to the HTTP POST method.
     *
     * @param relativePath The path to call, relative to the base URI.
     * @param requestHeaders An optional list of request headers.
     * @param requestParameters An optional set of request parameters.
     * @param requestBody The optional request body to send.
     * @param responseType The type of response to return.
     * @param context The optional call context to use.
     * @return A future for the response object.
     */
    public <O> CompletableFuture<O> post(String relativePath, List<RequestHeader> requestHeaders, ParamRequest requestParameters, Object requestBody,
            Class<O> responseType, CallContext context) {

        return executeWithBody("POST", relativePath, requestHeaders, requestParameters, requestBody, context,
                (statusCode, bodyStream, headers) -> processResponse(statusCode, bodyStream, headers, responseType, relativePath, context));
    }

    /**
     * Corresponds to the HTTP POST method.
     *
     * @param relativePath The path to call, relative to the base URI.
     * @param requestHeaders An optional list of request headers.
     * @param requestParameters An optional set of request parameters.
     * @param requestBody The optional request body to send.
     * @param bodyHandler The handler for the response body.
     * @param context The optional call context to use.
     * @return A future that completes when the body handler is done.
     */
    public CompletableFuture<Void> post(String relativePath, List<RequestHeader> requestHeaders, ParamRequest requestParameters, Object requestBody,
            BodyHandler bodyHandler, CallContext context) {

        return executeWithBody("POST", relativePath, requestHeaders, requestParameters, requestBody, context,
                (statusCode, bodyStream, headers) -> {
                    processResponse(statusCode, bodyStream, headers, bodyHandler, relativePath, context);
                    return null;
                });
    }

    /**
     * Corresponds to the HTTP PUT method.
     *
     * @param relativePath The path to call, relative to the base URI.
     * @param requestHeaders An optional list of request headers.
     * @param requestParameters An optional set of request parameters.
     * @param requestBody The optional request body to send.
     * @param responseType The type of response to return.
     * @param context The optional call context to use.
     * @return A future for the response object.
     */
    public <O> CompletableFuture<O> put(String relativePath, List<RequestHeader> requestHeaders, ParamRequest requestParameters, Object requestBody,
            Class<O> responseType, CallContext context) {

        return executeWithBody("PUT", relativePath, requestHeaders, requestParameters, requestBody, context,
                (statusCode, bodyStream, headers) -> processResponse(statusCode, bodyStream, headers, responseType, relativePath, context));
    }

    /**
     * Corresponds to the HTTP PUT method.
     *
     * @param relativePath The path to call, relative to the base URI.
     * @param requestHeaders An optional list of request headers.
     * @param requestParameters An optional set of request parameters.
     * @param requestBody The optional request body to send.
     * @param bodyHandler The handler for the response body.
     * @param context The optional call context to use.
     * @return A future that completes when the body handler is done.
     */
    public CompletableFuture<Void> put(String relativePath, List<RequestHeader> requestHeaders, ParamRequest requestParameters, Object requestBody,
            BodyHandler bodyHandler, CallContext context) {

        return executeWithBody("PUT", relativePath, requestHeaders, requestParameters, requestBody, context,
                (statusCode, bodyStream, headers) -> {
                    processResponse(statusCode, bodyStream, headers, bodyHandler, relativePath, context);
                    return null;
                });
    }

    /**
     * @return The {@link Marshaller} object associated with this communicator. Never {@code null}.
     */
    public Marshaller getMarshaller() {
        return marshaller;
    }

    // sending

    /**
     * Sends a request with a JSON body or a multipart body, or without a body.
     */
    private <O> CompletableFuture<O> executeWithBody(String httpMethod, String relativePath, List<RequestHeader> requestHeaders,
            ParamRequest requestParameters, Object requestBody, CallContext context, ResponseHandler<O> responseHandler) {

        MultipartFormDataObject multipart = null;
        String multipartContentType = null;
        try {
            if (requestBody instanceof MultipartFormDataObject) {
                multipart = (MultipartFormDataObject) requestBody;
            } else if (requestBody instanceof MultipartFormDataRequest) {
                multipart = ((MultipartFormDataRequest) requestBody).toMultipartFormDataObject();
            }
            if (multipart != null) {
                multipartContentType = multipart.getContentType();
            }
        } catch (RuntimeException e) {
            // the request is created by the caller's code: when it fails, the future fails instead of the method throwing
            return failed(e);
        }

        if (multipart != null) {
            MultipartFormDataObject multipartObject = multipart;
            return execute(httpMethod, relativePath, requestHeaders, requestParameters, CONTENT_TYPE_HEADER, multipartContentType, context,
                    (uri, headers, handler) -> send(httpMethod, uri, headers, multipartObject, handler),
                    responseHandler);
        }

        String requestJson;
        String contentType = null;
        try {
            requestJson = requestBody != null ? marshaller.marshal(requestBody) : null;
        } catch (RuntimeException e) {
            return failed(e);
        }
        if (requestBody != null) {
            contentType = CONTENT_TYPE_JSON;
        }
        return execute(httpMethod, relativePath, requestHeaders, requestParameters, CONTENT_TYPE_HEADER, contentType, context,
                (uri, headers, handler) -> send(httpMethod, uri, headers, requestJson, handler),
                responseHandler);
    }

    private <O> CompletableFuture<O> send(String httpMethod, URI uri, List<RequestHeader> headers, String body, ResponseHandler<O> handler) {
        return "POST".equals(httpMethod) ? connection.post(uri, headers, body, handler) : connection.put(uri, headers, body, handler);
    }

    private <O> CompletableFuture<O> send(String httpMethod, URI uri, List<RequestHeader> headers, MultipartFormDataObject multipart,
            ResponseHandler<O> handler) {
        return "POST".equals(httpMethod) ? connection.post(uri, headers, multipart, handler) : connection.put(uri, headers, multipart, handler);
    }

    private <O> CompletableFuture<O> execute(String httpMethod, String relativePath, List<RequestHeader> requestHeaders, ParamRequest requestParameters,
            String contentTypeHeader, String contentType, CallContext context, RequestSender<O> sender, ResponseHandler<O> responseHandler) {

        if (closed.get()) {
            return failed(new IllegalStateException("The communicator is closed"));
        }

        URI uri;
        List<RequestHeader> headers;
        try {
            uri = toAbsoluteURI(relativePath, requestParameters);
            headers = requestHeaders == null ? new ArrayList<>() : new ArrayList<>(requestHeaders);
            if (contentType != null) {
                headers.add(new RequestHeader(contentTypeHeader, contentType));
            }
        } catch (RuntimeException e) {
            return failed(e);
        }

        URI requestUri = uri;
        return CancellableFutures.compose(addGenericHeaders(httpMethod, requestUri, headers, context),
                headersWithAuthorization -> closed.get() ? failed(closedWhileRunning()) : sender.send(requestUri, headersWithAuthorization, responseHandler));
    }

    private static <O> CompletableFuture<O> failed(Throwable error) {
        CompletableFuture<O> result = new CompletableFuture<>();
        result.completeExceptionally(error);
        return result;
    }

    /**
     * Sends a request with the given headers to the connection.
     */
    @FunctionalInterface
    private interface RequestSender<O> {

        CompletableFuture<O> send(URI uri, List<RequestHeader> headers, ResponseHandler<O> handler);
    }

    // helper methods

    private URI toAbsoluteURI(String relativePath, ParamRequest requestParameters) {
        List<RequestParam> requestParameterList = requestParameters == null ? null : requestParameters.toRequestParameters();
        return toAbsoluteURI(relativePath, requestParameterList);
    }

    private URI toAbsoluteURI(String relativePath, List<RequestParam> requestParameters) {
        String absolutePath;
        if (relativePath.startsWith("/")) {
            absolutePath = relativePath;
        } else {
            absolutePath = "/" + relativePath;
        }

        URIBuilder uriBuilder = new URIBuilder()
                .setScheme(apiEndpoint.getScheme())
                .setHost(apiEndpoint.getHost())
                .setPort(apiEndpoint.getPort())
                .setPath(absolutePath);

        if (requestParameters != null) {
            for (RequestParam nvp : requestParameters) {
                uriBuilder.addParameter(nvp.getName(), nvp.getValue());
            }
        }

        try {
            return uriBuilder.build();
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Unable to construct URI", e);
        }
    }

    /**
     * Adds the necessary headers to the given list of headers. This includes the authorization header, which uses
     * other headers, so it is added last, when the authenticator has produced its value.
     *
     * @return A future for the list of headers, including the authorization.
     */
    @SuppressWarnings("unused")
    private CompletableFuture<List<RequestHeader>> addGenericHeaders(String httpMethod, URI uri, List<RequestHeader> requestHeaders, CallContext context) {
        CompletableFuture<String> authorization;
        try {
            requestHeaders.addAll(metadataProvider.getServerMetadataHeaders());

            requestHeaders.add(new RequestHeader("Date", getHeaderDateString()));

            // no context specific headers at this time

            // the authenticator gets a copy, because the list is changed when the authorization arrives
            List<RequestHeader> headersToAuthenticate = Collections.unmodifiableList(new ArrayList<>(requestHeaders));
            // when the authorization arrives later, for instance on a thread of the authenticator, or fails there, the rest of the call, and so the
            // code of the caller, runs on the completion executor of the connection, like it does when the response arrives
            authorization = CancellableFutures.completeOn(authenticator.getAuthorization(httpMethod, uri, headersToAuthenticate),
                    connection.getCompletionExecutor());
        } catch (RuntimeException e) {
            return failed(e);
        }

        CompletableFuture<List<RequestHeader>> result = CancellableFutures.map(authorization, value -> {
            requestHeaders.add(new RequestHeader("Authorization", value));
            requestHeaders.add(new RequestHeader("Trace-Id", UUID.randomUUID().toString()));
            return requestHeaders;
        });
        // the future is the one of this call only, so it can be failed when this object is closed, also if the authenticator shares its futures
        awaitingAuthorization.add(result);
        result.whenComplete((value, error) -> awaitingAuthorization.remove(result));
        if (closed.get()) {
            result.completeExceptionally(closedWhileRunning());
        }
        return result;
    }

    /**
     * Returns the date in the preferred format for the HTTP date header (RFC1123).
     */
    private static String getHeaderDateString() {
        return ZonedDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.RFC_1123_DATE_TIME);
    }

    private <O> O processResponse(int statusCode, InputStream bodyStream, List<ResponseHeader> headers, Class<O> responseType,
            String requestPath, CallContext context) {

        if (context != null) {
            updateContext(headers, context);
        }
        throwExceptionIfNecessary(statusCode, bodyStream, headers, requestPath);

        return marshaller.unmarshal(bodyStream, responseType);
    }

    private void processResponse(int statusCode, InputStream bodyStream, List<ResponseHeader> headers, BodyHandler bodyHandler,
            String requestPath, CallContext context) {

        if (context != null) {
            updateContext(headers, context);
        }
        throwExceptionIfNecessary(statusCode, bodyStream, headers, requestPath);

        try {
            bodyHandler.handleBody(bodyStream, headers);
        } catch (IOException e) {
            throw new BodyHandlerException(e);
        }
    }

    /**
     * Updates the given call context based on the contents of the given response.
     */
    @SuppressWarnings("unused")
    private static void updateContext(List<ResponseHeader> headers, CallContext context) {
        // no context specific headers at this time
    }

    /**
     * Checks the status code and headers for errors and throws an exception if necessary.
     */
    private static void throwExceptionIfNecessary(int statusCode, InputStream bodyStream, List<ResponseHeader> headers, String requestPath) {
        // status codes in the 100 or 300 range are not expected
        if (statusCode < 200 || statusCode >= 300) {
            String body = toString(bodyStream);

            if (body != null && !body.isEmpty() && !isJson(headers)) {
                ResponseException cause = new ResponseException(statusCode, body, headers);
                if (statusCode == HttpStatus.SC_NOT_FOUND) {
                    throw new NotFoundException("The requested resource was not found; invalid path: " + requestPath, cause);
                }
                throw new CommunicationException(cause);
            }
            throw new ResponseException(statusCode, body, headers);
        }
    }

    private static String toString(InputStream bodyStream) {
        try (Reader reader = new InputStreamReader(bodyStream, CHARSET)) {
            StringBuilder body = new StringBuilder();
            char[] buffer = new char[4096];
            int len;
            while ((len = reader.read(buffer)) != -1) {
                body.append(buffer, 0, len);
            }
            return body.toString();
        } catch (IOException e) {
            throw new CommunicationException(e);
        }
    }

    private static boolean isJson(List<ResponseHeader> headers) {
        String contentType = ResponseHeader.getHeaderValue(headers, CONTENT_TYPE_HEADER);
        return contentType == null || isJson(contentType);
    }

    private static boolean isJson(String contentType) {
        if (CONTENT_TYPE_JSON.equalsIgnoreCase(contentType) || CONTENT_TYPE_PROBLEM_JSON.equalsIgnoreCase(contentType)) {
            return true;
        }
        String lowerCaseContentType = contentType.toLowerCase();
        return lowerCaseContentType.startsWith(CONTENT_TYPE_JSON) || lowerCaseContentType.startsWith(CONTENT_TYPE_PROBLEM_JSON);
    }

    /**
     * Utility method that delegates the call to this communicator's connection if that's an instance of
     * {@link AsyncPooledConnection}. If not this method does nothing.
     *
     * @see AsyncPooledConnection#closeIdleConnections(long, TimeUnit)
     */
    public void closeIdleConnections(long idleTime, TimeUnit timeUnit) {
        if (connection instanceof AsyncPooledConnection) {
            ((AsyncPooledConnection) connection).closeIdleConnections(idleTime, timeUnit);
        }
    }

    /**
     * Utility method that delegates the call to this communicator's connection if that's an instance of
     * {@link AsyncPooledConnection}. If not this method does nothing.
     *
     * @see AsyncPooledConnection#closeExpiredConnections()
     */
    public void closeExpiredConnections() {
        if (connection instanceof AsyncPooledConnection) {
            ((AsyncPooledConnection) connection).closeExpiredConnections();
        }
    }

    @Override
    public void setBodyObfuscator(BodyObfuscator bodyObfuscator) {
        connection.setBodyObfuscator(bodyObfuscator);
    }

    @Override
    public void setHeaderObfuscator(HeaderObfuscator headerObfuscator) {
        connection.setHeaderObfuscator(headerObfuscator);
    }

    @Override
    public void enableLogging(CommunicatorLogger communicatorLogger) {
        connection.enableLogging(communicatorLogger);
    }

    @Override
    public void disableLogging() {
        connection.disableLogging();
    }
}
