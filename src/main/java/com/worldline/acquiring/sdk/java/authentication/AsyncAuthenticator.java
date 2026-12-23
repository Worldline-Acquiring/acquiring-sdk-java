package com.worldline.acquiring.sdk.java.authentication;

import java.net.URI;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.worldline.acquiring.sdk.java.communication.RequestHeader;

/**
 * Used to authenticate requests to the Worldline Acquiring platform without blocking a thread. Thread-safe.
 */
public interface AsyncAuthenticator {

    /**
     * Returns a future for a value that can be used for the "Authorization" header.
     * <p>
     * The future completes exceptionally if the value cannot be created, for instance with an {@link OAuth2Exception}.
     * Cancelling the future stops waiting for the value. An implementation may share work between calls, for instance one request for an access token that
     * several calls wait for: cancelling the future of one call then does not cancel that work, so the other calls are not affected.
     *
     * @param httpMethod The HTTP method.
     * @param resourceUri The {@link URI} of the resource.
     * @param requestHeaders
     *            A list of {@link RequestHeader}s. This list may not be
     *            modified and may not contain headers with the same name.
     */
    CompletableFuture<String> getAuthorization(String httpMethod, URI resourceUri, List<RequestHeader> requestHeaders);
}
