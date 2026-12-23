package com.worldline.acquiring.sdk.java;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Properties;
import java.util.Set;

import com.worldline.acquiring.sdk.java.authentication.AsyncAuthenticator;
import com.worldline.acquiring.sdk.java.authentication.AsyncOAuth2Authenticator;
import com.worldline.acquiring.sdk.java.authentication.Authenticator;
import com.worldline.acquiring.sdk.java.authentication.AuthorizationType;
import com.worldline.acquiring.sdk.java.authentication.OAuth2Authenticator;
import com.worldline.acquiring.sdk.java.communication.AsyncConnection;
import com.worldline.acquiring.sdk.java.communication.AsyncDefaultConnectionBuilder;
import com.worldline.acquiring.sdk.java.communication.Connection;
import com.worldline.acquiring.sdk.java.communication.DefaultConnectionBuilder;
import com.worldline.acquiring.sdk.java.communication.MetadataProvider;
import com.worldline.acquiring.sdk.java.communication.MetadataProviderBuilder;
import com.worldline.acquiring.sdk.java.json.DefaultMarshaller;

/**
 * Worldline Acquiring platform factory for several SDK components.
 */
public final class Factory {

    private Factory() {
    }

    /**
     * Creates a {@link CommunicatorConfiguration} based on the configuration
     * values in {@code configurationFileUri} and {@code authorizationId} and
     * {@code authorizationSecret}.
     */
    public static CommunicatorConfiguration createConfiguration(URI configurationFileUri, String authorizationId, String authorizationSecret) {
        Properties properties = new Properties();
        try (InputStream configurationFileInputStream = configurationFileUri.toURL().openStream()) {
            properties.load(configurationFileInputStream);
            return new CommunicatorConfiguration(properties)
                    .withAuthorizationId(authorizationId)
                    .withAuthorizationSecret(authorizationSecret);
        } catch (IOException e) {
            throw new IllegalStateException("Unable to load properties", e);
        }
    }

    /**
     * Creates a {@link CommunicatorBuilder} based on the configuration values in
     * {@code configurationFileUri}, {@code authorizationId} and {@code authorizationSecret}.
     */
    public static CommunicatorBuilder createCommunicatorBuilder(URI configurationFileUri, String authorizationId, String authorizationSecret) {
        CommunicatorConfiguration configuration = createConfiguration(configurationFileUri, authorizationId, authorizationSecret);
        return createCommunicatorBuilder(configuration);
    }

    /**
     * Creates a {@link CommunicatorBuilder} based on the passed configuration.
     */
    @SuppressWarnings("resource")
    public static CommunicatorBuilder createCommunicatorBuilder(CommunicatorConfiguration configuration) {

        MetadataProvider metadataProvider = new MetadataProviderBuilder(configuration.getIntegrator())
                .withShoppingCartExtension(configuration.getShoppingCartExtension())
                .build();

        return new CommunicatorBuilder()
                .withAPIEndpoint(configuration.getApiEndpoint())
                .withConnection(new DefaultConnectionBuilder(configuration.getConnectTimeout(), configuration.getSocketTimeout())
                        .withMaxConnections(configuration.getMaxConnections())
                        .withConnectionReuse(configuration.isConnectionReuse())
                        .withProxyConfiguration(configuration.getProxyConfiguration())
                        .withHttpsProtocols(configuration.getHttpsProtocols())
                        .build()
                )
                .withMetadataProvider(metadataProvider)
                .withAuthenticator(getAuthenticator(configuration))
                .withMarshaller(DefaultMarshaller.INSTANCE);
    }

    /**
     * Creates an {@link Authenticator} based on the passed configuration.
     */
    private static Authenticator getAuthenticator(CommunicatorConfiguration configuration) {
        if (configuration.getAuthorizationType() == AuthorizationType.OAUTH2) {
            return new OAuth2Authenticator(configuration);
        }
        throw new IllegalStateException("Unknown authorizationType " + configuration.getAuthorizationType());
    }

