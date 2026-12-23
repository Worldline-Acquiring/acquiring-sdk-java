/*
 * This file was automatically generated.
 */

package com.worldline.acquiring.sdk.java.v1.disputemanagement;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

import com.worldline.acquiring.sdk.java.AsyncApiResource;
import com.worldline.acquiring.sdk.java.CallContext;
import com.worldline.acquiring.sdk.java.communication.CancellableFutures;
import com.worldline.acquiring.sdk.java.communication.ResponseException;
import com.worldline.acquiring.sdk.java.v1.ApiException;
import com.worldline.acquiring.sdk.java.v1.AuthorizationException;
import com.worldline.acquiring.sdk.java.v1.ExceptionFactory;
import com.worldline.acquiring.sdk.java.v1.PlatformException;
import com.worldline.acquiring.sdk.java.v1.ReferenceException;
import com.worldline.acquiring.sdk.java.v1.ValidationException;
import com.worldline.acquiring.sdk.java.v1.domain.AcceptDisputeLiabilityRequest;
import com.worldline.acquiring.sdk.java.v1.domain.ApiPaymentErrorResponse;
import com.worldline.acquiring.sdk.java.v1.domain.DisputeResponse;
import com.worldline.acquiring.sdk.java.v1.domain.SearchDisputesRequest;
import com.worldline.acquiring.sdk.java.v1.domain.SearchDisputesResponse;
import com.worldline.acquiring.sdk.java.v1.domain.SubmitEvidenceRequest;

/**
 * DisputeManagement client that does not block a thread: its methods return futures. Thread-safe.
 */
public class AsyncDisputeManagementClient extends AsyncApiResource {

    private static final ExceptionFactory EXCEPTION_FACTORY = new ExceptionFactory();

    public AsyncDisputeManagementClient(AsyncApiResource parent, Map<String, String> pathContext) {
        super(parent, pathContext);
    }

