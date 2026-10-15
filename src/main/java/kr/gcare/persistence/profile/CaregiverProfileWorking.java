package kr.gcare.persistence.profile;

import java.util.Date;
import java.util.UUID;
import javax.persistence.*;

@Entity
@Table(name="gcare_profile_working",uniqueConstraints=@UniqueConstraint(name="uk_profile_working_profile",columnNames="profile_id"))
public class CaregiverProfileWorking {
    @Id @Column(name="member_id",length=255) private String memberId;
    @Column(name="profile_id",nullable=false,length=36) private String profileId;
    @Lob @Column(name="payload_enc") private byte[] payload;
    @Version @Column(nullable=false) private Long revision;
    @Column(name="evidence_revision",nullable=false) private long evidenceRevision;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="updated_at",nullable=false) private Date updatedAt;
    protected CaregiverProfileWorking() { }
    public CaregiverProfileWorking(String owner) { memberId=owner;profileId=UUID.randomUUID().toString(); }
    public void replace(byte[] value) { payload=value==null?null:value.clone();updatedAt=new Date(); }
    public void evidenceChanged() { evidenceRevision=Math.addExact(evidenceRevision,1);updatedAt=new Date(); }
    public String getMemberId() { return memberId; }
    public String getProfileId() { return profileId; }
    public byte[] getPayload() { return payload==null?null:payload.clone(); }
    public Long getRevision() { return revision; }
    public Date getUpdatedAt() { return new Date(updatedAt.getTime()); }
}
