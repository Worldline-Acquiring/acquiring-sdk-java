package com.worldline.acquiring.sdk.java;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.net.URI;
import java.util.Collection;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import com.worldline.acquiring.sdk.java.authentication.AsyncAuthenticator;
import com.worldline.acquiring.sdk.java.authentication.AsyncOAuth2Authenticator;
import com.worldline.acquiring.sdk.java.communication.AsyncConnection;
import com.worldline.acquiring.sdk.java.communication.AsyncDefaultConnection;
import com.worldline.acquiring.sdk.java.communication.MetadataProvider;
import com.worldline.acquiring.sdk.java.communication.RequestHeader;
import com.worldline.acquiring.sdk.java.json.DefaultMarshaller;
import com.worldline.acquiring.sdk.java.util.ReflectionUtil;

class AsyncFactoryTest {

    private static final URI PROPERTIES_OAUTH2_URI = FactoryTest.PROPERTIES_OAUTH2_URI;
    private static final String AUTH_ID = FactoryTest.AUTH_ID;
    private static final String AUTH_SECRET = FactoryTest.AUTH_SECRET;

    @Test
    void testCreateAsyncCommunicatorFromAFile() throws Exception {
        try (AsyncCommunicator communicator = Factory.createAsyncCommunicator(PROPERTIES_OAUTH2_URI, AUTH_ID, AUTH_SECRET)) {
            assertCommunicator(communicator);
        }
    }

    @Test
    void testCreateAsyncCommunicatorFromAConfiguration() throws Exception {
        CommunicatorConfiguration configuration = Factory.createConfiguration(PROPERTIES_OAUTH2_URI, AUTH_ID, AUTH_SECRET);

        try (AsyncCommunicator communicator = Factory.createAsyncCommunicator(configuration)) {
            assertCommunicator(communicator);
        }
    }

    @Test
    void testCreateAsyncCommunicatorBuilder() throws Exception {
        try (AsyncCommunicator communicator = Factory.createAsyncCommunicatorBuilder(PROPERTIES_OAUTH2_URI, AUTH_ID, AUTH_SECRET).build()) {
            assertCommunicator(communicator);
        }
    }

    @Test
    void testCreateAsyncCommunicatorFromParts() throws Exception {
        AsyncConnection connection = new AsyncDefaultConnection(1000, 1000);
        AsyncAuthenticator authenticator = (httpMethod, resourceUri, requestHeaders) -> null;
        MetadataProvider metadataProvider = new MetadataProvider("Worldline");

        try (AsyncCommunicator communicator = Factory.createAsyncCommunicator(URI.create("https://api.example.com"), connection, authenticator, metadataProvider)) {
            assertSame(DefaultMarshaller.INSTANCE, communicator.getMarshaller());
            assertSame(connection, ReflectionUtil.getField(communicator, "connection", AsyncConnection.class));
            assertSame(authenticator, ReflectionUtil.getField(communicator, "authenticator", AsyncAuthenticator.class));
            assertSame(metadataProvider, ReflectionUtil.getField(communicator, "metadataProvider", MetadataProvider.class));
        }
    }

    @Test
    void testCreateAsyncClients() throws Exception {
        CommunicatorConfiguration configuration = Factory.createConfiguration(PROPERTIES_OAUTH2_URI, AUTH_ID, AUTH_SECRET);

        try (AsyncClient fromFile = Factory.createAsyncClient(PROPERTIES_OAUTH2_URI, AUTH_ID, AUTH_SECRET);
                AsyncClient fromConfiguration = Factory.createAsyncClient(configuration);
                AsyncClient fromParts = Factory.createAsyncClient(URI.create("https://api.example.com"), new AsyncDefaultConnection(1000, 1000),
                        (httpMethod, resourceUri, requestHeaders) -> null, new MetadataProvider("Worldline"))) {

            for (AsyncClient client : new AsyncClient[] { fromFile, fromConfiguration, fromParts }) {
                AsyncCommunicator communicator = ReflectionUtil.getField(client, "communicator", AsyncCommunicator.class);
                Assertions.assertNotNull(communicator);
                assertSame(DefaultMarshaller.INSTANCE, communicator.getMarshaller());
            }
        }

        AsyncCommunicator communicator = Factory.createAsyncCommunicator(configuration);
        try (AsyncClient client = Factory.createAsyncClient(communicator)) {
            assertSame(communicator, ReflectionUtil.getField(client, "communicator", AsyncCommunicator.class));
        }
    }

