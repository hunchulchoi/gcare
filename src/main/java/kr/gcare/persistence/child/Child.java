package kr.gcare.persistence.child;

import java.util.Date;
import java.util.UUID;
import javax.persistence.*;

@Entity
@Table(name = "gcare_child", uniqueConstraints = @UniqueConstraint(name = "uk_child_create_request",
    columnNames = {"member_id", "create_request_key"}))
public class Child {
    @Id @Column(name = "child_id", length = 36) private String childId;
    @Column(name = "member_id", nullable = false, length = 255) private String memberId;
    @Column(name = "create_request_key", nullable = false, length = 36) private String createRequestKey;
    @Column(length = 16) private String gender;
    @Column(length = 64) private String relation;
    @Column(name = "birth_year_month", length = 7) private String birthYearMonth;
    @Lob @Column(name = "allergy_enc") private byte[] allergy;
    @Lob @Column(name = "medication_enc") private byte[] medication;
    @Lob @Column(name = "disability_disease_enc") private byte[] disabilityDisease;
    @Lob @Column(name = "notes_enc") private byte[] notes;
    @Column(name = "write_status", nullable = false, length = 16) private String writeStatus;
    @Version @Column(nullable = false) private Long revision;
    @Temporal(TemporalType.TIMESTAMP) @Column(name = "created_at", nullable = false) private Date createdAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name = "updated_at", nullable = false) private Date updatedAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name = "archived_at") private Date archivedAt;

    protected Child() { }
    public Child(String memberId, String createRequestKey) {
        childId = UUID.randomUUID().toString();
        this.memberId = memberId;
        this.createRequestKey = createRequestKey;
        createdAt = new Date();
    }
    public void replace(String gender, String relation, String birthYearMonth, String writeStatus,
            byte[] allergy, byte[] medication, byte[] disabilityDisease, byte[] notes) {
        this.gender = gender; this.relation = relation; this.birthYearMonth = birthYearMonth;
        this.writeStatus = writeStatus;
        this.allergy = copy(allergy); this.medication = copy(medication);
        this.disabilityDisease = copy(disabilityDisease); this.notes = copy(notes);
        updatedAt = new Date();
    }
    public void archive() { archivedAt = new Date(); updatedAt = new Date(archivedAt.getTime()); }
    private byte[] copy(byte[] value) { return value == null ? null : value.clone(); }
    public String getChildId() { return childId; }
    public String getMemberId() { return memberId; }
    public String getGender() { return gender; }
    public String getRelation() { return relation; }
    public String getBirthYearMonth() { return birthYearMonth; }
    public String getWriteStatus() { return writeStatus; }
    public Long getRevision() { return revision; }
    public boolean isArchived() { return archivedAt != null; }
    public boolean hasSensitiveData() { return allergy != null || medication != null || disabilityDisease != null || notes != null; }
    public byte[] getAllergy() { return copy(allergy); }
    public byte[] getMedication() { return copy(medication); }
    public byte[] getDisabilityDisease() { return copy(disabilityDisease); }
    public byte[] getNotes() { return copy(notes); }
    public Date getCreatedAt() { return new Date(createdAt.getTime()); }
    public Date getUpdatedAt() { return new Date(updatedAt.getTime()); }
}
