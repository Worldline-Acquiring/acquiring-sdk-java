package com.worldline.acquiring.sdk.java.communication;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.nio.AsyncEntityProducer;
import org.apache.hc.core5.http.nio.DataStreamChannel;
import org.apache.hc.core5.http.nio.support.classic.ContentOutputStream;
import org.apache.hc.core5.http.nio.support.classic.SharedOutputBuffer;

import com.worldline.acquiring.sdk.java.domain.UploadableFile;

/**
 * Sends the files of a multipart request to the server while they are read, so they are not loaded in memory: at any time only a small buffer is held.
 */
final class MultipartEntityProducer implements AsyncEntityProducer {

    private static final int BUFFER_SIZE = 8192;

    private final MultipartFormDataObject multipart;
    private final HttpEntity entity;
    private final long contentLength;
    private final boolean chunked;
    private final String contentType;
    private final Executor writerExecutor;

    private final SharedOutputBuffer buffer = new SharedOutputBuffer(BUFFER_SIZE);
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicReference<Throwable> failure = new AtomicReference<>();
    private volatile DataStreamChannel channel;

    MultipartEntityProducer(MultipartFormDataObject multipart, Executor writerExecutor) {
        this.multipart = multipart;
        this.entity = new MultipartFormDataEntity(multipart);
        this.contentLength = entity.getContentLength();
        this.chunked = entity.isChunked();
        this.contentType = entity.getContentType();
        this.writerExecutor = writerExecutor;
    }

    @Override
    public boolean isRepeatable() {
        return false;
    }

    @Override
    public long getContentLength() {
        return contentLength;
    }

    @Override
    public String getContentType() {
        return contentType;
    }

    @Override
    public String getContentEncoding() {
        return null;
    }

    @Override
    public boolean isChunked() {
        return chunked;
    }

    @Override
    public Set<String> getTrailerNames() {
        return null;
    }

    @Override
    public int available() {
        return buffer.length();
    }

    @Override
    public void produce(DataStreamChannel dataStreamChannel) throws IOException {
        this.channel = dataStreamChannel;

        Throwable error = failure.get();
        if (error != null) {
            throw error instanceof IOException ? (IOException) error : new IOException(error);
        }

        if (started.compareAndSet(false, true)) {
            try {
                writerExecutor.execute(this::write);
            } catch (RejectedExecutionException e) {
                throw new IOException("The connection was closed", e);
            }
        }
        buffer.flush(dataStreamChannel);
    }

    private void write() {
        try {
            entity.writeTo(new ContentOutputStream(buffer));
            buffer.writeCompleted();
        } catch (IOException | RuntimeException | Error e) {
            fail(e);
        } finally {
            closeFiles();
        }
    }

    private void fail(Throwable error) {
        failure.compareAndSet(null, error);

        DataStreamChannel dataStreamChannel = channel;
        if (dataStreamChannel != null) {
            dataStreamChannel.requestOutput();
        }
    }

    @Override
    public void failed(Exception cause) {
        failure.compareAndSet(null, cause);
        releaseResources();
    }

    @Override
    public void releaseResources() {
        started.set(true);
        buffer.abort();
        closeFiles();
    }

    private void closeFiles() {
        for (UploadableFile file : multipart.getFiles().values()) {
            try {
                @SuppressWarnings("resource")
                InputStream content = file.getContent();
                content.close();
            } catch (IOException e) {
                // closing is best effort: what matters is the result of the request
                continue;
            }
        }
    }
}
