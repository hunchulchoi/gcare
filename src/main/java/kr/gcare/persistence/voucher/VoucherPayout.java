package kr.gcare.persistence.voucher;

import java.time.LocalDate;
import java.util.Date;
import javax.persistence.*;

/**
 * One payout record of a voucher claim (ICARE-41). Append-only: every column is immutable and a correction is a new row with the next
 * sequence number that supersedes the previous one; the row with the highest sequence number is the effective record. The unique keys
 * (claim, sequence) and (claim, request key) are the database guard against two rows for the same step and against a repeated request.
 * Records what the administrator reports; nothing is sent to a bank.
 */
@Entity
@Table(name="gcare_voucher_payout",
    uniqueConstraints={@UniqueConstraint(name="uk_voucher_payout_sequence",columnNames={"claim_id","sequence_no"}),
        @UniqueConstraint(name="uk_voucher_payout_request",columnNames={"claim_id","request_key"})})
public class VoucherPayout {
    @Id @Column(name="payout_id",length=36,updatable=false) private String payoutId;
    @Column(name="claim_id",nullable=false,length=36,updatable=false) private String claimId;
    @Column(name="sequence_no",nullable=false,updatable=false) private int sequenceNo;
    @Column(name="paid_on",nullable=false,updatable=false) private LocalDate paidOn;
    @Column(nullable=false,updatable=false) private long amount;
    @Column(name="transfer_reference",length=64,updatable=false) private String transferReference;
    /** Why the amount differs from the claim total; encrypted. Null when the amount equals the total. */
    @Lob @Column(name="difference_reason_enc",updatable=false) private byte[] differenceReason;
    @Column(name="request_key",nullable=false,length=36,updatable=false) private String requestKey;
    @Column(name="request_fingerprint",nullable=false,length=64,updatable=false) private String requestFingerprint;
    @Column(name="actor_member_id",nullable=false,length=255,updatable=false) private String actorMemberId;
    @Column(name="supersedes_payout_id",length=36,updatable=false) private String supersedesPayoutId;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false,updatable=false) private Date createdAt;
    protected VoucherPayout() { }
    public VoucherPayout(String payoutId,String claimId,int sequenceNo,LocalDate paidOn,long amount,String transferReference,byte[] differenceReason,
            String requestKey,String requestFingerprint,String actorMemberId,String supersedesPayoutId) {
        this.payoutId=payoutId;this.claimId=claimId;this.sequenceNo=sequenceNo;this.paidOn=paidOn;this.amount=amount;this.transferReference=transferReference;
        this.differenceReason=differenceReason==null?null:differenceReason.clone();this.requestKey=requestKey;this.requestFingerprint=requestFingerprint;
        this.actorMemberId=actorMemberId;this.supersedesPayoutId=supersedesPayoutId;createdAt=new Date();
    }
    public String getPayoutId(){return payoutId;}
    public String getClaimId(){return claimId;}
    public int getSequenceNo(){return sequenceNo;}
    public LocalDate getPaidOn(){return paidOn;}
    public long getAmount(){return amount;}
    public String getTransferReference(){return transferReference;}
    public byte[] getDifferenceReason(){return differenceReason==null?null:differenceReason.clone();}
    public String getRequestKey(){return requestKey;}
    public String getRequestFingerprint(){return requestFingerprint;}
    public String getActorMemberId(){return actorMemberId;}
    public String getSupersedesPayoutId(){return supersedesPayoutId;}
    public Date getCreatedAt(){return new Date(createdAt.getTime());}
}
