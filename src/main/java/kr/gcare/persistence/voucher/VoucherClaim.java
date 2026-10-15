package kr.gcare.persistence.voucher;

import java.time.LocalDate;
import java.util.Date;
import javax.persistence.*;

/**
 * Header of one voucher claim submission (ICARE-39). Immutable snapshot of the claimant's eligibility and payout account version
 * at submission time; amounts live on the items. Only the status, the cancellation/decision time and the reject reason change later (cancel, administrator decisions of ICARE-40).
 */
@Entity
@Table(name="gcare_voucher_claim",
    uniqueConstraints=@UniqueConstraint(name="uk_voucher_claim_request",columnNames={"member_id","request_key"}),
    indexes=@Index(name="ix_voucher_claim_member",columnList="member_id,submitted_at"))
public class VoucherClaim {
    public static final String SUBMITTED="SUBMITTED",CANCELLED="CANCELLED",APPROVED="APPROVED",REJECTED="REJECTED",PAID="PAID";
    @Id @Column(name="claim_id",length=36,updatable=false) private String claimId;
    @Column(name="member_id",nullable=false,length=255,updatable=false) private String memberId;
    @Column(name="request_key",nullable=false,length=36,updatable=false) private String requestKey;
    @Column(name="request_fingerprint",nullable=false,length=64,updatable=false) private String requestFingerprint;
    @Column(nullable=false,length=16) private String status;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="submitted_at",nullable=false,updatable=false) private Date submittedAt;
    @Column(name="category_code",nullable=false,length=64,updatable=false) private String categoryCode;
    @Column(name="eligible_valid_from",updatable=false) private LocalDate eligibleValidFrom;
    @Column(name="eligible_valid_to",updatable=false) private LocalDate eligibleValidTo;
    @Column(name="eligible_checked_on",nullable=false,updatable=false) private LocalDate eligibleCheckedOn;
    @Column(name="account_version_id",nullable=false,length=36,updatable=false) private String accountVersionId;
    @Column(name="total_amount",nullable=false,updatable=false) private long totalAmount;
    @Column(name="item_count",nullable=false,updatable=false) private int itemCount;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="cancelled_at") private Date cancelledAt;
    /** Time of the administrator's approval or rejection (ICARE-40). */
    @Temporal(TemporalType.TIMESTAMP) @Column(name="decided_at") private Date decidedAt;
    /** Rejection reason shown to the claimant, encrypted with the sensitive field cipher. */
    @Lob @Column(name="reject_reason_enc") private byte[] rejectReason;
    protected VoucherClaim() { }
    public VoucherClaim(String claimId,String memberId,String requestKey,String requestFingerprint,Date submittedAt,String categoryCode,
            LocalDate validFrom,LocalDate validTo,LocalDate checkedOn,String accountVersionId,long totalAmount,int itemCount) {
        this.claimId=claimId;this.memberId=memberId;this.requestKey=requestKey;this.requestFingerprint=requestFingerprint;status=SUBMITTED;
        this.submittedAt=new Date(submittedAt.getTime());this.categoryCode=categoryCode;eligibleValidFrom=validFrom;eligibleValidTo=validTo;
        eligibleCheckedOn=checkedOn;this.accountVersionId=accountVersionId;this.totalAmount=totalAmount;this.itemCount=itemCount;
    }
    /** Moves the claim to a new state; whether the move is allowed is decided by the status policy in the service. */
    public void changeStatus(String next,Date at){
        status=next;
        if(CANCELLED.equals(next))cancelledAt=new Date(at.getTime());
        if(APPROVED.equals(next)||REJECTED.equals(next))decidedAt=new Date(at.getTime());
    }
    public void protectRejectReason(byte[] value){rejectReason=value==null?null:value.clone();}
    public Date getDecidedAt(){return decidedAt==null?null:new Date(decidedAt.getTime());}
    public byte[] getRejectReason(){return rejectReason==null?null:rejectReason.clone();}
    public String getClaimId(){return claimId;}
    public String getMemberId(){return memberId;}
    public String getRequestKey(){return requestKey;}
    public String getRequestFingerprint(){return requestFingerprint;}
    public String getStatus(){return status;}
    public Date getSubmittedAt(){return new Date(submittedAt.getTime());}
    public String getCategoryCode(){return categoryCode;}
    public LocalDate getEligibleValidFrom(){return eligibleValidFrom;}
    public LocalDate getEligibleValidTo(){return eligibleValidTo;}
    public LocalDate getEligibleCheckedOn(){return eligibleCheckedOn;}
    public String getAccountVersionId(){return accountVersionId;}
    public long getTotalAmount(){return totalAmount;}
    public int getItemCount(){return itemCount;}
    public Date getCancelledAt(){return cancelledAt==null?null:new Date(cancelledAt.getTime());}
}
