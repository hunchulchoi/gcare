package kr.gcare.persistence.voucher;

import java.util.Date;
import javax.persistence.*;

/**
 * Marks a usage as held by one active claim (ICARE-39). The primary key match_request_id is the database guard against two active claims of
 * the same usage, independent of the DB product. The row is inserted in the submit transaction and deleted when the claim is cancelled, so
 * a cancelled usage can be claimed again while the claim items keep the full history.
 */
@Entity
@Table(name="gcare_voucher_claim_usage_lock", indexes=@Index(name="ix_voucher_usage_lock_claim",columnList="claim_id"))
public class VoucherClaimUsageLock {
    @Id @Column(name="match_request_id",length=36,updatable=false) private String matchRequestId;
    @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="claim_id",nullable=false,updatable=false) private VoucherClaim claim;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="locked_at",nullable=false,updatable=false) private Date lockedAt;
    protected VoucherClaimUsageLock() { }
    public VoucherClaimUsageLock(String matchRequestId,VoucherClaim claim,Date lockedAt) {
        this.matchRequestId=matchRequestId;this.claim=claim;this.lockedAt=new Date(lockedAt.getTime());
    }
    public String getMatchRequestId(){return matchRequestId;}
    public Date getLockedAt(){return new Date(lockedAt.getTime());}
}
