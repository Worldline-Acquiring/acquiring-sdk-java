package com.worldline.acquiring.sdk.java;

import java.io.Closeable;
import java.io.IOException;
import java.net.URI;
import java.util.function.Supplier;

import com.worldline.acquiring.sdk.java.authentication.AsyncAuthenticator;
import com.worldline.acquiring.sdk.java.communication.AsyncConnection;
import com.worldline.acquiring.sdk.java.communication.MetadataProvider;
import com.worldline.acquiring.sdk.java.json.Marshaller;

/**
 * Builder for an {@link AsyncCommunicator} object.
 */
public class AsyncCommunicatorBuilder {

    private URI apiEndpoint;

    private AsyncConnection connection;

    private Supplier<? extends AsyncConnection> defaultConnection;

    private MetadataProvider metadataProvider;

    private AsyncAuthenticator authenticator;

    private Marshaller marshaller;

    /**
     * Sets the Worldline Acquiring platform API endpoint URI to use.
     */
    public AsyncCommunicatorBuilder withAPIEndpoint(URI apiEndpoint) {
        this.apiEndpoint = apiEndpoint;
        return this;
    }

    /**
     * Sets the {@link AsyncConnection} to use.
     */
    public AsyncCommunicatorBuilder withConnection(AsyncConnection connection) {
        this.connection = connection;
        this.defaultConnection = null;
        return this;
    }

    /**
     * Sets how to create the {@link AsyncConnection} to use if {@link #withConnection(AsyncConnection)} is not used.
     * The supplier is called by {@link #build()}, and not before, so that a builder that is not used, or that gets another connection, starts no threads.
     */
    AsyncCommunicatorBuilder withDefaultConnection(Supplier<? extends AsyncConnection> defaultConnection) {
        this.defaultConnection = defaultConnection;
        return this;
    }

    /**
     * Sets the {@link AsyncAuthenticator} to use.
     */
    public AsyncCommunicatorBuilder withAuthenticator(AsyncAuthenticator authenticator) {
        this.authenticator = authenticator;
        return this;
    }

    /**
     * Sets the {@link MetadataProvider} to use.
     */
    public AsyncCommunicatorBuilder withMetadataProvider(MetadataProvider metadataProvider) {
        this.metadataProvider = metadataProvider;
        return this;
    }

    /**
     * Sets the {@link Marshaller} to use.
     */
    public AsyncCommunicatorBuilder withMarshaller(Marshaller marshaller) {
        this.marshaller = marshaller;
        return this;
    }

    /**
     * Creates a fully initialized {@link AsyncCommunicator} object.
     *
     * @throws IllegalArgumentException if not all required components are set
     */
    public AsyncCommunicator build() {
        AsyncConnection connectionToUse = connection;
        boolean created = false;
        if (connectionToUse == null && defaultConnection != null) {
            connectionToUse = defaultConnection.get();
            created = true;
        }

        AsyncCommunicator communicator;
        try {
            communicator = new AsyncCommunicator(
                    apiEndpoint,
                    connectionToUse,
                    authenticator,
                    metadataProvider,
                    marshaller
            );
        } catch (RuntimeException e) {
            // for instance a missing API endpoint: the connection that was started for the communicator must not stay open
            if (created) {
                closeQuietly(connectionToUse);
            }
            throw e;
        }
        if (created) {
            // building again uses the same connection, like it does for a connection that was given
            connection = connectionToUse;
            defaultConnection = null;
        }
        return communicator;
    }

    /**
     * Closes the connection and, if it needs it, the authenticator of this builder.
     * Only the {@link Factory} uses this, for components that it created itself and could not use because the communicator could not be built.
     */
    void closeComponents() {
        closeQuietly(connection);
        if (authenticator instanceof Closeable) {
            closeQuietly((Closeable) authenticator);
        }
    }

    private static void closeQuietly(Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (IOException e) {
                // closing is best effort: the exception that matters is the one of building the communicator
                return;
            }
        }
    }
}
