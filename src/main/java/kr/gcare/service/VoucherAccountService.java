package kr.gcare.service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import kr.gcare.persistence.voucher.*;
import kr.gcare.security.*;
import org.springframework.core.env.Environment;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Voucher payout account of an eligible USER (ICARE-38). Every change appends a version and moves the current pointer.
 * 개발 가정 (no agreed policy yet): the bank code is a 2-8 character alphanumeric free-text code (no official list),
 * the account number is 8-20 digits (hyphens and spaces accepted and removed), the account number and holder name are masked
 * everywhere (last 4 digits visible; holder name keeps first and last character), and eligibility is judged on the Asia/Seoul date.
 * The full account number is never returned by this service; payout export (later issue) decides its own disclosure.
 */
@Service
@Transactional(readOnly=true)
public class VoucherAccountService {
    static final String CONSENT_PROPERTY="gcare.consent.voucher-account-item-code";
    static final ZoneId ZONE=ZoneId.of("Asia/Seoul");
    private static final String ACCOUNT_FIELD="voucherAccountNumber",HOLDER_FIELD="voucherHolderName";
    private final VoucherAccountRepository repository;private final VoucherEligibleUserService eligible;private final ConsentService consents;
    private final AccessPolicy access;private final SensitiveFieldCipher cipher;private final Environment environment;
    private final VoucherAccountProofs proofs;

    public VoucherAccountService(VoucherAccountRepository repository,VoucherEligibleUserService eligible,ConsentService consents,AccessPolicy access,
            SensitiveFieldCipher cipher,Environment environment,VoucherAccountProofs proofs) {
        this.repository=repository;this.eligible=eligible;this.consents=consents;this.access=access;this.cipher=cipher;this.environment=environment;this.proofs=proofs;
    }

    public Map<String,Object> own(Authentication auth) {
        String owner=gate(auth);
        return view(owner,repository.find(owner,false));
    }

    public Map<String,Object> adminDetail(Authentication auth,String memberId) {
        if(!access.hasRole(auth,"ADMIN")) throw new VoucherAccountFailure(403,"ACCESS_DENIED");
        if(memberId==null||!memberId.matches("[A-Za-z0-9][A-Za-z0-9._@:-]{0,254}")) throw new VoucherAccountFailure(400,"INVALID_VOUCHER_ACCOUNT_MEMBER_ID");
        VoucherAccount account=repository.find(memberId,false);
        if(account==null) throw new VoucherAccountFailure(404,"VOUCHER_ACCOUNT_NOT_FOUND");
        return view(memberId,account);
    }

    /** Id of the member's current account version, or null. ICARE-39 snapshots this version when a claim is submitted. */
    public String currentVersionId(String memberId) {
        VoucherAccount account=memberId==null?null:repository.find(memberId,false);
        return account==null?null:account.getCurrentVersionId();
    }

    @Transactional
    public Map<String,Object> save(Authentication auth,VoucherAccountInput input) {
        String owner=gate(auth);
        if(input==null||input.expectedRevision==null||input.expectedRevision<-1) throw new VoucherAccountFailure(400,"INVALID_VOUCHER_ACCOUNT_REQUEST");
        String bank=bankCode(input.bankCode),number=accountNumber(input.accountNumber),holder=holderName(input.holderName);
        VoucherAccount current=repository.find(owner,true);
        long actual=current==null?-1L:current.getRevision(),expected=input.expectedRevision;
        if(current!=null) {
            VoucherAccountVersion version=repository.version(current.getCurrentVersionId());
            boolean same=version.getBankCode().equals(bank)&&number.equals(cipher.decrypt(version.getAccountNumber(),version.getVersionId(),owner,ACCOUNT_FIELD))
                &&holder.equals(cipher.decrypt(version.getHolderName(),version.getVersionId(),owner,HOLDER_FIELD));
            if(same&&(expected==actual||expected==actual-1)) return view(owner,current);
        }
        if(expected!=actual) throw new VoucherAccountFailure(409,"VOUCHER_ACCOUNT_REVISION_CONFLICT");
        String id=UUID.randomUUID().toString();
        repository.insert(new VoucherAccountVersion(id,owner,repository.nextVersionNo(owner),bank,cipher.encrypt(number,id,owner,ACCOUNT_FIELD),
            cipher.encrypt(holder,id,owner,HOLDER_FIELD),accountConsentVersion(auth)));
        if(current==null){current=new VoucherAccount(owner,id);repository.insert(current);}
        else current.point(id);
        repository.flush();
        return view(owner,current);
    }

