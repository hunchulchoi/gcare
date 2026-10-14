package kr.gcare.persistence.consent;

import java.util.Date;
import java.util.UUID;
import javax.persistence.*;

@Entity
@Table(name = "gcare_consent_history", uniqueConstraints = @UniqueConstraint(
    name = "uk_consent_history_revision", columnNames = {"member_id", "item_code", "revision"}))
public class ConsentHistory {
    @Id @Column(name = "history_id", length = 36) private String historyId;
    @Column(name = "member_id", nullable = false, length = 255) private String memberId;
    @Column(name = "item_code", nullable = false, length = 64) private String itemCode;
    @Column(name = "document_version", nullable = false) private int documentVersion;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) private ConsentState action;
    @Temporal(TemporalType.TIMESTAMP)
    @Column(name = "acted_at", nullable = false) private Date actedAt;
    @Column(nullable = false) private long revision;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns({
        @JoinColumn(name = "item_code", referencedColumnName = "item_code", insertable = false, updatable = false),
        @JoinColumn(name = "document_version", referencedColumnName = "document_version", insertable = false, updatable = false)
    }) private ConsentDocument document;

    protected ConsentHistory() { }
    public ConsentHistory(Consent consent) {
        historyId = UUID.randomUUID().toString();
        memberId = consent.getMemberId();
        itemCode = consent.getItemCode();
        documentVersion = consent.getDocumentVersion();
        action = consent.getState();
        actedAt = consent.getStateChangedAt();
        revision = consent.getRevision();
    }
    public String getHistoryId() { return historyId; }
    public String getMemberId() { return memberId; }
    public String getItemCode() { return itemCode; }
    public int getDocumentVersion() { return documentVersion; }
    public ConsentState getAction() { return action; }
    public Date getActedAt() { return new Date(actedAt.getTime()); }
    public long getRevision() { return revision; }
}
