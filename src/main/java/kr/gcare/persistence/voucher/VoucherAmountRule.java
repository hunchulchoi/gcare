package kr.gcare.persistence.voucher;

import java.util.Date;
import java.util.UUID;
import javax.persistence.*;

@Entity
@Table(name="gcare_voucher_amount_rule",uniqueConstraints=@UniqueConstraint(name="uk_voucher_amount_rule_version",columnNames={"category_code","amount_version"}))
public class VoucherAmountRule {
    @Id @Column(name="amount_rule_id",length=36,updatable=false) private String amountRuleId;
    @Column(name="category_code",nullable=false,length=64,updatable=false) private String categoryCode;
    @Column(name="amount_version",nullable=false,updatable=false) private int amountVersion;
    @Column(nullable=false,updatable=false) private long amount;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false,updatable=false) private Date createdAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="archived_at") private Date archivedAt;
    protected VoucherAmountRule() { }
    public VoucherAmountRule(String categoryCode,int amountVersion,long amount) {
        amountRuleId=UUID.randomUUID().toString();
        this.categoryCode=categoryCode;
        this.amountVersion=amountVersion;
        this.amount=amount;
        createdAt=new Date();
    }
    public void archive() { if(archivedAt==null) archivedAt=new Date(); }
    public String getAmountRuleId(){return amountRuleId;}
    public String getCategoryCode(){return categoryCode;}
    public int getAmountVersion(){return amountVersion;}
    public long getAmount(){return amount;}
    public Date getCreatedAt(){return new Date(createdAt.getTime());}
    public Date getArchivedAt(){return archivedAt==null?null:new Date(archivedAt.getTime());}
    public boolean isActive(){return archivedAt==null;}
    public String getStatus(){return archivedAt!=null?"ARCHIVED":"STORED";}
}
