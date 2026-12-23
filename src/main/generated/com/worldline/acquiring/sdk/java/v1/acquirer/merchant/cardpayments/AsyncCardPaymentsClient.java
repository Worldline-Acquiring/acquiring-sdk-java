/*
 * This file was automatically generated.
 */

package com.worldline.acquiring.sdk.java.v1.acquirer.merchant.cardpayments;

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
import com.worldline.acquiring.sdk.java.v1.domain.ApiActionResponse;
import com.worldline.acquiring.sdk.java.v1.domain.ApiActionResponseForRefund;
import com.worldline.acquiring.sdk.java.v1.domain.ApiCaptureRequest;
import com.worldline.acquiring.sdk.java.v1.domain.ApiIncrementRequest;
import com.worldline.acquiring.sdk.java.v1.domain.ApiIncrementResponse;
import com.worldline.acquiring.sdk.java.v1.domain.ApiPaymentErrorResponse;
import com.worldline.acquiring.sdk.java.v1.domain.ApiPaymentRefundRequest;
import com.worldline.acquiring.sdk.java.v1.domain.ApiPaymentRequest;
import com.worldline.acquiring.sdk.java.v1.domain.ApiPaymentResource;
import com.worldline.acquiring.sdk.java.v1.domain.ApiPaymentResponse;
import com.worldline.acquiring.sdk.java.v1.domain.ApiPaymentReversalRequest;
import com.worldline.acquiring.sdk.java.v1.domain.ApiReversalResponse;

/**
 * CardPayments client that does not block a thread: its methods return futures. Thread-safe.
 */
public class AsyncCardPaymentsClient extends AsyncApiResource {

    private static final ExceptionFactory EXCEPTION_FACTORY = new ExceptionFactory();

