package com.worldline.acquiring.sdk.java.communication;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.worldline.acquiring.sdk.java.logging.BodyObfuscator;
import com.worldline.acquiring.sdk.java.logging.CommunicatorLogger;
import com.worldline.acquiring.sdk.java.logging.HeaderObfuscator;
import com.worldline.acquiring.sdk.java.logging.LogMessageBuilder;
import com.worldline.acquiring.sdk.java.logging.RequestLogMessageBuilder;
import com.worldline.acquiring.sdk.java.logging.ResponseLogMessageBuilder;

/**
 * The logging of the connections: the settings (logger and obfuscators) and the log messages for requests, responses and errors.
 * <p>
 * It is shared by the connections so that they all write the same messages. It knows nothing about the HTTP client library: the connections give it
 * the method, the URI, the headers and the body as plain values.
 */
final class ConnectionLogging {

    private static final Charset CHARSET = StandardCharsets.UTF_8;

    private final AtomicReference<BodyObfuscator> bodyObfuscator = new AtomicReference<>(BodyObfuscator.defaultObfuscator());
    private final AtomicReference<HeaderObfuscator> headerObfuscator = new AtomicReference<>(HeaderObfuscator.defaultObfuscator());

    private final AtomicReference<CommunicatorLogger> communicatorLogger = new AtomicReference<>();

    void setBodyObfuscator(BodyObfuscator bodyObfuscator) {
        if (bodyObfuscator == null) {
            throw new IllegalArgumentException("bodyObfuscator is required");
        }
        this.bodyObfuscator.set(bodyObfuscator);
    }

    void setHeaderObfuscator(HeaderObfuscator headerObfuscator) {
        if (headerObfuscator == null) {
            throw new IllegalArgumentException("headerObfuscator is required");
        }
        this.headerObfuscator.set(headerObfuscator);
    }

    void enableLogging(CommunicatorLogger communicatorLogger) {
        if (communicatorLogger == null) {
            throw new IllegalArgumentException("communicatorLogger is required");
        }
        this.communicatorLogger.set(communicatorLogger);
    }

    void disableLogging() {
        this.communicatorLogger.set(null);
    }

    /**
     * @return The logger to use, or {@code null} if logging is disabled. Read it once for each message: logging can be enabled and disabled at any time.
     */
    CommunicatorLogger getLogger() {
        return communicatorLogger.get();
    }

    /**
     * @return Whether the content type is one that is not logged as text.
     */
    static boolean isBinaryContent(String contentType) {
        return contentType != null
                && !contentType.startsWith("text/")
                && !contentType.contains("json")
                && !contentType.contains("xml");
    }

    void logRequest(CommunicatorLogger logger, String requestId, String method, String uri, List<RequestHeader> headers, String contentType, LogBody body)
            throws IOException {

        RequestLogMessageBuilder logMessageBuilder = new RequestLogMessageBuilder(requestId, method, uri, bodyObfuscator.get(), headerObfuscator.get());
        for (RequestHeader header : headers) {
            logMessageBuilder.addHeader(header.getName(), header.getValue());
        }
        body.addTo(logMessageBuilder, contentType);

        logger.log(logMessageBuilder.getMessage());
    }

    void logResponse(CommunicatorLogger logger, String requestId, long startTime, int statusCode, List<ResponseHeader> headers, String contentType, LogBody body)
            throws IOException {

        long duration = System.currentTimeMillis() - startTime;

        ResponseLogMessageBuilder logMessageBuilder = new ResponseLogMessageBuilder(requestId, statusCode, duration, bodyObfuscator.get(), headerObfuscator.get());
        for (ResponseHeader header : headers) {
            logMessageBuilder.addHeader(header.getName(), header.getValue());
        }
        body.addTo(logMessageBuilder, contentType);

        logger.log(logMessageBuilder.getMessage());
    }

    /**
     * Logs that the request could not be logged. Logging never makes a call fail: if the logger throws an exception again, that exception is
     * added to the original error as a suppressed exception and otherwise ignored.
     */
    static void logRequestFailure(CommunicatorLogger logger, String requestId, Exception error) {
        logFailure(logger, String.format("An error occurred trying to log request '%s'", requestId), error);
    }

    /**
     * Logs that the response could not be logged. Logging never makes a call fail, also not when the platform has already processed the request:
     * if the logger throws an exception again, that exception is added to the original error as a suppressed exception and otherwise ignored.
     */
    static void logResponseFailure(CommunicatorLogger logger, String requestId, Exception error) {
        logFailure(logger, String.format("An error occurred trying to log response '%s'", requestId), error);
    }

    private static void logFailure(CommunicatorLogger logger, String message, Exception error) {
        try {
            logger.log(message, error);
        } catch (RuntimeException e) {
            // the logger is broken: a result that was received must not be lost because of it
            if (e != error) {
                error.addSuppressed(e);
            }
        }
    }

    /**
     * Logs that a call failed with an error, for instance because of a network error. Does nothing if logging is disabled.
     * If the logger throws an exception, that exception is added to the error as a suppressed exception and otherwise ignored, so that the caller
     * can go on to report the error of the call, and not the one of the logger.
     */
    static void logError(CommunicatorLogger logger, String requestId, Exception error, long startTime) {
        if (logger != null) {
            final String messageTemplate = "Error occurred for outgoing request (requestId='%s', %d ms)";

            long duration = System.currentTimeMillis() - startTime;

            String message = String.format(messageTemplate, requestId, duration);

            logFailure(logger, message, error);
        }
    }

    /**
     * The body of a request or response, as it is logged.
     */
    static final class LogBody {

        private static final LogBody NONE = new LogBody(null, null, false);
        private static final LogBody EMPTY = new LogBody("", null, false);
        private static final LogBody BINARY = new LogBody(null, null, true);

        private final String text;
        private final InputStream stream;
        private final boolean binary;

        private LogBody(String text, InputStream stream, boolean binary) {
            this.text = text;
            this.stream = stream;
            this.binary = binary;
        }

        /**
         * @return For a message that has no body part at all, like the request of a GET.
         */
        static LogBody none() {
            return NONE;
        }

        /**
         * @return An empty body: the message has a body part with nothing in it.
         */
        static LogBody empty() {
            return EMPTY;
        }

        /**
         * @return A body that is not logged, only that it is binary content.
         */
        static LogBody binary() {
            return BINARY;
        }

        /**
         * @return A body that is already a string.
         */
        static LogBody text(String text) {
            return new LogBody(text, null, false);
        }

        /**
         * @return A body that is read from the stream, as UTF-8 text. The stream is not closed.
         */
        static LogBody stream(InputStream stream) {
            return new LogBody(null, stream, false);
        }

        private void addTo(LogMessageBuilder logMessageBuilder, String contentType) throws IOException {
            if (this == NONE) {
                return;
            }
            if (binary) {
                logMessageBuilder.setBinaryContentBody(contentType);
            } else if (text != null) {
                logMessageBuilder.setBody(text, contentType);
            } else {
                logMessageBuilder.setBody(stream, CHARSET, contentType);
            }
        }
    }
}
