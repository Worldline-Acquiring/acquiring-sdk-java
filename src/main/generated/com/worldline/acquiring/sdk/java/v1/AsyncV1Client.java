/*
 * This file was automatically generated.
 */

package com.worldline.acquiring.sdk.java.v1;

import java.util.Map;
import java.util.TreeMap;

import com.worldline.acquiring.sdk.java.AsyncApiResource;
import com.worldline.acquiring.sdk.java.v1.acquirer.AsyncAcquirerClient;
import com.worldline.acquiring.sdk.java.v1.disputedocuments.AsyncDisputeDocumentsClient;
import com.worldline.acquiring.sdk.java.v1.disputeentries.AsyncDisputeEntriesClient;
import com.worldline.acquiring.sdk.java.v1.disputemanagement.AsyncDisputeManagementClient;
import com.worldline.acquiring.sdk.java.v1.ping.AsyncPingClient;

/**
 * V1 client that does not block a thread: its methods return futures. Thread-safe.
 */
public class AsyncV1Client extends AsyncApiResource {

    public AsyncV1Client(AsyncApiResource parent, Map<String, String> pathContext) {
        super(parent, pathContext);
    }

    /**
     * Resource /processing/v1/{acquirerId}
     *
     * @param acquirerId String
     * @return AsyncAcquirerClient
     */
    public AsyncAcquirerClient acquirer(String acquirerId) {
        Map<String, String> subContext = new TreeMap<>();
        subContext.put("acquirerId", acquirerId);
        return new AsyncAcquirerClient(this, subContext);
    }

    /**
     * Resource /services/v1/ping
     *
     * @return AsyncPingClient
     */
    public AsyncPingClient ping() {
        return new AsyncPingClient(this, null);
    }

    /**
     * Resource /dispute-management/v1/disputes/search
     *
     * @return AsyncDisputeManagementClient
     */
    public AsyncDisputeManagementClient disputeManagement() {
        return new AsyncDisputeManagementClient(this, null);
    }

    /**
     * Resource /dispute-management/v1/documents
     *
     * @return AsyncDisputeDocumentsClient
     */
    public AsyncDisputeDocumentsClient disputeDocuments() {
        return new AsyncDisputeDocumentsClient(this, null);
    }

    /**
     * Resource /dispute-management/v1/dispute-entries/search
     *
     * @return AsyncDisputeEntriesClient
     */
    public AsyncDisputeEntriesClient disputeEntries() {
        return new AsyncDisputeEntriesClient(this, null);
    }
}