    public AsyncCardPaymentsClient(AsyncApiResource parent, Map<String, String> pathContext) {
        super(parent, pathContext);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/payments
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Payments/operation/processPayment">Create payment</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param body ApiPaymentRequest
     * @return A future for the ApiPaymentResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiPaymentResponse> processPayment(ApiPaymentRequest body) {
        return processPayment(body, null);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/payments
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Payments/operation/processPayment">Create payment</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param body ApiPaymentRequest
     * @param context CallContext
     * @return A future for the ApiPaymentResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiPaymentResponse> processPayment(ApiPaymentRequest body, CallContext context) {
        String uri = instantiateUri("/processing/v1/{acquirerId}/{merchantId}/payments", null);
        CompletableFuture<ApiPaymentResponse> future = communicator.post(
                uri,
                null,
                null,
                body,
                ApiPaymentResponse.class,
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
     * Resource /processing/v1/{acquirerId}/{merchantId}/payments/{paymentId}
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Payments/operation/getPaymentStatus">Retrieve payment</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param paymentId String
     * @param query GetPaymentStatusParams
     * @return A future for the ApiPaymentResource
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiPaymentResource> getPaymentStatus(String paymentId, GetPaymentStatusParams query) {
        return getPaymentStatus(paymentId, query, null);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/payments/{paymentId}
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Payments/operation/getPaymentStatus">Retrieve payment</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param paymentId String
     * @param query GetPaymentStatusParams
     * @param context CallContext
     * @return A future for the ApiPaymentResource
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiPaymentResource> getPaymentStatus(String paymentId, GetPaymentStatusParams query, CallContext context) {
        Map<String, String> pathContext = new TreeMap<>();
        pathContext.put("paymentId", paymentId);
        String uri = instantiateUri("/processing/v1/{acquirerId}/{merchantId}/payments/{paymentId}", pathContext);
        CompletableFuture<ApiPaymentResource> future = communicator.get(
                uri,
                null,
                query,
                ApiPaymentResource.class,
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
     * Resource /processing/v1/{acquirerId}/{merchantId}/payments/{paymentId}/captures
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Payments/operation/simpleCaptureOfPayment">Capture payment</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param paymentId String
     * @param body ApiCaptureRequest
     * @return A future for the ApiActionResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiActionResponse> simpleCaptureOfPayment(String paymentId, ApiCaptureRequest body) {
        return simpleCaptureOfPayment(paymentId, body, null);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/payments/{paymentId}/captures
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Payments/operation/simpleCaptureOfPayment">Capture payment</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param paymentId String
     * @param body ApiCaptureRequest
     * @param context CallContext
     * @return A future for the ApiActionResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiActionResponse> simpleCaptureOfPayment(String paymentId, ApiCaptureRequest body, CallContext context) {
        Map<String, String> pathContext = new TreeMap<>();
        pathContext.put("paymentId", paymentId);
        String uri = instantiateUri("/processing/v1/{acquirerId}/{merchantId}/payments/{paymentId}/captures", pathContext);
        CompletableFuture<ApiActionResponse> future = communicator.post(
                uri,
                null,
                null,
                body,
                ApiActionResponse.class,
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
     * Resource /processing/v1/{acquirerId}/{merchantId}/payments/{paymentId}/authorization-reversals
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Payments/operation/reverseAuthorization">Reverse authorization</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param paymentId String
     * @param body ApiPaymentReversalRequest
     * @return A future for the ApiReversalResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiReversalResponse> reverseAuthorization(String paymentId, ApiPaymentReversalRequest body) {
        return reverseAuthorization(paymentId, body, null);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/payments/{paymentId}/authorization-reversals
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Payments/operation/reverseAuthorization">Reverse authorization</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param paymentId String
     * @param body ApiPaymentReversalRequest
     * @param context CallContext
     * @return A future for the ApiReversalResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiReversalResponse> reverseAuthorization(String paymentId, ApiPaymentReversalRequest body, CallContext context) {
        Map<String, String> pathContext = new TreeMap<>();
        pathContext.put("paymentId", paymentId);
        String uri = instantiateUri("/processing/v1/{acquirerId}/{merchantId}/payments/{paymentId}/authorization-reversals", pathContext);
        CompletableFuture<ApiReversalResponse> future = communicator.post(
                uri,
                null,
                null,
                body,
                ApiReversalResponse.class,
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
     * Resource /processing/v1/{acquirerId}/{merchantId}/payments/{paymentId}/increments
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Payments/operation/incrementPayment">Increment authorization</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param paymentId String
     * @param body ApiIncrementRequest
     * @return A future for the ApiIncrementResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiIncrementResponse> incrementPayment(String paymentId, ApiIncrementRequest body) {
        return incrementPayment(paymentId, body, null);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/payments/{paymentId}/increments
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Payments/operation/incrementPayment">Increment authorization</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param paymentId String
     * @param body ApiIncrementRequest
     * @param context CallContext
     * @return A future for the ApiIncrementResponse
     * @throws ValidationException if the request was not correct and couldn't be processed (HTTP status code 400)
     * @throws AuthorizationException if the request was not allowed (HTTP status code 403)
     * @throws ReferenceException if an object was attempted to be referenced that doesn't exist or has been removed,
     *            or there was a conflict (HTTP status code 404, 409 or 410)
     * @throws PlatformException if something went wrong at the Worldline Acquiring platform,
     *            the Worldline Acquiring platform was unable to process a message from a downstream partner/acquirer,
     *            or the service that you're trying to reach is temporary unavailable (HTTP status code 500, 502 or 503)
     * @throws ApiException if the Worldline Acquiring platform returned any other error
     */
    public CompletableFuture<ApiIncrementResponse> incrementPayment(String paymentId, ApiIncrementRequest body, CallContext context) {
        Map<String, String> pathContext = new TreeMap<>();
        pathContext.put("paymentId", paymentId);
        String uri = instantiateUri("/processing/v1/{acquirerId}/{merchantId}/payments/{paymentId}/increments", pathContext);
        CompletableFuture<ApiIncrementResponse> future = communicator.post(
                uri,
                null,
                null,
                body,
                ApiIncrementResponse.class,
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
     * Resource /processing/v1/{acquirerId}/{merchantId}/payments/{paymentId}/refunds
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Payments/operation/createRefund">Refund card payment</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param paymentId String
     * @param body ApiPaymentRefundRequest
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
    public CompletableFuture<ApiActionResponseForRefund> createRefund(String paymentId, ApiPaymentRefundRequest body) {
        return createRefund(paymentId, body, null);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/payments/{paymentId}/refunds
     * - <a href="https://docs.acquiring.worldline-solutions.com/api-reference#tag/Card-Payments/operation/createRefund">Refund card payment</a>
     * <p>
     * A failure of the call is reported by the returned future, which fails with the exceptions below.
     * Invalid arguments, such as a {@code null} path parameter, are not reported by the future: the method throws an exception for them, like the synchronous method does.
     *
     * @param paymentId String
     * @param body ApiPaymentRefundRequest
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
    public CompletableFuture<ApiActionResponseForRefund> createRefund(String paymentId, ApiPaymentRefundRequest body, CallContext context) {
        Map<String, String> pathContext = new TreeMap<>();
        pathContext.put("paymentId", paymentId);
        String uri = instantiateUri("/processing/v1/{acquirerId}/{merchantId}/payments/{paymentId}/refunds", pathContext);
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