    /**
     * Resource /dispute-management/v1/disputes/search
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Dispute-Management/operation/searchDisputes">Search Disputes</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param body SearchDisputesRequest
     * @return A future for the SearchDisputesResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<SearchDisputesResponse> searchDisputes(SearchDisputesRequest body) {
        return searchDisputes(body, null);
    }

    /**
     * Resource /dispute-management/v1/disputes/search
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Dispute-Management/operation/searchDisputes">Search Disputes</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param body SearchDisputesRequest
     * @param context CallContext
     * @return A future for the SearchDisputesResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<SearchDisputesResponse> searchDisputes(SearchDisputesRequest body, CallContext context) {
        String uri = instantiateUri("/dispute-management/v1/disputes/search", null);
        CompletableFuture<SearchDisputesResponse> future = communicator.post(
                uri,
                null,
                null,
                body,
                SearchDisputesResponse.class,
                context);
        return CancellableFutures.mapFailure(future, e -> {
            if (e instanceof ResponseException) {
                ResponseException responseException = (ResponseException) e;
                final Class<?> errorType = ApiPaymentErrorResponse.class;
                final Object errorObject = communicator.getMarshaller().unmarshal(responseException.getBody(), errorType);
                return EXCEPTION_FACTORY.createException(responseException.getStatusCode(), responseException.getBody(), errorObject, context);
            }
            return e;
        });
    }

    /**
     * Resource /dispute-management/v1/disputes/{disputeId}
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Dispute-Management/operation/getDispute">Retrieve Dispute</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param disputeId String
     * @param query GetDisputeParams
     * @return A future for the DisputeResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<DisputeResponse> getDispute(String disputeId, GetDisputeParams query) {
        return getDispute(disputeId, query, null);
    }

    /**
     * Resource /dispute-management/v1/disputes/{disputeId}
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Dispute-Management/operation/getDispute">Retrieve Dispute</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param disputeId String
     * @param query GetDisputeParams
     * @param context CallContext
     * @return A future for the DisputeResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<DisputeResponse> getDispute(String disputeId, GetDisputeParams query, CallContext context) {
        Map<String, String> pathContext = new TreeMap<>();
        pathContext.put("disputeId", disputeId);
        String uri = instantiateUri("/dispute-management/v1/disputes/{disputeId}", pathContext);
        CompletableFuture<DisputeResponse> future = communicator.get(
                uri,
                null,
                query,
                DisputeResponse.class,
                context);
        return CancellableFutures.mapFailure(future, e -> {
            if (e instanceof ResponseException) {
                ResponseException responseException = (ResponseException) e;
                final Class<?> errorType = ApiPaymentErrorResponse.class;
                final Object errorObject = communicator.getMarshaller().unmarshal(responseException.getBody(), errorType);
                return EXCEPTION_FACTORY.createException(responseException.getStatusCode(), responseException.getBody(), errorObject, context);
            }
            return e;
        });
    }

    /**
     * Resource /dispute-management/v1/disputes/{disputeId}/accept
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Dispute-Management/operation/acceptDisputeLiability">Accept Liability</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param disputeId String
     * @param body AcceptDisputeLiabilityRequest
     * @return A future for the DisputeResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<DisputeResponse> acceptDisputeLiability(String disputeId, AcceptDisputeLiabilityRequest body) {
        return acceptDisputeLiability(disputeId, body, null);
    }

    /**
     * Resource /dispute-management/v1/disputes/{disputeId}/accept
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Dispute-Management/operation/acceptDisputeLiability">Accept Liability</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param disputeId String
     * @param body AcceptDisputeLiabilityRequest
     * @param context CallContext
     * @return A future for the DisputeResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<DisputeResponse> acceptDisputeLiability(String disputeId, AcceptDisputeLiabilityRequest body, CallContext context) {
        Map<String, String> pathContext = new TreeMap<>();
        pathContext.put("disputeId", disputeId);
        String uri = instantiateUri("/dispute-management/v1/disputes/{disputeId}/accept", pathContext);
        CompletableFuture<DisputeResponse> future = communicator.post(
                uri,
                null,
                null,
                body,
                DisputeResponse.class,
                context);
        return CancellableFutures.mapFailure(future, e -> {
            if (e instanceof ResponseException) {
                ResponseException responseException = (ResponseException) e;
                final Class<?> errorType = ApiPaymentErrorResponse.class;
                final Object errorObject = communicator.getMarshaller().unmarshal(responseException.getBody(), errorType);
                return EXCEPTION_FACTORY.createException(responseException.getStatusCode(), responseException.getBody(), errorObject, context);
            }
            return e;
        });
    }

    /**
     * Resource /dispute-management/v1/disputes/{disputeId}/submit-evidence
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Dispute-Management/operation/submitEvidence">Submit Evidence</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param disputeId String
     * @param body SubmitEvidenceRequest
     * @return A future for the DisputeResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<DisputeResponse> submitEvidence(String disputeId, SubmitEvidenceRequest body) {
        return submitEvidence(disputeId, body, null);
    }

    /**
     * Resource /dispute-management/v1/disputes/{disputeId}/submit-evidence
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Dispute-Management/operation/submitEvidence">Submit Evidence</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param disputeId String
     * @param body SubmitEvidenceRequest
     * @param context CallContext
     * @return A future for the DisputeResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<DisputeResponse> submitEvidence(String disputeId, SubmitEvidenceRequest body, CallContext context) {
        Map<String, String> pathContext = new TreeMap<>();
        pathContext.put("disputeId", disputeId);
        String uri = instantiateUri("/dispute-management/v1/disputes/{disputeId}/submit-evidence", pathContext);
        CompletableFuture<DisputeResponse> future = communicator.post(
                uri,
                null,
                null,
                body,
                DisputeResponse.class,
                context);
        return CancellableFutures.mapFailure(future, e -> {
            if (e instanceof ResponseException) {
                ResponseException responseException = (ResponseException) e;
                final Class<?> errorType = ApiPaymentErrorResponse.class;
                final Object errorObject = communicator.getMarshaller().unmarshal(responseException.getBody(), errorType);
                return EXCEPTION_FACTORY.createException(responseException.getStatusCode(), responseException.getBody(), errorObject, context);
            }
            return e;
        });
    }
}
