package kr.gcare.persistence.consent;

import java.io.Serializable;
import java.util.Objects;

public class ConsentKey implements Serializable {
    private static final long serialVersionUID = 1L;
    private String memberId;
    private String itemCode;

    public ConsentKey() { }
    public ConsentKey(String memberId, String itemCode) {
        this.memberId = memberId;
        this.itemCode = itemCode;
    }
    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof ConsentKey)) return false;
        ConsentKey key = (ConsentKey) other;
        return Objects.equals(memberId, key.memberId) && Objects.equals(itemCode, key.itemCode);
    }
    @Override public int hashCode() { return Objects.hash(memberId, itemCode); }
}
