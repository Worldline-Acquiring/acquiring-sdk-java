package com.worldline.acquiring.sdk.java.it;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.worldline.acquiring.sdk.java.AsyncCommunicator;
import com.worldline.acquiring.sdk.java.CommunicatorConfiguration;
import com.worldline.acquiring.sdk.java.Factory;
import com.worldline.acquiring.sdk.java.v1.acquirer.merchant.dynamiccurrencyconversion.AsyncDynamicCurrencyConversionClient;
import com.worldline.acquiring.sdk.java.v1.domain.GetDccRateRequest;
import com.worldline.acquiring.sdk.java.v1.domain.GetDccRateResponse;

/**
 * The asynchronous twin of {@link ConnectionPoolingTest}: all the requests are started at once from one thread, and the connections of the pool are shared.
 */
class AsyncConnectionPoolingTest extends ItTest {

    private static final long TIMEOUT_SECONDS = 60;

    @Test
    void testConnectionPoolingMaxIsRequestCount() throws Exception {
        testConnectionPooling(10);
    }

    @Test
    void testConnectionPoolingMaxIsHalfRequestCount() throws Exception {
        testConnectionPooling(5);
    }

    @Test
    void testConnectionPoolingMaxIsOne() throws Exception {
        testConnectionPooling(1);
    }

    private void testConnectionPooling(int maxConnections) throws Exception {
        CommunicatorConfiguration configuration = getCommunicatorConfiguration()
                .withMaxConnections(maxConnections);
        try (AsyncCommunicator communicator = Factory.createAsyncCommunicator(configuration)) {
            AsyncDynamicCurrencyConversionClient dynamicCurrencyConversionClient = Factory.createAsyncClient(communicator)
                    .v1()
                    .acquirer(getAcquirerId())
                    .merchant(getMerchantId())
                    .dynamicCurrencyConversion();

            List<GetDccRateRequest> requests = new ArrayList<>(10);
            List<CompletableFuture<GetDccRateResponse>> futures = new ArrayList<>(10);
            for (int i = 0; i < 10; i++) {
                GetDccRateRequest request = getDCCRateRequest(100L * (i + 1));
                requests.add(request);
                // no thread is needed to have the requests in flight together: the calls return at once
                futures.add(dynamicCurrencyConversionClient.requestDccRate(request));
            }

            for (int i = 0; i < 10; i++) {
                assertDccRateResponse(requests.get(i), futures.get(i).get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            // actual concurrent use of connections will need to be verified in the server logs
        }
    }
}
