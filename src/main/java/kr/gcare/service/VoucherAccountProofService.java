package kr.gcare.service;

import java.util.*;
import java.util.concurrent.Semaphore;
import kr.gcare.persistence.voucher.*;
import kr.gcare.security.*;
import kr.gcare.support.BoundedMultipart;
import org.springframework.core.env.Environment;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/**
 * Bank book copy of a voucher account version (ICARE-38). Upload validation is the credential upload validation
 * (CredentialFileValidation, same gcare.credential.* limits). The file is stored encrypted as QUARANTINED; a ClamAV inspection of the
 * owner decides CLEAN or REJECTED, and only CLEAN content is released to the owner or an administrator.
 * 개발 가정: one synchronous inspection per proof without an attempt history table; the scanner connection settings are the credential ones.
 */
@Service
public class VoucherAccountProofService {
    private static final String UUID_PATTERN="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private final VoucherAccountRepository repository;private final VoucherAccountService accounts;private final VoucherAccountProofs summaries;
    private final VoucherProofDerivatives derivatives;private final CredentialFileValidation files;private final SensitiveFieldCipher cipher;
    private final ClamavScanner scanner;private final AccessPolicy access;private final Environment environment;
    private final TransactionTemplate reads,writes;private final Semaphore capacity=new Semaphore(1);

    public VoucherAccountProofService(VoucherAccountRepository repository,VoucherAccountService accounts,VoucherAccountProofs summaries,VoucherProofDerivatives derivatives,
            CredentialFileValidation files,SensitiveFieldCipher cipher,ClamavScanner scanner,AccessPolicy access,Environment environment,PlatformTransactionManager transactions) {
        this.repository=repository;this.accounts=accounts;this.summaries=summaries;this.derivatives=derivatives;this.files=files;this.cipher=cipher;this.scanner=scanner;
        this.access=access;this.environment=environment;
        reads=new TransactionTemplate(transactions);reads.setReadOnly(true);writes=new TransactionTemplate(transactions);
    }

    @Transactional
    public Map<String,Object> upload(Authentication auth,MultipartFile file) {
        String owner=accounts.gate(auth);
        if(!"JPA_BLOB".equals(environment.getProperty("gcare.credential.storage-mode"))) throw new VoucherAccountFailure(503,"VOUCHER_PROOF_STORAGE_POLICY_UNAVAILABLE");
        long max=files.maxBytes();
        if(file==null||file.getSize()==0) throw new CredentialFailure(400,"EMPTY_CREDENTIAL_FILE");
        if(file.getSize()>max) throw new CredentialFailure(413,"CREDENTIAL_FILE_TOO_LARGE");
        VoucherAccount account=repository.find(owner,true);
        if(account==null) throw new VoucherAccountFailure(409,"VOUCHER_ACCOUNT_REQUIRED");
        byte[] clear=null;
        try {
            clear=read(file,max);
            String name=file.getOriginalFilename(),mime=files.validate(name,file.getContentType(),clear),hash=CredentialService.checksum(clear);
            VoucherAccountProof latest=repository.latestProof(account.getCurrentVersionId());
            if(latest!=null&&latest.getChecksum().equals(hash)) return summaries.view(latest);
            String id=UUID.randomUUID().toString();
            int number=latest==null?1:latest.getProofNo()+1;
            VoucherAccountProof proof=new VoucherAccountProof(id,account.getCurrentVersionId(),owner,number,cipher.encrypt(name,id,owner,"voucherProofFilename"),
                cipher.encryptBytes(clear,id,owner,"voucherProofContent"),hash,mime,clear.length);
            repository.insert(proof);repository.flush();
            return summaries.view(proof);
        } finally { if(clear!=null) Arrays.fill(clear,(byte)0); }
    }

    public Map<String,Object> inspect(Authentication auth,String id) {
        if(!capacity.tryAcquire()) throw new CredentialFailure(429,"CREDENTIAL_SCANNER_BUSY");
        byte[] clear=null;
        try {
            Loaded loaded=reads.execute(status->load(auth,id));
            clear=loaded.clear;
            if(clear==null) return loaded.view;
            boolean malware=scanner.scan(clear)==ClamavScanner.Outcome.MALWARE_FOUND;
            Map<String,Object> view=writes.execute(status->{
                VoucherAccountProof proof=repository.proof(id);
                if(proof==null||!proof.getRevision().equals(loaded.revision)) throw new VoucherAccountFailure(409,"VOUCHER_PROOF_REVISION_CONFLICT");
                proof.decide(malware);repository.flush();
                return summaries.view(proof);
            });
            if("CLEAN".equals(view.get("scanStatus"))) { try { derivatives.ensure(id); } catch(RuntimeException ignored) { } }
            return view;
        } finally {
            if(clear!=null) Arrays.fill(clear,(byte)0);
            capacity.release();
        }
    }

    private Loaded load(Authentication auth,String id) {
        VoucherAccountProof proof=ownProof(accounts.gate(auth),id);
        if(VoucherAccountProof.CLEAN.equals(proof.getScanStatus())) return new Loaded(summaries.view(proof),null,null);
        if(VoucherAccountProof.REJECTED.equals(proof.getScanStatus())) throw new VoucherAccountFailure(409,"VOUCHER_PROOF_INSPECTION_CLOSED");
        byte[] clear=null;
        try {
            clear=decrypt(proof);
            files.validate(cipher.decrypt(proof.getFilename(),id,proof.getMemberId(),"voucherProofFilename"),proof.getMediaType(),clear);
            Loaded result=new Loaded(null,clear,proof.getRevision());clear=null;return result;
        } finally { if(clear!=null) Arrays.fill(clear,(byte)0); }
    }