    /** Role, eligibility, then consent. Returns the member id. Also used by proof handling. */
    public String gate(Authentication auth) {
        if(!access.hasRole(auth,"USER")) throw new VoucherAccountFailure(403,"ACCESS_DENIED");
        String owner=((MemberPrincipal)auth.getPrincipal()).getMemberId();
        if(owner.length()>255) throw new VoucherAccountFailure(400,"INVALID_MEMBER_ID");
        if(!eligible.isEligible(owner,LocalDate.now(ZONE))) throw new VoucherAccountFailure(403,"VOUCHER_ACCOUNT_NOT_ELIGIBLE");
        consents.requireRequiredConsents(auth);
        accountConsentVersion(auth);
        return owner;
    }

    /** Fails unless the member's voucher-account collection consent is currently agreed (not withdrawn). Used again when a claim is submitted. */
    public void requireAccountConsent(Authentication auth){accountConsentVersion(auth);}

    private int accountConsentVersion(Authentication auth) {
        String code=environment.getProperty(CONSENT_PROPERTY);
        if(code==null||!code.matches("[A-Za-z0-9_-]{1,64}")) throw new VoucherAccountFailure(503,"VOUCHER_ACCOUNT_CONSENT_POLICY_UNAVAILABLE");
        Map<String,Object> consent;
        try { consent=consents.ownConsent(auth,code); }
        catch(ConsentFailure failure) {
            if(failure.getStatus()==404) throw new VoucherAccountFailure(503,"VOUCHER_ACCOUNT_CONSENT_POLICY_UNAVAILABLE");
            throw failure;
        }
        if(!Boolean.TRUE.equals(consent.get("satisfied"))) throw new VoucherAccountFailure(403,"VOUCHER_ACCOUNT_CONSENT_REQUIRED");
        return ((Number)consent.get("documentVersion")).intValue();
    }

    private Map<String,Object> view(String owner,VoucherAccount account) {
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("revision",account==null?-1L:account.getRevision());
        if(account==null){result.put("account",null);return result;}
        VoucherAccountVersion version=repository.version(account.getCurrentVersionId());
        String id=version.getVersionId();
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("versionNo",version.getVersionNo());
        value.put("bankCode",version.getBankCode());
        value.put("maskedAccountNumber",maskAccount(cipher.decrypt(version.getAccountNumber(),id,owner,ACCOUNT_FIELD)));
        value.put("maskedHolderName",maskName(cipher.decrypt(version.getHolderName(),id,owner,HOLDER_FIELD)));
        value.put("consentDocVersion",version.getConsentDocVersion());
        value.put("updatedAt",account.getUpdatedAt().getTime());
        Map<String,Object> proof=proofs.latest(id);
        value.put("proof",proof);
        value.put("proofReady",proof!=null&&"CLEAN".equals(proof.get("scanStatus")));
        result.put("account",value);
        return result;
    }

    static String maskAccount(String number) {
        int keep=Math.min(4,number.length());
        StringBuilder masked=new StringBuilder();
        for(int i=0;i<number.length()-keep;i++) masked.append('*');
        return masked.append(number.substring(number.length()-keep)).toString();
    }

    static String maskName(String name) {
        int[] points=name.codePoints().toArray();
        if(points.length<=1) return "*";
        StringBuilder masked=new StringBuilder().appendCodePoint(points[0]);
        for(int i=1;i<points.length-1;i++) masked.append('*');
        return points.length==2?masked.append('*').toString():masked.appendCodePoint(points[points.length-1]).toString();
    }

    private String bankCode(String value) {
        String code=value==null?"":value.trim();
        if(!code.matches("[A-Za-z0-9]{2,8}")) throw new VoucherAccountFailure(400,"INVALID_VOUCHER_BANK_CODE");
        return code;
    }

    private String accountNumber(String value) {
        String number=value==null?"":value.replaceAll("[\\s-]","");
        if(!number.matches("[0-9]{8,20}")) throw new VoucherAccountFailure(400,"INVALID_VOUCHER_ACCOUNT_NUMBER");
        return number;
    }

    private String holderName(String value) {
        String name=value==null?"":value.trim();
        if(!name.matches("[\\p{L}\\p{M}][\\p{L}\\p{M} .'·-]{0,49}")) throw new VoucherAccountFailure(400,"INVALID_VOUCHER_HOLDER_NAME");
        return name;
    }
}
