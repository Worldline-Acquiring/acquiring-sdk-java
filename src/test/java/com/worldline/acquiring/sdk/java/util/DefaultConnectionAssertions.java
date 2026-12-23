package com.worldline.acquiring.sdk.java.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.hc.client5.http.HttpRoute;
import org.apache.hc.client5.http.auth.AuthScope;
import org.apache.hc.client5.http.auth.Credentials;
import org.apache.hc.client5.http.auth.UsernamePasswordCredentials;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.auth.BasicCredentialsProvider;
import org.apache.hc.client5.http.impl.auth.SystemDefaultCredentialsProvider;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.routing.DefaultProxyRoutePlanner;
import org.apache.hc.client5.http.impl.routing.SystemDefaultRoutePlanner;
import org.apache.hc.core5.function.Resolver;
import org.apache.hc.core5.http.HttpHost;

import com.worldline.acquiring.sdk.java.ProxyConfiguration;
import com.worldline.acquiring.sdk.java.communication.DefaultConnection;

public final class DefaultConnectionAssertions {

    private static final HttpHost TARGET = new HttpHost("https", "api.preprod.acquiring.worldline-solutions.com", 443);

    private DefaultConnectionAssertions() {
    }

    public static void assertConnection(DefaultConnection connection, int connectTimeout, int socketTimeout, int maxConnections, ProxyConfiguration proxyConfiguration) {
        assertTimeouts(connection, connectTimeout, socketTimeout);
        assertMaxConnections(connection, maxConnections, proxyConfiguration);
        if (proxyConfiguration != null) {
            assertProxy(connection, proxyConfiguration);
        } else {
            assertNoProxy(connection);
        }
    }

    public static void assertTimeouts(DefaultConnection connection, int connectTimeout, int socketTimeout) {
        PoolingHttpClientConnectionManager connectionManager = connectionManager(connection);
        @SuppressWarnings("unchecked")
        Resolver<HttpRoute, ConnectionConfig> resolver = ReflectionUtil.getField(connectionManager, "connectionConfigResolver", Resolver.class);
        ConnectionConfig connectionConfig = resolver.resolve(new HttpRoute(TARGET));
        assertEquals(connectTimeout, connectionConfig.getConnectTimeout().toMilliseconds());
        assertEquals(socketTimeout, connectionConfig.getSocketTimeout().toMilliseconds());
    }

    public static void assertMaxConnections(DefaultConnection connection, int maxConnections, ProxyConfiguration proxyConfiguration) {
        PoolingHttpClientConnectionManager connectionManager = connectionManager(connection);
        assertEquals(maxConnections, connectionManager.getDefaultMaxPerRoute());
        assertTrue(maxConnections <= connectionManager.getMaxTotal());

        HttpHost proxy = proxyConfiguration != null ? new HttpHost(proxyConfiguration.getScheme(), proxyConfiguration.getHost(), proxyConfiguration.getPort()) : null;
        HttpRoute route = proxy != null ? new HttpRoute(TARGET, null, proxy, true) : new HttpRoute(TARGET);
        assertEquals(maxConnections, connectionManager.getMaxPerRoute(route));
    }

    @SuppressWarnings("resource")
    public static void assertNoProxy(DefaultConnection connection) {
        CloseableHttpClient httpClient = ReflectionUtil.getField(connection, "httpClient", CloseableHttpClient.class);
        // don't inspect the route planner any further
        ReflectionUtil.getField(httpClient, "routePlanner", SystemDefaultRoutePlanner.class);
        // don't inspect the credentials provider any further
        ReflectionUtil.getField(httpClient, "credentialsProvider", SystemDefaultCredentialsProvider.class);
    }

    @SuppressWarnings("resource")
    public static void assertProxy(DefaultConnection connection, ProxyConfiguration proxyConfiguration) {
        CloseableHttpClient httpClient = ReflectionUtil.getField(connection, "httpClient", CloseableHttpClient.class);
        DefaultProxyRoutePlanner routePlanner = ReflectionUtil.getField(httpClient, "routePlanner", DefaultProxyRoutePlanner.class);
        HttpHost proxy = ReflectionUtil.getField(routePlanner, "proxy", HttpHost.class);
        assertEquals(proxyConfiguration.getScheme(), proxy.getSchemeName());
        assertEquals(proxyConfiguration.getHost(), proxy.getHostName());
        assertEquals(proxyConfiguration.getPort(), proxy.getPort());

        BasicCredentialsProvider credentialsProvider = ReflectionUtil.getField(httpClient, "credentialsProvider", BasicCredentialsProvider.class);
        Credentials credentials = credentialsProvider.getCredentials(new AuthScope(proxy), null);
        if (proxyConfiguration.getUsername() != null) {

            assertTrue(credentials instanceof UsernamePasswordCredentials);
            UsernamePasswordCredentials usernamePasswordCredentials = (UsernamePasswordCredentials) credentials;
            assertEquals(proxyConfiguration.getUsername(), usernamePasswordCredentials.getUserName());
            assertEquals(proxyConfiguration.getPassword(), new String(usernamePasswordCredentials.getUserPassword()));

        } else {
            assertNull(credentials);
        }
    }

    private static PoolingHttpClientConnectionManager connectionManager(DefaultConnection connection) {
        return ReflectionUtil.getField(connection, "connectionManager", PoolingHttpClientConnectionManager.class);
    }
}
