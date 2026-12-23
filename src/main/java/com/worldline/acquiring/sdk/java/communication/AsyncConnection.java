package com.worldline.acquiring.sdk.java.communication;

import java.io.Closeable;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import com.worldline.acquiring.sdk.java.logging.LoggingCapable;
import com.worldline.acquiring.sdk.java.logging.ObfuscationCapable;

/**
 * Represents an asynchronous connection to the Worldline Acquiring platform server. Thread-safe.
 */
public interface AsyncConnection extends Closeable, LoggingCapable, ObfuscationCapable {

    /**
     * Releases any system resources associated with this object, including its threads.
     * Should be called when this object is about to go out of scope. Calling it more than once does nothing.
     * Requests that are still running are cancelled.
     */
    @Override
    void close() throws IOException;

    /**
     * @return The executor on which the code that depends on a future of this connection runs, or {@code null} if that is not known (the default).
     *         {@link com.worldline.acquiring.sdk.java.AsyncCommunicator} uses it to complete the future of a call on this executor also when the call fails before
     *         it reaches this connection, for instance because the authentication fails.
     */
    default Executor getCompletionExecutor() {
        return null;
    }

    /**
     * Send a GET request to the Worldline Acquiring platform.
     *
     * @param uri The URI to call, including any necessary query parameters.
     * @param requestHeaders An optional list of request headers.
     * @param responseHandler A handler for the response.
     * @return A future for the result of the response handler.
     */
    <R> CompletableFuture<R> get(URI uri, List<RequestHeader> requestHeaders, ResponseHandler<R> responseHandler);

    /**
     * Send a DELETE request to the Worldline Acquiring platform.
     *
     * @param uri The URI to call, including any necessary query parameters.
     * @param requestHeaders An optional list of request headers.
     * @param responseHandler A handler for the response.
     * @return A future for the result of the response handler.
     */
    <R> CompletableFuture<R> delete(URI uri, List<RequestHeader> requestHeaders, ResponseHandler<R> responseHandler);

    /**
     * Send a POST request to the Worldline Acquiring platform.
     *
     * @param uri The URI to call, including any necessary query parameters.
     * @param requestHeaders An optional list of request headers.
     * @param body The optional body to send.
     * @param responseHandler A handler for the response.
     * @return A future for the result of the response handler.
     */
    <R> CompletableFuture<R> post(URI uri, List<RequestHeader> requestHeaders, String body, ResponseHandler<R> responseHandler);

    /**
     * Send a multipart/form-data POST request to the Worldline Acquiring platform.
     * <p>
     * The content type of the request will be be part of the given request header list.
     * If the connection creates its own content type, it should be {@link MultipartFormDataObject#getContentType() multipart.getContentType()}.
     * Otherwise, authentication failures will occur.
     * <p>
     * The files of the multipart object are not loaded in memory: they are read, on a thread of the connection, and sent while the request is sent.
     * Their streams are closed when the request has ended, however it ended. If reading a file fails, the request fails with a {@link CommunicationException}.
     *
     * @param uri The URI to call, including any necessary query parameters.
     * @param requestHeaders An optional list of request headers.
     * @param multipart The multipart/form-data request to send.
     * @param responseHandler A handler for the response.
     * @return A future for the result of the response handler.
     */
    <R> CompletableFuture<R> post(URI uri, List<RequestHeader> requestHeaders, MultipartFormDataObject multipart, ResponseHandler<R> responseHandler);

    /**
     * Send a PUT request to the Worldline Acquiring platform.
     *
     * @param uri The URI to call, including any necessary query parameters.
     * @param requestHeaders An optional list of request headers.
     * @param body The optional body to send.
     * @param responseHandler A handler for the response.
     * @return A future for the result of the response handler.
     */
    <R> CompletableFuture<R> put(URI uri, List<RequestHeader> requestHeaders, String body, ResponseHandler<R> responseHandler);

    /**
     * Send a multipart/form-data PUT request to the Worldline Acquiring platform.
     * <p>
     * The content type of the request will be be part of the given request header list.
     * If the connection creates its own content type, it should be {@link MultipartFormDataObject#getContentType() multipart.getContentType()}.
     * Otherwise, authentication failures will occur.
     * <p>
     * The files of the multipart object are not loaded in memory: they are read, on a thread of the connection, and sent while the request is sent.
     * Their streams are closed when the request has ended, however it ended. If reading a file fails, the request fails with a {@link CommunicationException}.
     *
     * @param uri The URI to call, including any necessary query parameters.
     * @param requestHeaders An optional list of request headers.
     * @param multipart The multipart/form-data request to send.
     * @param responseHandler A handler for the response.
     * @return A future for the result of the response handler.
     */
    <R> CompletableFuture<R> put(URI uri, List<RequestHeader> requestHeaders, MultipartFormDataObject multipart, ResponseHandler<R> responseHandler);
}
