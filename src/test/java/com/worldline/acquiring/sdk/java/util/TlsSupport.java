package com.worldline.acquiring.sdk.java.util;

import java.util.Set;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;

import com.worldline.acquiring.sdk.java.communication.DefaultConnectionBuilder;

/**
 * Gives a connection builder a TLS context, a set of protocols and a host name verifier. This is the only test file that depends on how the builder takes
 * its TLS settings, so a change of the HTTP client library changes this file and nothing else of the suite.
 */
public final class TlsSupport {

    private TlsSupport() {
    }

    /**
     * @param protocols The protocols the connection may use; null or empty for the defaults of the SDK.
     * @param hostnameVerifier The host name verifier; null for the strict default.
     */
    public static DefaultConnectionBuilder tls(DefaultConnectionBuilder builder, SSLContext sslContext, Set<String> protocols, HostnameVerifier hostnameVerifier) {
        DefaultConnectionBuilder result = builder.withSslContext(sslContext).withHttpsProtocols(protocols);
        if (hostnameVerifier != null) {
            result = result.withHostnameVerifier(hostnameVerifier);
        }
        return result;
    }
}
