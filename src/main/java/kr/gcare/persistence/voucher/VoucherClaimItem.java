package kr.gcare.persistence.voucher;

import javax.persistence.*;

/**
 * One claimed usage (ICARE-39). Items are history: a usage can appear in several claims after cancellations, but once per claim. The guard
 * against two active claims of one usage is {@link VoucherClaimUsageLock}. Amount, rule version and care period are snapshots and never change.
 */
@Entity
@Table(name="gcare_voucher_claim_item",
    uniqueConstraints=@UniqueConstraint(name="uk_voucher_claim_item_usage",columnNames={"claim_id","match_request_id"}),
    indexes={@Index(name="ix_voucher_claim_item_claim",columnList="claim_id"),@Index(name="ix_voucher_claim_item_usage",columnList="match_request_id")})
public class VoucherClaimItem {
    @Id @Column(name="claim_item_id",length=36,updatable=false) private String claimItemId;
    @Column(name="claim_id",nullable=false,length=36,updatable=false) private String claimId;
    @Column(name="match_request_id",nullable=false,length=36,updatable=false) private String matchRequestId;
    @Column(name="caregiver_id",nullable=false,length=255,updatable=false) private String caregiverId;
    @Column(name="care_start_at",nullable=false,updatable=false) private long careStartAt;
    @Column(name="care_end_at",nullable=false,updatable=false) private long careEndAt;
    @Column(name="category_code",nullable=false,length=64,updatable=false) private String categoryCode;
    @Column(name="amount_rule_id",nullable=false,length=36,updatable=false) private String amountRuleId;
    @Column(name="amount_version",nullable=false,updatable=false) private int amountVersion;
    @Column(name="line_amount",nullable=false,updatable=false) private long lineAmount;
    protected VoucherClaimItem() { }
    public VoucherClaimItem(String claimItemId,String claimId,String matchRequestId,String caregiverId,long careStartAt,long careEndAt,
            String categoryCode,String amountRuleId,int amountVersion,long lineAmount) {
        this.claimItemId=claimItemId;this.claimId=claimId;this.matchRequestId=matchRequestId;this.caregiverId=caregiverId;this.careStartAt=careStartAt;
        this.careEndAt=careEndAt;this.categoryCode=categoryCode;this.amountRuleId=amountRuleId;this.amountVersion=amountVersion;this.lineAmount=lineAmount;
    }
    public String getClaimItemId(){return claimItemId;}
    public String getClaimId(){return claimId;}
    public String getMatchRequestId(){return matchRequestId;}
    public String getCaregiverId(){return caregiverId;}
    public long getCareStartAt(){return careStartAt;}
    public long getCareEndAt(){return careEndAt;}
    public String getCategoryCode(){return categoryCode;}
    public String getAmountRuleId(){return amountRuleId;}
    public int getAmountVersion(){return amountVersion;}
    public long getLineAmount(){return lineAmount;}
}
