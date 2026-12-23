package com.worldline.acquiring.sdk.java.communication;

import java.nio.charset.Charset;

import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.StringEntity;

/**
 * A sub class of {@link StringEntity} that keeps its original string.
 */
class JsonEntity extends StringEntity {

    private final String string;

    JsonEntity(String string, Charset charset) {
        super(string, ContentType.create(ContentType.APPLICATION_JSON.getMimeType(), charset));
        this.string = string;
    }

    String getString() {
        return string;
    }
}
