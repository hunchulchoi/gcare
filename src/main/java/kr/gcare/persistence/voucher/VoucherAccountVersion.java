package kr.gcare.persistence.voucher;

import java.util.Date;
import javax.persistence.*;

/** Immutable account version. Account number and holder name are stored only as SensitiveFieldCipher packets. */
@Entity
@Table(name="gcare_voucher_account_version",uniqueConstraints=@UniqueConstraint(name="uk_voucher_account_version_no",columnNames={"member_id","version_no"}))
public class VoucherAccountVersion {
    @Id @Column(name="version_id",length=36,updatable=false) private String versionId;
    @Column(name="member_id",nullable=false,length=255,updatable=false) private String memberId;
    @Column(name="version_no",nullable=false,updatable=false) private int versionNo;
    @Column(name="bank_code",nullable=false,length=8,updatable=false) private String bankCode;
    @Lob @Column(name="account_number_enc",nullable=false,updatable=false) private byte[] accountNumber;
    @Lob @Column(name="holder_name_enc",nullable=false,updatable=false) private byte[] holderName;
    @Column(name="consent_doc_version",nullable=false,updatable=false) private int consentDocVersion;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false,updatable=false) private Date createdAt;
    protected VoucherAccountVersion() { }
    public VoucherAccountVersion(String versionId,String memberId,int versionNo,String bankCode,byte[] accountNumber,byte[] holderName,int consentDocVersion){
        this.versionId=versionId;this.memberId=memberId;this.versionNo=versionNo;this.bankCode=bankCode;this.accountNumber=accountNumber.clone();this.holderName=holderName.clone();
        this.consentDocVersion=consentDocVersion;createdAt=new Date();
    }
    public String getVersionId(){return versionId;}
    public String getMemberId(){return memberId;}
    public int getVersionNo(){return versionNo;}
    public String getBankCode(){return bankCode;}
    public byte[] getAccountNumber(){return accountNumber.clone();}
    public byte[] getHolderName(){return holderName.clone();}
    public int getConsentDocVersion(){return consentDocVersion;}
    public Date getCreatedAt(){return new Date(createdAt.getTime());}
}
