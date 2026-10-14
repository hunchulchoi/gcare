package kr.gcare.persistence.voucher;

import java.util.Date;
import javax.persistence.*;

@Entity
@Table(name="gcare_voucher_eligible_user")
public class VoucherEligibleUser {
    @Id @Column(name="member_id",length=255,updatable=false) private String memberId;
    @Column(name="category_code",nullable=false,length=64,updatable=false) private String categoryCode;
    @Column(name="eligibility_status",nullable=false,length=16,updatable=false) private String eligibilityStatus;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="approved_at",nullable=false,updatable=false) private Date approvedAt;
    protected VoucherEligibleUser() { }
    public VoucherEligibleUser(String memberId,String categoryCode) {
        this.memberId=memberId;this.categoryCode=categoryCode;eligibilityStatus="APPROVED";approvedAt=new Date();
    }
    public String getMemberId(){return memberId;}
    public String getCategoryCode(){return categoryCode;}
    public String getEligibilityStatus(){return eligibilityStatus;}
    public Date getApprovedAt(){return new Date(approvedAt.getTime());}
}
