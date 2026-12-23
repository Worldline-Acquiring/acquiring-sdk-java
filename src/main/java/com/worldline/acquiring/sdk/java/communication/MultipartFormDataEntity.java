package com.worldline.acquiring.sdk.java.communication;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.apache.hc.client5.http.entity.mime.ContentBody;
import org.apache.hc.client5.http.entity.mime.FormBodyPartBuilder;
import org.apache.hc.client5.http.entity.mime.HttpMultipartMode;
import org.apache.hc.client5.http.entity.mime.InputStreamBody;
import org.apache.hc.client5.http.entity.mime.MultipartEntityBuilder;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.io.entity.HttpEntityWrapper;

import com.worldline.acquiring.sdk.java.domain.UploadableFile;

/**
 * The body of a request that uploads files. It is written to the stream that it is given, so the files are not loaded in memory, and it is used by both
 * the synchronous and the asynchronous connection.
 */
final class MultipartFormDataEntity extends HttpEntityWrapper {

    private static final ContentType TEXT_PLAIN_UTF8 = ContentType.create("text/plain", StandardCharsets.UTF_8);

    private final boolean isChunked;
    private final String contentType;

    MultipartFormDataEntity(MultipartFormDataObject multipart) {
        super(createDelegate(multipart));
        boolean hasNegativeContentLength = false;
        for (UploadableFile file : multipart.getFiles().values()) {
            hasNegativeContentLength |= file.getContentLength() < 0;
        }
        isChunked = hasNegativeContentLength;

        // the content type is the one of the multipart object: the HTTP client adds a charset to its own
        contentType = multipart.getContentType();
        String delegateContentType = super.getContentType();
        if (delegateContentType == null || !delegateContentType.contains("boundary=" + multipart.getBoundary())) {
            throw new IllegalStateException("MultipartEntityBuilder did not create the expected content type");
        }
    }

    private static HttpEntity createDelegate(MultipartFormDataObject multipart) {
        MultipartEntityBuilder builder = MultipartEntityBuilder.create()
                .setBoundary(multipart.getBoundary())
                .setMode(HttpMultipartMode.EXTENDED)
                .setMimeSubtype("mixed");
        for (Map.Entry<String, String> entry : multipart.getValues().entrySet()) {
            builder = builder.addTextBody(entry.getKey(), entry.getValue(), TEXT_PLAIN_UTF8);
        }
        for (Map.Entry<String, UploadableFile> entry : multipart.getFiles().entrySet()) {
            builder = builder.addPart(FormBodyPartBuilder.create(entry.getKey(), new UploadableFileBody(entry.getValue()), HttpMultipartMode.LEGACY).build());
        }
        return builder.build();
    }

    @Override
    public String getContentType() {
        return contentType;
    }

    @Override
    public boolean isRepeatable() {
        return false;
    }

    @Override
    public boolean isChunked() {
        return isChunked;
    }

    @Override
    public boolean isStreaming() {
        return true;
    }

    private static final class UploadableFileBody implements ContentBody {

        private final ContentBody delegate;
        private final long contentLength;

        private UploadableFileBody(UploadableFile file) {
            @SuppressWarnings("resource")
            InputStream content = file.getContent();
            delegate = new InputStreamBody(content, ContentType.create(file.getContentType()), file.getFileName());
            contentLength = Math.max(file.getContentLength(), -1);
        }

        @Override
        public String getMimeType() {
            return delegate.getMimeType();
        }

        @Override
        public String getMediaType() {
            return delegate.getMediaType();
        }

        @Override
        public String getSubType() {
            return delegate.getSubType();
        }

        @Override
        public String getCharset() {
            return delegate.getCharset();
        }

        @Override
        public long getContentLength() {
            return contentLength;
        }

        @Override
        public String getFilename() {
            return delegate.getFilename();
        }

        @Override
        public void writeTo(OutputStream out) throws IOException {
            delegate.writeTo(out);
        }
    }
}
