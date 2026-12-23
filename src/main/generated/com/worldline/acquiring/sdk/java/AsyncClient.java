/*
 * This file was automatically generated.
 */

package com.worldline.acquiring.sdk.java;

import java.io.Closeable;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

import com.worldline.acquiring.sdk.java.communication.AsyncPooledConnection;
import com.worldline.acquiring.sdk.java.logging.BodyObfuscator;
import com.worldline.acquiring.sdk.java.logging.CommunicatorLogger;
import com.worldline.acquiring.sdk.java.logging.HeaderObfuscator;
import com.worldline.acquiring.sdk.java.logging.LoggingCapable;
import com.worldline.acquiring.sdk.java.logging.ObfuscationCapable;
import com.worldline.acquiring.sdk.java.v1.AsyncV1Client;

/**
 * Worldline Acquiring platform client that does not block a thread while it waits for the platform:
 * its methods return {@link java.util.concurrent.CompletableFuture}s. It is the asynchronous twin of {@link Client}.
 * <p>
 * Thread-safe.
 */
public class AsyncClient extends AsyncApiResource implements Closeable, LoggingCapable, ObfuscationCapable {

    public AsyncClient(AsyncCommunicator communicator) {
        super(communicator, null);
    }

    /**
     * Utility method that delegates the call to this client's communicator.
     *
     * @see AsyncCommunicator#closeIdleConnections(long, TimeUnit)
     * @see AsyncPooledConnection#closeIdleConnections(long, TimeUnit)
     */
    public void closeIdleConnections(long idleTime, TimeUnit timeUnit) {
        communicator.closeIdleConnections(idleTime, timeUnit);
    }

    /**
     * Utility method that delegates the call to this client's communicator.
     *
     * @see AsyncCommunicator#closeExpiredConnections()
     * @see AsyncPooledConnection#closeExpiredConnections()
     */
    public void closeExpiredConnections() {
        communicator.closeExpiredConnections();
    }

    @Override
    public void setBodyObfuscator(BodyObfuscator bodyObfuscator) {
        // delegate to the communicator
        communicator.setBodyObfuscator(bodyObfuscator);
    }

    @Override
    public void setHeaderObfuscator(HeaderObfuscator headerObfuscator) {
        // delegate to the communicator
        communicator.setHeaderObfuscator(headerObfuscator);
    }

    @Override
    public void enableLogging(CommunicatorLogger communicatorLogger) {
        // delegate to the communicator
        communicator.enableLogging(communicatorLogger);
    }

    @Override
    public void disableLogging() {
        // delegate to the communicator
        communicator.disableLogging();
    }

    /**
     * Releases any system resources associated with this object, including the threads of its connection.
     * Requests that are still running are cancelled.
     */
    @Override
    public void close() throws IOException {
        communicator.close();
    }

    public AsyncV1Client v1() {
        return new AsyncV1Client(this, null);
    }
}