    @Transactional(readOnly=true)
    public Content own(Authentication auth,String id,String variant) {
        String wanted=variant(variant);
        return open(ownProof(accounts.gate(auth),id),wanted);
    }

    @Transactional(readOnly=true)
    public Content adminContent(Authentication auth,String memberId,String id,String variant) {
        String wanted=variant(variant);
        if(!access.hasRole(auth,"ADMIN")) throw new VoucherAccountFailure(403,"ACCESS_DENIED");
        VoucherAccountProof proof=id!=null&&id.matches(UUID_PATTERN)?repository.proof(id):null;
        if(proof==null||!proof.getMemberId().equals(memberId)) throw new VoucherAccountFailure(404,"VOUCHER_PROOF_NOT_FOUND");
        return open(proof,wanted);
    }

    private VoucherAccountProof ownProof(String owner,String id) {
        if(id==null||!id.matches(UUID_PATTERN)) throw new VoucherAccountFailure(400,"INVALID_VOUCHER_PROOF_IDENTIFIER");
        VoucherAccountProof proof=repository.proof(id);
        if(proof==null||!proof.getMemberId().equals(owner)) throw new VoucherAccountFailure(404,"VOUCHER_PROOF_NOT_FOUND");
        return proof;
    }

    private static String variant(String value) {
        if(value==null||value.isEmpty()) return null;
        if("thumbnail".equals(value)) return ImageDerivativeService.THUMBNAIL;
        if("display".equals(value)) return ImageDerivativeService.DISPLAY;
        throw new VoucherAccountFailure(400,"INVALID_VOUCHER_PROOF_VARIANT");
    }

    private Content open(VoucherAccountProof proof,String variant) {
        if(!VoucherAccountProof.CLEAN.equals(proof.getScanStatus()))
            throw new VoucherAccountFailure(423,VoucherAccountProof.REJECTED.equals(proof.getScanStatus())?"VOUCHER_PROOF_REJECTED":"VOUCHER_PROOF_QUARANTINED");
        String id=proof.getProofId(),owner=proof.getMemberId();
        if(variant!=null) {
            if(!VoucherProofDerivatives.isImage(proof.getMediaType())) throw new VoucherAccountFailure(404,"VOUCHER_PROOF_DERIVATIVE_NOT_APPLICABLE");
            if(!derivatives.ensure(id)) throw new VoucherAccountFailure(404,"VOUCHER_PROOF_DERIVATIVE_UNAVAILABLE");
            VoucherProofDerivatives.Stored stored=derivatives.read(id,owner,variant);
            if(stored==null) throw new VoucherAccountFailure(404,"VOUCHER_PROOF_DERIVATIVE_UNAVAILABLE");
            return new Content(stored.mediaType,"bank-book-"+variant.toLowerCase(Locale.ROOT)+("image/png".equals(stored.mediaType)?".png":".jpg"),stored.body);
        }
        byte[] clear=decrypt(proof);
        String extension="application/pdf".equals(proof.getMediaType())?".pdf":"image/png".equals(proof.getMediaType())?".png":".jpg";
        return new Content(proof.getMediaType(),"bank-book"+extension,clear);
    }

    private byte[] decrypt(VoucherAccountProof proof) {
        byte[] clear=null;
        try {
            clear=cipher.decryptBytes(proof.getContent(),proof.getProofId(),proof.getMemberId(),"voucherProofContent");
            if(clear.length!=proof.getByteSize()||!CredentialService.checksum(clear).equals(proof.getChecksum())) throw new VoucherAccountFailure(503,"VOUCHER_PROOF_INTEGRITY_FAILURE");
            byte[] result=clear;clear=null;return result;
        } catch(SensitiveDataException failure) { throw new VoucherAccountFailure(503,"VOUCHER_PROOF_INTEGRITY_FAILURE"); }
        finally { if(clear!=null) Arrays.fill(clear,(byte)0); }
    }

    private byte[] read(MultipartFile file,long max) {
        try { return BoundedMultipart.read(file,max); }
        catch(BoundedMultipart.TooLarge failure) { throw new CredentialFailure(413,"CREDENTIAL_FILE_TOO_LARGE"); }
        catch(BoundedMultipart.Unavailable failure) { throw new CredentialFailure(503,"CREDENTIAL_READ_UNAVAILABLE"); }
    }

    private static final class Loaded {
        final Map<String,Object> view;final byte[] clear;final Long revision;
        Loaded(Map<String,Object> view,byte[] clear,Long revision){this.view=view;this.clear=clear;this.revision=revision;}
    }

    /** The caller writes the body and then calls {@link #clear()}. */
    public static final class Content {
        public final String mediaType,filename;private final byte[] body;
        private Content(String mediaType,String filename,byte[] body){this.mediaType=mediaType;this.filename=filename;this.body=body;}
        public byte[] body(){return body;}
        public void clear(){Arrays.fill(body,(byte)0);}
    }
}
