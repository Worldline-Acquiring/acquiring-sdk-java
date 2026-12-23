package com.worldline.acquiring.sdk.java.util;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * A self-signed server certificate for the TLS tests, for localhost only, created with the keytool of the running JDK. No test dependency is needed for it.
 */
public final class TestCertificate {

    private static final char[] PASSWORD = "changeit".toCharArray();

    private final SSLContext serverContext;
    private final SSLContext clientContext;

    private TestCertificate(SSLContext serverContext, SSLContext clientContext) {
        this.serverContext = serverContext;
        this.clientContext = clientContext;
    }

    /**
     * @return A certificate for the host name localhost (and not for the address 127.0.0.1).
     */
    public static TestCertificate createForLocalhost() throws IOException, GeneralSecurityException {
        Path directory = Files.createTempDirectory("sdk-test-certificate");
        Path keyStoreFile = directory.resolve("server.p12");
        try {
            runKeytool(keyStoreFile);

            KeyStore keyStore = KeyStore.getInstance("PKCS12");
            try (InputStream stream = Files.newInputStream(keyStoreFile)) {
                keyStore.load(stream, PASSWORD);
            }

            KeyManagerFactory keyManagerFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keyManagerFactory.init(keyStore, PASSWORD);
            SSLContext serverContext = SSLContext.getInstance("TLS");
            serverContext.init(keyManagerFactory.getKeyManagers(), null, null);

            Certificate certificate = keyStore.getCertificate("server");
            KeyStore trustStore = KeyStore.getInstance("PKCS12");
            trustStore.load(null, null);
            trustStore.setCertificateEntry("server", certificate);
            TrustManagerFactory trustManagerFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trustManagerFactory.init(trustStore);
            SSLContext clientContext = SSLContext.getInstance("TLS");
            clientContext.init(null, trustManagerFactory.getTrustManagers(), null);

            return new TestCertificate(serverContext, clientContext);
        } finally {
            Files.deleteIfExists(keyStoreFile);
            Files.deleteIfExists(directory);
        }
    }

    /**
     * @return The context for the server: it has the key and the certificate.
     */
    public SSLContext serverContext() {
        return serverContext;
    }

    /**
     * @return The context for the client: it trusts only this certificate.
     */
    public SSLContext clientContext() {
        return clientContext;
    }

    private static void runKeytool(Path keyStoreFile) throws IOException {
        File keytool = findKeytool();

        List<String> command = new ArrayList<>();
        command.add(keytool.getAbsolutePath());
        command.add("-genkeypair");
        command.add("-alias");
        command.add("server");
        command.add("-keyalg");
        command.add("RSA");
        command.add("-keysize");
        command.add("2048");
        command.add("-validity");
        command.add("2");
        command.add("-dname");
        command.add("CN=localhost");
        command.add("-ext");
        command.add("SAN=dns:localhost");
        command.add("-storetype");
        command.add("PKCS12");
        command.add("-keystore");
        command.add(keyStoreFile.toString());
        command.add("-storepass");
        command.add(new String(PASSWORD));
        command.add("-keypass");
        command.add(new String(PASSWORD));

        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        try {
            String output = new String(readAll(process.getInputStream()));
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("keytool did not finish: " + output);
            }
            if (process.exitValue() != 0) {
                throw new IOException("keytool failed (" + process.exitValue() + "): " + output);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for keytool", e);
        }
    }

    private static File findKeytool() throws IOException {
        String executable = System.getProperty("os.name").toLowerCase().contains("win") ? "keytool.exe" : "keytool";
        File javaHome = new File(System.getProperty("java.home"));
        File[] candidates = { new File(javaHome, "bin/" + executable), new File(javaHome.getParentFile(), "bin/" + executable) };
        for (File candidate : candidates) {
            if (candidate.isFile()) {
                return candidate;
            }
        }
        throw new IOException("keytool not found under " + javaHome);
    }

    private static byte[] readAll(InputStream stream) throws IOException {
        java.io.ByteArrayOutputStream result = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int len;
        while ((len = stream.read(buffer)) != -1) {
            result.write(buffer, 0, len);
        }
        return result.toByteArray();
    }
}
