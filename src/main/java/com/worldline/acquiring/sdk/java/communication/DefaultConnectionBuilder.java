package com.worldline.acquiring.sdk.java.communication;

import java.util.Set;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;

import com.worldline.acquiring.sdk.java.CommunicatorConfiguration;
import com.worldline.acquiring.sdk.java.ProxyConfiguration;

/**
 * Builder for {@link DefaultConnection} objects.
 */
public class DefaultConnectionBuilder {

    final int connectTimeout;
    final int socketTimeout;
    int maxConnections;
    boolean connectionReuse;
    ProxyConfiguration proxyConfiguration;
    SSLContext sslContext;
    Set<String> httpsProtocols;
    HostnameVerifier hostnameVerifier;

    public DefaultConnectionBuilder(int connectTimeout, int socketTimeout) {
        this.connectTimeout = connectTimeout;
        this.socketTimeout = socketTimeout;

        maxConnections = CommunicatorConfiguration.DEFAULT_MAX_CONNECTIONS;
        connectionReuse = true;
        httpsProtocols = CommunicatorConfiguration.DEFAULT_HTTPS_PROTOCOLS;
    }

    /**
     * Sets the maximum number of connections. Defaults to {@link CommunicatorConfiguration#DEFAULT_MAX_CONNECTIONS}.
     */
    public DefaultConnectionBuilder withMaxConnections(int maxConnections) {
        this.maxConnections = maxConnections;
        return this;
    }

    /**
     * Sets whether or not connections should be reused. Defaults to on ({@code true}).
     * <p>
     * This method can be used to turn off connection reuse. This may be necessary in case (proxy) servers do not
     * handle reused connections well. This may lead to instances of {@link CommunicationException} to be thrown.
     */
    public DefaultConnectionBuilder withConnectionReuse(boolean connectionReuse) {
        this.connectionReuse = connectionReuse;
        return this;
    }

    /**
     * Sets the proxy configuration to use. Defaults to no proxy configuration.
     */
    public DefaultConnectionBuilder withProxyConfiguration(ProxyConfiguration proxyConfiguration) {
        this.proxyConfiguration = proxyConfiguration;
        return this;
    }

    /**
     * Sets the HTTPS protocols to support. Defaults to {@link CommunicatorConfiguration#DEFAULT_HTTPS_PROTOCOLS}.
     * A {@code null} or empty set also means the default protocols.
     */
    public DefaultConnectionBuilder withHttpsProtocols(Set<String> httpsProtocols) {
        this.httpsProtocols = httpsProtocols;
        return this;
    }

    /**
     * Sets the SSL context to use for HTTPS connections. Defaults to the default SSL context of the JVM.
     * <p>
     * This method can be used to provide a customized SSL context, for instance one with its own trust store or key store.
     */
    public DefaultConnectionBuilder withSslContext(SSLContext sslContext) {
        this.sslContext = sslContext;
        return this;
    }

    /**
     * Sets the host name verifier to use for HTTPS connections. Defaults to a strict verifier that follows the rules for host names in certificates.
     */
    public DefaultConnectionBuilder withHostnameVerifier(HostnameVerifier hostnameVerifier) {
        this.hostnameVerifier = hostnameVerifier;
        return this;
    }

    /**
     * Creates a fully initialized {@link DefaultConnection} object.
     */
    public DefaultConnection build() {
        return new DefaultConnection(this);
    }
}
