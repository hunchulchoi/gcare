package kr.gcare.persistence.voucher;

import java.time.LocalDate;
import java.util.Date;
import javax.persistence.*;

@Entity
@Table(name="gcare_voucher_eligible_user")
public class VoucherEligibleUser {
    public static final String APPROVED="APPROVED";
    public static final String DELETED="DELETED";

    /** Values an event records as "before" a change. */
    public static final class Snapshot {
        public final String categoryCode,status; public final LocalDate validFrom,validTo;
        private Snapshot(VoucherEligibleUser user){categoryCode=user.categoryCode;status=user.eligibilityStatus;validFrom=user.validFrom;validTo=user.validTo;}
    }

    @Id @Column(name="member_id",length=255,updatable=false) private String memberId;
    @Column(name="category_code",nullable=false,length=64) private String categoryCode;
    @Column(name="eligibility_status",nullable=false,length=16) private String eligibilityStatus;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="approved_at",nullable=false) private Date approvedAt;
    @Column(name="valid_from") private LocalDate validFrom;
    @Column(name="valid_to") private LocalDate validTo;
    @Version @Column(nullable=false) private Long revision;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="updated_at",nullable=false) private Date updatedAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="deleted_at") private Date deletedAt;
    protected VoucherEligibleUser() { }
    public VoucherEligibleUser(String memberId,String categoryCode,LocalDate validFrom,LocalDate validTo) {
        this.memberId=memberId;approvedAt=new Date();approve(categoryCode,validFrom,validTo);
    }
    /** Initial approval, or re-approval of a deleted member (the row and its event history are kept). */
    public void approve(String categoryCode,LocalDate validFrom,LocalDate validTo) {
        this.categoryCode=categoryCode;this.validFrom=validFrom;this.validTo=validTo;
        eligibilityStatus=APPROVED;deletedAt=null;updatedAt=new Date();approvedAt=updatedAt;
    }
    public void change(String categoryCode,LocalDate validFrom,LocalDate validTo) {
        this.categoryCode=categoryCode;this.validFrom=validFrom;this.validTo=validTo;updatedAt=new Date();
    }
    public void delete() { eligibilityStatus=DELETED;deletedAt=new Date();updatedAt=new Date(deletedAt.getTime()); }
    public Snapshot snapshot() { return new Snapshot(this); }
    public boolean isDeleted(){return DELETED.equals(eligibilityStatus);}
    /** 개발 가정: inclusive date bounds; a null bound is open-ended. */
    public boolean isEligibleOn(LocalDate at) {
        return !isDeleted()&&(validFrom==null||!at.isBefore(validFrom))&&(validTo==null||!at.isAfter(validTo));
    }
    public String getMemberId(){return memberId;}
    public String getCategoryCode(){return categoryCode;}
    public String getEligibilityStatus(){return eligibilityStatus;}
    public Date getApprovedAt(){return new Date(approvedAt.getTime());}
    public LocalDate getValidFrom(){return validFrom;}
    public LocalDate getValidTo(){return validTo;}
    public Long getRevision(){return revision;}
    public Date getUpdatedAt(){return new Date(updatedAt.getTime());}
    public Date getDeletedAt(){return deletedAt==null?null:new Date(deletedAt.getTime());}
}
