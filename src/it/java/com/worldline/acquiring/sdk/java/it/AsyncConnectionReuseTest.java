package com.worldline.acquiring.sdk.java.it;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.worldline.acquiring.sdk.java.AsyncClient;
import com.worldline.acquiring.sdk.java.CommunicatorConfiguration;
import com.worldline.acquiring.sdk.java.Factory;
import com.worldline.acquiring.sdk.java.v1.domain.GetDccRateRequest;
import com.worldline.acquiring.sdk.java.v1.domain.GetDccRateResponse;

/**
 * The asynchronous twin of {@link ConnectionReuseTest}.
 */
class AsyncConnectionReuseTest extends ItTest {

    private static final long TIMEOUT_SECONDS = 60;

    /**
     * Smoke test with connection reuse turned on (default).
     */
    @Test
    void testWithConnectionReuse() throws Exception {
        try (AsyncClient client = Factory.createAsyncClient(getCommunicatorConfiguration())) {
            test(client);
        }
    }

    /**
     * Smoke test with connection reuse turned off.
     */
    @Test
    void testWithoutConnectionReuse() throws Exception {
        CommunicatorConfiguration configuration = getCommunicatorConfiguration();
        configuration.setConnectionReuse(false);
        try (AsyncClient client = Factory.createAsyncClient(configuration)) {
            test(client);
        }
    }

    @SuppressWarnings("resource")
    private void test(AsyncClient client) throws Exception {
        GetDccRateRequest body = getDCCRateRequest();

        GetDccRateResponse response = client
                .v1()
                .acquirer(getAcquirerId())
                .merchant(getMerchantId())
                .dynamicCurrencyConversion()
                .requestDccRate(body)
                .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

        assertDccRateResponse(body, response);

        response = client
                .v1()
                .acquirer(getAcquirerId())
                .merchant(getMerchantId())
                .dynamicCurrencyConversion()
                .requestDccRate(body)
                .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

        assertDccRateResponse(body, response);
    }
}
