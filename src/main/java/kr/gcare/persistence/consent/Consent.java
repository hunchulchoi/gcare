package kr.gcare.persistence.consent;

import java.util.Date;
import javax.persistence.*;

@Entity
@Table(name = "gcare_consent")
@IdClass(ConsentKey.class)
public class Consent {
    @Id @Column(name = "member_id", length = 255) private String memberId;
    @Id @Column(name = "item_code", length = 64) private String itemCode;
    @Column(name = "document_version", nullable = false) private int documentVersion;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) private ConsentState state;
    @Temporal(TemporalType.TIMESTAMP)
    @Column(name = "state_changed_at", nullable = false) private Date stateChangedAt;
    @Version @Column(nullable = false) private Long revision;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns({
        @JoinColumn(name = "item_code", referencedColumnName = "item_code", insertable = false, updatable = false),
        @JoinColumn(name = "document_version", referencedColumnName = "document_version", insertable = false, updatable = false)
    }) private ConsentDocument document;

    protected Consent() { }
    public Consent(String memberId, String itemCode) {
        this.memberId = memberId;
        this.itemCode = itemCode;
    }
    public void change(int documentVersion, ConsentState state, Date at) {
        this.documentVersion = documentVersion;
        this.state = state;
        this.stateChangedAt = new Date(at.getTime());
    }
    public String getMemberId() { return memberId; }
    public String getItemCode() { return itemCode; }
    public int getDocumentVersion() { return documentVersion; }
    public ConsentState getState() { return state; }
    public Date getStateChangedAt() { return new Date(stateChangedAt.getTime()); }
    public Long getRevision() { return revision; }
}
