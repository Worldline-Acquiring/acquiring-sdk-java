package com.worldline.acquiring.sdk.java.it;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.worldline.acquiring.sdk.java.AsyncClient;
import com.worldline.acquiring.sdk.java.Factory;
import com.worldline.acquiring.sdk.java.v1.acquirer.merchant.dynamiccurrencyconversion.AsyncDynamicCurrencyConversionClient;
import com.worldline.acquiring.sdk.java.v1.domain.GetDccRateRequest;
import com.worldline.acquiring.sdk.java.v1.domain.GetDccRateResponse;

/**
 * The asynchronous twin of {@link SDKProxyTest}.
 */
class AsyncSDKProxyTest extends ItTest {

    private static final long TIMEOUT_SECONDS = 60;

    /**
     * Smoke test for using a proxy configured through SDK properties.
     */
    @Test
    void test() throws Exception {
        try (AsyncClient client = Factory.createAsyncClient(getCommunicatorConfigurationWithProxy())) {
            AsyncDynamicCurrencyConversionClient dynamicCurrencyConversionClient = client
                    .v1()
                    .acquirer(getAcquirerId())
                    .merchant(getMerchantId())
                    .dynamicCurrencyConversion();

            GetDccRateRequest body = getDCCRateRequest();

            GetDccRateResponse response = dynamicCurrencyConversionClient.requestDccRate(body).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

            assertDccRateResponse(body, response);
        }
    }
}