    /**
     * Creates a {@link Communicator} based on the configuration values in
     * {@code configurationFileUri}, {@code authorizationId} and {@code authorizationSecret}.
     */
    public static Communicator createCommunicator(URI configurationFileUri, String authorizationId, String authorizationSecret) {
        CommunicatorConfiguration configuration = createConfiguration(configurationFileUri, authorizationId, authorizationSecret);
        return createCommunicator(configuration);
    }

    /**
     * Creates a {@link Communicator} based on the passed configuration.
     */
    public static Communicator createCommunicator(CommunicatorConfiguration configuration) {
        CommunicatorBuilder communicatorBuilder = createCommunicatorBuilder(configuration);
        return communicatorBuilder.build();
    }

    /**
     * Creates a {@link Communicator} based on the passed parameters.
     */
    public static Communicator createCommunicator(URI apiEndpoint, Connection connection, Authenticator authenticator, MetadataProvider metadataProvider) {
        return new Communicator(apiEndpoint, connection, authenticator, metadataProvider, DefaultMarshaller.INSTANCE);
    }

    /**
     * Creates a {@link Client} based on the configuration values in
     * {@code configurationFileUri}, {@code authorizationId} and {@code authorizationSecret}.
     */
    @SuppressWarnings("resource")
    public static Client createClient(URI configurationFileUri, String authorizationId, String authorizationSecret) {
        Communicator communicator = createCommunicator(configurationFileUri, authorizationId, authorizationSecret);
        return createClient(communicator);
    }

    /**
     * Creates a {@link Client} based on the passed configuration.
     */
    @SuppressWarnings("resource")
    public static Client createClient(CommunicatorConfiguration configuration) {
        Communicator communicator = createCommunicator(configuration);
        return createClient(communicator);
    }

    /**
     * Creates a {@link Client} based on the passed parameters.
     */
    @SuppressWarnings("resource")
    public static Client createClient(URI apiEndpoint, Connection connection, Authenticator authenticator, MetadataProvider metadataProvider) {
        Communicator communicator = createCommunicator(apiEndpoint, connection, authenticator, metadataProvider);
        return createClient(communicator);
    }

    /**
     * Creates a {@link Client} based on the passed {@link Communicator}.
     */
    public static Client createClient(Communicator communicator) {
        return new Client(communicator);
    }

    /**
     * Creates an {@link AsyncCommunicatorBuilder} based on the configuration values in
     * {@code configurationFileUri}, {@code authorizationId} and {@code authorizationSecret}.
     */
    public static AsyncCommunicatorBuilder createAsyncCommunicatorBuilder(URI configurationFileUri, String authorizationId, String authorizationSecret) {
        CommunicatorConfiguration configuration = createConfiguration(configurationFileUri, authorizationId, authorizationSecret);
        return createAsyncCommunicatorBuilder(configuration);
    }

    /**
     * Creates an {@link AsyncCommunicatorBuilder} based on the passed configuration.
     */
    @SuppressWarnings("resource")
    public static AsyncCommunicatorBuilder createAsyncCommunicatorBuilder(CommunicatorConfiguration configuration) {

        MetadataProvider metadataProvider = new MetadataProviderBuilder(configuration.getIntegrator())
                .withShoppingCartExtension(configuration.getShoppingCartExtension())
                .build();

        // the authenticator checks the configuration, so an invalid configuration is refused before anything is created. The connection starts its
        // threads when it is created, so that is left to the builder: a builder that is not built, or that gets another connection, starts none
        AsyncAuthenticator authenticator = getAsyncAuthenticator(configuration);

        int connectTimeout = configuration.getConnectTimeout();
        int socketTimeout = configuration.getSocketTimeout();
        int maxConnections = configuration.getMaxConnections();
        boolean connectionReuse = configuration.isConnectionReuse();
        ProxyConfiguration proxyConfiguration = configuration.getProxyConfiguration();
        Set<String> httpsProtocols = configuration.getHttpsProtocols();

        return new AsyncCommunicatorBuilder()
                .withAPIEndpoint(configuration.getApiEndpoint())
                .withDefaultConnection(() -> new AsyncDefaultConnectionBuilder(connectTimeout, socketTimeout)
                        .withMaxConnections(maxConnections)
                        .withConnectionReuse(connectionReuse)
                        .withProxyConfiguration(proxyConfiguration)
                        .withHttpsProtocols(httpsProtocols)
                        .build()
                )
                .withMetadataProvider(metadataProvider)
                .withAuthenticator(authenticator)
                .withMarshaller(DefaultMarshaller.INSTANCE);
    }

