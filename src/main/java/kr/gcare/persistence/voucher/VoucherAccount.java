package kr.gcare.persistence.voucher;

import java.util.Date;
import javax.persistence.*;

/** Pointer to the member's current voucher payout account version. Versions are append-only; only this pointer moves. */
@Entity
@Table(name="gcare_voucher_account")
public class VoucherAccount {
    @Id @Column(name="member_id",length=255,updatable=false) private String memberId;
    @Column(name="current_version_id",nullable=false,length=36) private String currentVersionId;
    @Version @Column(nullable=false) private Long revision;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="updated_at",nullable=false) private Date updatedAt;
    protected VoucherAccount() { }
    public VoucherAccount(String memberId,String versionId){this.memberId=memberId;currentVersionId=versionId;updatedAt=new Date();}
    public void point(String versionId){currentVersionId=versionId;updatedAt=new Date();}
    public String getMemberId(){return memberId;}
    public String getCurrentVersionId(){return currentVersionId;}
    public Long getRevision(){return revision;}
    public Date getUpdatedAt(){return new Date(updatedAt.getTime());}
}
