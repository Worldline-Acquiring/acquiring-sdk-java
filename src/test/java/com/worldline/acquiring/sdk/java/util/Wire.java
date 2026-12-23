package com.worldline.acquiring.sdk.java.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.TreeMap;

import okhttp3.Headers;
import okhttp3.mockwebserver.RecordedRequest;

/**
 * Records what the SDK sends on the wire, and what it does in situations where the HTTP client library decides, into the file named by the system
 * property {@code wire.file}. Without the property nothing is written. The file lets the behaviour of two HTTP client versions be compared.
 */
public final class Wire {

    private static final Object LOCK = new Object();

    private Wire() {
    }

    /**
     * Records the request line and all headers (sorted by name) of a request that the server received. Values that change from run to run are masked.
     */
    public static void record(String scenario, RecordedRequest request) {
        Headers headers = request.getHeaders();
        Map<String, String> sorted = new TreeMap<>();
        for (int i = 0; i < headers.size(); i++) {
            String name = headers.name(i);
            String value = headers.value(i);
            switch (name.toLowerCase()) {
            case "date":
            case "x-wl-servermetainfo":
            case "authorization":
                value = "<masked>";
                break;
            case "host":
                value = value.replaceAll(":\\d+$", ":<port>");
                break;
            default:
                break;
            }
            sorted.merge(name, value, (a, b) -> a + " | " + b);
        }
        String path = request.getPath().replaceAll("localhost:\\d+", "localhost:<port>");
        write(scenario + " | " + request.getMethod() + " " + path + " | " + sorted);
    }

    /**
     * Records a value that was observed, for example the number of requests that the server received.
     */
    public static void observe(String scenario, String key, Object value) {
        write(scenario + " | " + key + " = " + value);
    }

    private static void write(String line) {
        String file = System.getProperty("wire.file");
        if (file == null || file.isEmpty()) {
            return;
        }
        Path path = Paths.get(file);
        synchronized (LOCK) {
            try {
                Files.write(path, (line + System.lineSeparator()).getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                throw new IllegalStateException("Cannot write to " + path, e);
            }
        }
    }
}
