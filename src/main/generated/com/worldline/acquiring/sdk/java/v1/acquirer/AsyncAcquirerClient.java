/*
 * This file was automatically generated.
 */

package com.worldline.acquiring.sdk.java.v1.acquirer;

import java.util.Map;
import java.util.TreeMap;

import com.worldline.acquiring.sdk.java.AsyncApiResource;
import com.worldline.acquiring.sdk.java.v1.acquirer.merchant.AsyncMerchantClient;

/**
 * Acquirer client that does not block a thread: its methods return futures. Thread-safe.
 */
public class AsyncAcquirerClient extends AsyncApiResource {

    public AsyncAcquirerClient(AsyncApiResource parent, Map<String, String> pathContext) {
        super(parent, pathContext);
    }

    /**
     * Resource /processing/v1/{acquirerId}/{merchantId}
     *
     * @param merchantId String
     * @return AsyncMerchantClient
     */
    public AsyncMerchantClient merchant(String merchantId) {
        Map<String, String> subContext = new TreeMap<>();
        subContext.put("merchantId", merchantId);
        return new AsyncMerchantClient(this, subContext);
    }
}
