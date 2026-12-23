package com.worldline.acquiring.sdk.java.communication;

import java.util.Set;
import java.util.concurrent.Executor;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;

import com.worldline.acquiring.sdk.java.CommunicatorConfiguration;
import com.worldline.acquiring.sdk.java.ProxyConfiguration;

/**
 * Builder for {@link AsyncDefaultConnection} objects.
 */
public class AsyncDefaultConnectionBuilder {

    /**
     * The default number of I/O threads.
     */
    static final int DEFAULT_IO_THREADS = Math.max(1, Math.min(Runtime.getRuntime().availableProcessors(), 4));

    /**
     * The default for the largest response body that is accepted.
     */
    static final int DEFAULT_MAX_BODY_SIZE = 10 * 1024 * 1024;

    final int connectTimeout;
    final int socketTimeout;
    int maxConnections;
    int ioThreads = DEFAULT_IO_THREADS;
    int maxBodySize = DEFAULT_MAX_BODY_SIZE;
    boolean connectionReuse;
    ProxyConfiguration proxyConfiguration;
    SSLContext sslContext;
    Set<String> httpsProtocols;
    HostnameVerifier hostnameVerifier;
    Executor completionExecutor;

    public AsyncDefaultConnectionBuilder(int connectTimeout, int socketTimeout) {
        this.connectTimeout = connectTimeout;
        this.socketTimeout = socketTimeout;

        maxConnections = CommunicatorConfiguration.DEFAULT_MAX_CONNECTIONS;
        connectionReuse = true;
        httpsProtocols = CommunicatorConfiguration.DEFAULT_HTTPS_PROTOCOLS;
    }

    /**
     * Sets the maximum number of connections. Defaults to {@link CommunicatorConfiguration#DEFAULT_MAX_CONNECTIONS}.
     */
    public AsyncDefaultConnectionBuilder withMaxConnections(int maxConnections) {
        this.maxConnections = maxConnections;
        return this;
    }

    /**
     * Sets the number of threads of the HTTP client that do the network I/O. Defaults to the number of processors, at most 4.
     * <p>
     * A connection that sends few requests at a time, for instance one that is used for a single request at a time, needs only one.
     *
     * @throws IllegalArgumentException if the number is less than 1
     */
    public AsyncDefaultConnectionBuilder withIoThreads(int ioThreads) {
        if (ioThreads < 1) {
            throw new IllegalArgumentException("ioThreads must be positive");
        }
        this.ioThreads = ioThreads;
        return this;
    }

    /**
     * Sets the largest response body in bytes that is accepted. A larger response makes the call fail with a {@link CommunicationException}.
     * Defaults to 10 MB.
     * <p>
     * The asynchronous connection keeps a response in memory, so this limit also limits the memory that a request that is running needs. It does not
     * limit the files of a multipart request, because those are not kept in memory.
     *
     * @throws IllegalArgumentException if the size is less than 1
     */
    public AsyncDefaultConnectionBuilder withMaxBodySize(int maxBodySize) {
        if (maxBodySize < 1) {
            throw new IllegalArgumentException("maxBodySize must be positive");
        }
        this.maxBodySize = maxBodySize;
        return this;
    }

    /**
     * Sets whether or not connections should be reused. Defaults to on ({@code true}).
     * <p>
     * This method can be used to turn off connection reuse. This may be necessary in case (proxy) servers do not
     * handle reused connections well. This may lead to instances of {@link CommunicationException} to be thrown.
     */
    public AsyncDefaultConnectionBuilder withConnectionReuse(boolean connectionReuse) {
        this.connectionReuse = connectionReuse;
        return this;
    }

    /**
     * Sets the proxy configuration to use. Defaults to no proxy configuration.
     */
    public AsyncDefaultConnectionBuilder withProxyConfiguration(ProxyConfiguration proxyConfiguration) {
        this.proxyConfiguration = proxyConfiguration;
        return this;
    }

    /**
     * Sets the HTTPS protocols to support. Defaults to {@link CommunicatorConfiguration#DEFAULT_HTTPS_PROTOCOLS}.
     * A {@code null} or empty set also means the default protocols.
     */
    public AsyncDefaultConnectionBuilder withHttpsProtocols(Set<String> httpsProtocols) {
        this.httpsProtocols = httpsProtocols;
        return this;
    }

    /**
     * Sets the SSL context to use for HTTPS connections. Defaults to the default SSL context of the JVM.
     * <p>
     * This method can be used to provide a customized SSL context, for instance one with its own trust store or key store.
     */
    public AsyncDefaultConnectionBuilder withSslContext(SSLContext sslContext) {
        this.sslContext = sslContext;
        return this;
    }

    /**
     * Sets the host name verifier to use for HTTPS connections. Defaults to a strict verifier that follows the rules for host names in certificates.
     */
    public AsyncDefaultConnectionBuilder withHostnameVerifier(HostnameVerifier hostnameVerifier) {
        this.hostnameVerifier = hostnameVerifier;
        return this;
    }

    /**
     * Sets the executor that runs the response handler, and everything that depends on the future that a request returns. The connection never does
     * that on one of its I/O threads, because the handlers are code of the caller and may take long or block.
     * <p>
     * Defaults to a small pool of daemon threads that the connection creates, and stops when it is closed. An executor that is given here is not
     * stopped by the connection: whoever created it has to do that.
     */
    public AsyncDefaultConnectionBuilder withCompletionExecutor(Executor completionExecutor) {
        this.completionExecutor = completionExecutor;
        return this;
    }

    /**
     * Creates a fully initialized {@link AsyncDefaultConnection} object. It is started, and should be closed when it is no longer needed.
     */
    public AsyncDefaultConnection build() {
        return new AsyncDefaultConnection(this);
    }
}
