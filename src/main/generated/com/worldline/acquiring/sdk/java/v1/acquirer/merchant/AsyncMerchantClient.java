/*
 * This file was automatically generated.
 */

package com.worldline.acquiring.sdk.java.v1.acquirer.merchant;

import java.util.Map;

import com.worldline.acquiring.sdk.java.AsyncApiResource;
import com.worldline.acquiring.sdk.java.v1.acquirer.merchant.accountverifications.AsyncAccountVerificationsClient;
import com.worldline.acquiring.sdk.java.v1.acquirer.merchant.balanceinquiries.AsyncBalanceInquiriesClient;
import com.worldline.acquiring.sdk.java.v1.acquirer.merchant.cardpayments.AsyncCardPaymentsClient;
import com.worldline.acquiring.sdk.java.v1.acquirer.merchant.cardrefunds.AsyncCardRefundsClient;
import com.worldline.acquiring.sdk.java.v1.acquirer.merchant.dynamiccurrencyconversion.AsyncDynamicCurrencyConversionClient;
import com.worldline.acquiring.sdk.java.v1.acquirer.merchant.technicalreversals.AsyncTechnicalReversalsClient;

/**
 * Merchant client that does not block a thread: its methods return futures. Thread-safe.
 */
public class AsyncMerchantClient extends AsyncApiResource {

    public AsyncMerchantClient(AsyncApiResource parent, Map<String, String> pathContext) {
        super(parent, pathContext);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/payments
     *
     * @return AsyncCardPaymentsClient
     */
    public AsyncCardPaymentsClient cardPayments() {
        return new AsyncCardPaymentsClient(this, null);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/refunds
     *
     * @return AsyncCardRefundsClient
     */
    public AsyncCardRefundsClient cardRefunds() {
        return new AsyncCardRefundsClient(this, null);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/account-verifications
     *
     * @return AsyncAccountVerificationsClient
     */
    public AsyncAccountVerificationsClient accountVerifications() {
        return new AsyncAccountVerificationsClient(this, null);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/balance-inquiries
     *
     * @return AsyncBalanceInquiriesClient
     */
    public AsyncBalanceInquiriesClient balanceInquiries() {
        return new AsyncBalanceInquiriesClient(this, null);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}/operations/{operationId}/reverse
     *
     * @return AsyncTechnicalReversalsClient
     */
    public AsyncTechnicalReversalsClient technicalReversals() {
        return new AsyncTechnicalReversalsClient(this, null);
    }

    /**
     * Resource /services/v1/{acquirerId}/{merchantId}/dcc-rates
     *
     * @return AsyncDynamicCurrencyConversionClient
     */
    public AsyncDynamicCurrencyConversionClient dynamicCurrencyConversion() {
        return new AsyncDynamicCurrencyConversionClient(this, null);
    }
}
