package kr.gcare.persistence.consent;

import java.io.Serializable;
import java.util.Objects;

public class ConsentDocumentKey implements Serializable {
    private static final long serialVersionUID = 1L;
    private String itemCode;
    private int documentVersion;

    public ConsentDocumentKey() { }
    public ConsentDocumentKey(String itemCode, int documentVersion) {
        this.itemCode = itemCode;
        this.documentVersion = documentVersion;
    }
    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof ConsentDocumentKey)) return false;
        ConsentDocumentKey key = (ConsentDocumentKey) other;
        return documentVersion == key.documentVersion && Objects.equals(itemCode, key.itemCode);
    }
    @Override public int hashCode() { return Objects.hash(itemCode, documentVersion); }
}
