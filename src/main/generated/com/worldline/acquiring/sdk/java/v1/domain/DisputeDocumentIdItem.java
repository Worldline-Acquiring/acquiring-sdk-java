/*
 * This file was automatically generated.
 */

package com.worldline.acquiring.sdk.java.v1.domain;

public class DisputeDocumentIdItem {

    private String documentId;

    /**
     * The identifier of a document related to the dispute case.
     * <p>
     * The identifier changes once the document is linked to a dispute:
     * <ul>
     *   <li>When you upload a document, we return a temporary identifier. Use it only in the
     * {@code documentIds} of <a href="#operation/submitEvidence">Submit Evidence</a>.</li>
     *   <li>After the evidence is submitted, the document gets a permanent identifier. This identifier is shown in the dispute's
     * entries and is the one you use with <a href="#operation/getDisputeDocument">Retrieve Dispute Document</a>.
     * The temporary identifier can no longer be used.</li>
     * </ul>
     */
    public String getDocumentId() {
        return documentId;
    }

    /**
     * The identifier of a document related to the dispute case.
     * <p>
     * The identifier changes once the document is linked to a dispute:
     * <ul>
     *   <li>When you upload a document, we return a temporary identifier. Use it only in the
     * {@code documentIds} of <a href="#operation/submitEvidence">Submit Evidence</a>.</li>
     *   <li>After the evidence is submitted, the document gets a permanent identifier. This identifier is shown in the dispute's
     * entries and is the one you use with <a href="#operation/getDisputeDocument">Retrieve Dispute Document</a>.
     * The temporary identifier can no longer be used.</li>
     * </ul>
     */
    public void setDocumentId(String value) {
        this.documentId = value;
    }

    /**
     * The identifier of a document related to the dispute case.
     * <p>
     * The identifier changes once the document is linked to a dispute:
     * <ul>
     *   <li>When you upload a document, we return a temporary identifier. Use it only in the
     * {@code documentIds} of <a href="#operation/submitEvidence">Submit Evidence</a>.</li>
     *   <li>After the evidence is submitted, the document gets a permanent identifier. This identifier is shown in the dispute's
     * entries and is the one you use with <a href="#operation/getDisputeDocument">Retrieve Dispute Document</a>.
     * The temporary identifier can no longer be used.</li>
     * </ul>
     */
    public DisputeDocumentIdItem withDocumentId(String value) {
        this.documentId = value;
        return this;
    }
}
