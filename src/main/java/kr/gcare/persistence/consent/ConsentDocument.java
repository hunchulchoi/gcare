package kr.gcare.persistence.consent;

import java.util.Date;
import javax.persistence.*;

@Entity
@Table(name = "gcare_consent_document")
@IdClass(ConsentDocumentKey.class)
public class ConsentDocument {
    @Id @Column(name = "item_code", length = 64) private String itemCode;
    @Id @Column(name = "document_version") private int documentVersion;
    @Column(nullable = false, length = 255) private String title;
    @Lob @Column(nullable = false) private String body;
    @Column(nullable = false) private boolean required;
    @Column(nullable = false, length = 16) private String audience;
    @Column(nullable = false) private boolean published;
    @Temporal(TemporalType.TIMESTAMP)
    @Column(name = "effective_at", nullable = false) private Date effectiveAt;

    protected ConsentDocument() { }
    public String getItemCode() { return itemCode; }
    public int getDocumentVersion() { return documentVersion; }
    public String getTitle() { return title; }
    public String getBody() { return body; }
    public boolean isRequired() { return required; }
    public String getAudience() { return audience; }
    public boolean isPublished() { return published; }
    public Date getEffectiveAt() { return new Date(effectiveAt.getTime()); }
}