    @Test
    void testInvalidConfigurationLeavesNoThreadsBehind() throws Exception {
        long before = asyncThreads();

        // the OAuth2 client id is missing: the authenticator refuses it, and no connection may have been started yet
        CommunicatorConfiguration withoutClientId = Factory.createConfiguration(PROPERTIES_OAUTH2_URI, AUTH_ID, AUTH_SECRET);
        withoutClientId.setOAuth2ClientId(null);
        assertThrows(IllegalArgumentException.class, () -> Factory.createAsyncCommunicator(withoutClientId));
        assertThrows(IllegalArgumentException.class, () -> Factory.createAsyncClient(withoutClientId));

        // the API endpoint is missing: the communicator cannot be created, so the connection that was started for it must be closed
        CommunicatorConfiguration withoutEndpoint = Factory.createConfiguration(PROPERTIES_OAUTH2_URI, AUTH_ID, AUTH_SECRET).withApiEndpoint(null);
        assertThrows(IllegalArgumentException.class, () -> Factory.createAsyncCommunicator(withoutEndpoint));
        assertThrows(IllegalArgumentException.class, () -> Factory.createAsyncClient(withoutEndpoint));

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (asyncThreads() > before && System.nanoTime() < deadline) {
            Thread.sleep(50);
        }
        assertEquals(before, asyncThreads(), "threads of connections that were not closed");
    }

    @Test
    void testBuilderStartsNoThreadsUntilItBuilds() throws Exception {
        long before = asyncThreads();

        AsyncCommunicatorBuilder builder = Factory.createAsyncCommunicatorBuilder(PROPERTIES_OAUTH2_URI, AUTH_ID, AUTH_SECRET);
        // not built: nothing was started
        assertTrue(asyncThreads() <= before, "threads of a builder that was not built");

        // another connection replaces the default one, which is never created
        AsyncConnection own = mock(AsyncConnection.class);
        try (AsyncCommunicator communicator = builder.withConnection(own).build()) {
            assertSame(own, ReflectionUtil.getField(communicator, "connection", AsyncConnection.class));
        }
        assertTrue(asyncThreads() <= before, "threads of a default connection that was replaced");

        // built without another connection: the default connection is created, and is the same one when the builder builds again
        AsyncCommunicatorBuilder defaultBuilder = Factory.createAsyncCommunicatorBuilder(PROPERTIES_OAUTH2_URI, AUTH_ID, AUTH_SECRET);
        try (AsyncCommunicator first = defaultBuilder.build();
                AsyncCommunicator second = defaultBuilder.build()) {
            AsyncConnection connection = ReflectionUtil.getField(first, "connection", AsyncConnection.class);
            assertInstanceOf(AsyncDefaultConnection.class, connection);
            assertSame(connection, ReflectionUtil.getField(second, "connection", AsyncConnection.class));
            assertTrue(asyncThreads() > before);
        }
    }

    @Test
    void testConnectionThatWasCreatedByTheBuilderIsClosedWhenBuildingFails() throws Exception {
        AsyncConnection created = mock(AsyncConnection.class);
        AsyncCommunicatorBuilder builder = new AsyncCommunicatorBuilder()
                .withDefaultConnection(() -> created)
                .withAuthenticator((httpMethod, resourceUri, requestHeaders) -> null)
                .withMetadataProvider(new MetadataProvider("Worldline"))
                .withMarshaller(DefaultMarshaller.INSTANCE);

        // the API endpoint is missing
        assertThrows(IllegalArgumentException.class, builder::build);
        verify(created).close();

        // with the endpoint the builder works, and uses a new connection
        AsyncConnection another = mock(AsyncConnection.class);
        try (AsyncCommunicator communicator = builder.withDefaultConnection(() -> another).withAPIEndpoint(URI.create("https://api.example.com")).build()) {
            assertSame(another, ReflectionUtil.getField(communicator, "connection", AsyncConnection.class));
        }
    }

    /**
     * @return The number of threads of the asynchronous connections that are running.
     */
    private static long asyncThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.isAlive() && thread.getName().startsWith("acquiring-sdk-async-"))
                .count();
    }

    @Test
    void testSynchronousFactoryMethodsStillCreateTheSynchronousTypes() throws Exception {
        try (Client client = Factory.createClient(PROPERTIES_OAUTH2_URI, AUTH_ID, AUTH_SECRET)) {
            assertInstanceOf(Communicator.class, ReflectionUtil.getField(client, "communicator", Communicator.class));
        }
    }

    private static void assertCommunicator(AsyncCommunicator communicator) {
        assertSame(DefaultMarshaller.INSTANCE, communicator.getMarshaller());

        AsyncConnection connection = ReflectionUtil.getField(communicator, "connection", AsyncConnection.class);
        assertInstanceOf(AsyncDefaultConnection.class, connection);

        AsyncAuthenticator authenticator = ReflectionUtil.getField(communicator, "authenticator", AsyncAuthenticator.class);
        assertInstanceOf(AsyncOAuth2Authenticator.class, authenticator);
        assertEquals(AUTH_ID, ReflectionUtil.getField(authenticator, "clientId", String.class));
        assertEquals(AUTH_SECRET, ReflectionUtil.getField(authenticator, "clientSecret", String.class));

        MetadataProvider metadataProvider = ReflectionUtil.getField(communicator, "metadataProvider", MetadataProvider.class);
        Assertions.assertNotNull(metadataProvider);
        assertEquals(MetadataProvider.class, metadataProvider.getClass());
        Collection<RequestHeader> requestHeaders = metadataProvider.getServerMetadataHeaders();
        assertEquals(1, requestHeaders.size());
        assertEquals("X-WL-ServerMetaInfo", requestHeaders.iterator().next().getName());
    }
}