    /**
     * Creates an {@link AsyncAuthenticator} based on the passed configuration.
     */
    private static AsyncAuthenticator getAsyncAuthenticator(CommunicatorConfiguration configuration) {
        if (configuration.getAuthorizationType() == AuthorizationType.OAUTH2) {
            return new AsyncOAuth2Authenticator(configuration);
        }
        throw new IllegalStateException("Unknown authorizationType " + configuration.getAuthorizationType());
    }

    /**
     * Creates an {@link AsyncCommunicator} based on the configuration values in
     * {@code configurationFileUri}, {@code authorizationId} and {@code authorizationSecret}.
     */
    public static AsyncCommunicator createAsyncCommunicator(URI configurationFileUri, String authorizationId, String authorizationSecret) {
        CommunicatorConfiguration configuration = createConfiguration(configurationFileUri, authorizationId, authorizationSecret);
        return createAsyncCommunicator(configuration);
    }

    /**
     * Creates an {@link AsyncCommunicator} based on the passed configuration.
     */
    public static AsyncCommunicator createAsyncCommunicator(CommunicatorConfiguration configuration) {
        AsyncCommunicatorBuilder communicatorBuilder = createAsyncCommunicatorBuilder(configuration);
        try {
            return communicatorBuilder.build();
        } catch (RuntimeException e) {
            // for instance a missing API endpoint: the connection that was started for the communicator must not stay open
            communicatorBuilder.closeComponents();
            throw e;
        }
    }

    /**
     * Creates an {@link AsyncCommunicator} based on the passed parameters.
     */
    public static AsyncCommunicator createAsyncCommunicator(URI apiEndpoint, AsyncConnection connection, AsyncAuthenticator authenticator,
            MetadataProvider metadataProvider) {
        return new AsyncCommunicator(apiEndpoint, connection, authenticator, metadataProvider, DefaultMarshaller.INSTANCE);
    }

    /**
     * Creates an {@link AsyncClient} based on the configuration values in
     * {@code configurationFileUri}, {@code authorizationId} and {@code authorizationSecret}.
     */
    @SuppressWarnings("resource")
    public static AsyncClient createAsyncClient(URI configurationFileUri, String authorizationId, String authorizationSecret) {
        AsyncCommunicator communicator = createAsyncCommunicator(configurationFileUri, authorizationId, authorizationSecret);
        return createAsyncClient(communicator);
    }

    /**
     * Creates an {@link AsyncClient} based on the passed configuration.
     */
    @SuppressWarnings("resource")
    public static AsyncClient createAsyncClient(CommunicatorConfiguration configuration) {
        AsyncCommunicator communicator = createAsyncCommunicator(configuration);
        return createAsyncClient(communicator);
    }

    /**
     * Creates an {@link AsyncClient} based on the passed parameters.
     */
    @SuppressWarnings("resource")
    public static AsyncClient createAsyncClient(URI apiEndpoint, AsyncConnection connection, AsyncAuthenticator authenticator,
            MetadataProvider metadataProvider) {
        AsyncCommunicator communicator = createAsyncCommunicator(apiEndpoint, connection, authenticator, metadataProvider);
        return createAsyncClient(communicator);
    }

    /**
     * Creates an {@link AsyncClient} based on the passed {@link AsyncCommunicator}.
     */
    public static AsyncClient createAsyncClient(AsyncCommunicator communicator) {
        return new AsyncClient(communicator);
    }
}
