/*
 * This file was automatically generated.
 */

package com.worldline.acquiring.sdk.java.v1.acquirer.merchant.cardrefunds;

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
import com.worldline.acquiring.sdk.java.v1.domain.ApiActionResponseForRefund;
import com.worldline.acquiring.sdk.java.v1.domain.ApiCaptureRequestForRefund;
import com.worldline.acquiring.sdk.java.v1.domain.ApiPaymentErrorResponse;
import com.worldline.acquiring.sdk.java.v1.domain.ApiRefundRequest;
import com.worldline.acquiring.sdk.java.v1.domain.ApiRefundResource;
import com.worldline.acquiring.sdk.java.v1.domain.ApiRefundResponse;
import com.worldline.acquiring.sdk.java.v1.domain.ApiRefundReversalRequest;

/**
 * CardRefunds client that does not block a thread: its methods return futures. Thread-safe.
 */
public class AsyncCardRefundsClient extends AsyncApiResource {

    private static final ExceptionFactory EXCEPTION_FACTORY = new ExceptionFactory();

    public AsyncCardRefundsClient(AsyncApiResource parent, Map<String, String> pathContext) {
        super(parent, pathContext);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/refunds
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Refunds/operation/processStandaloneRefund">Create standalone card refund</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param body ApiRefundRequest
     * @return A future for the ApiRefundResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiRefundResponse> processStandaloneRefund(ApiRefundRequest body) {
        return processStandaloneRefund(body, null);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/refunds
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Refunds/operation/processStandaloneRefund">Create standalone card refund</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param body ApiRefundRequest
     * @param context CallContext
     * @return A future for the ApiRefundResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiRefundResponse> processStandaloneRefund(ApiRefundRequest body, CallContext context) {
        String uri = instantiateUri("/processing/v1/{acquirerId}/{merchantId}/refunds", null);
        CompletableFuture<ApiRefundResponse> future = communicator.post(
                uri,
                null,
                null,
                body,
                ApiRefundResponse.class,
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
     * Resource /processing/v1/{acquirerId}/{merchantId}/refunds/{refundId}
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Refunds/operation/getRefund">Retrieve card refund</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param refundId String
     * @param query GetRefundParams
     * @return A future for the ApiRefundResource
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiRefundResource> getRefund(String refundId, GetRefundParams query) {
        return getRefund(refundId, query, null);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/refunds/{refundId}
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Refunds/operation/getRefund">Retrieve card refund</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param refundId String
     * @param query GetRefundParams
     * @param context CallContext
     * @return A future for the ApiRefundResource
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiRefundResource> getRefund(String refundId, GetRefundParams query, CallContext context) {
        Map<String, String> pathContext = new TreeMap<>();
        pathContext.put("refundId", refundId);
        String uri = instantiateUri("/processing/v1/{acquirerId}/{merchantId}/refunds/{refundId}", pathContext);
        CompletableFuture<ApiRefundResource> future = communicator.get(
                uri,
                null,
                query,
                ApiRefundResource.class,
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
     * Resource /processing/v1/{acquirerId}/{merchantId}/refunds/{refundId}/captures
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Refunds/operation/captureRefund">Capture refund</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param refundId String
     * @param body ApiCaptureRequestForRefund
     * @return A future for the ApiActionResponseForRefund
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiActionResponseForRefund> captureRefund(String refundId, ApiCaptureRequestForRefund body) {
        return captureRefund(refundId, body, null);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/refunds/{refundId}/captures
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Refunds/operation/captureRefund">Capture refund</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param refundId String
     * @param body ApiCaptureRequestForRefund
     * @param context CallContext
     * @return A future for the ApiActionResponseForRefund
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiActionResponseForRefund> captureRefund(String refundId, ApiCaptureRequestForRefund body, CallContext context) {
        Map<String, String> pathContext = new TreeMap<>();
        pathContext.put("refundId", refundId);
        String uri = instantiateUri("/processing/v1/{acquirerId}/{merchantId}/refunds/{refundId}/captures", pathContext);
        CompletableFuture<ApiActionResponseForRefund> future = communicator.post(
                uri,
                null,
                null,
                body,
                ApiActionResponseForRefund.class,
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
     * Resource /processing/v1/{acquirerId}/{merchantId}/refunds/{refundId}/authorization-reversals
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Refunds/operation/reverseRefundAuthorization">Reverse refund authorization</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param refundId String
     * @param body ApiRefundReversalRequest
     * @return A future for the ApiActionResponseForRefund
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiActionResponseForRefund> reverseRefundAuthorization(String refundId, ApiRefundReversalRequest body) {
        return reverseRefundAuthorization(refundId, body, null);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/refunds/{refundId}/authorization-reversals
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Refunds/operation/reverseRefundAuthorization">Reverse refund authorization</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param refundId String
     * @param body ApiRefundReversalRequest
     * @param context CallContext
     * @return A future for the ApiActionResponseForRefund
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiActionResponseForRefund> reverseRefundAuthorization(String refundId, ApiRefundReversalRequest body, CallContext context) {
        Map<String, String> pathContext = new TreeMap<>();
        pathContext.put("refundId", refundId);
        String uri = instantiateUri("/processing/v1/{acquirerId}/{merchantId}/refunds/{refundId}/authorization-reversals", pathContext);
        CompletableFuture<ApiActionResponseForRefund> future = communicator.post(
                uri,
                null,
                null,
                body,
                ApiActionResponseForRefund.class,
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
