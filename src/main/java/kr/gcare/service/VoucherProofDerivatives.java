package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.image.*;
import kr.gcare.persistence.voucher.*;
import kr.gcare.security.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Encrypted display/thumbnail copies of CLEAN bank book images (owner kind VOUCHER_PROOF), same approach as the credential
 * derivatives: created in their own transaction after the CLEAN decision committed, idempotent through the unique key,
 * and retried lazily by the first variant request.
 */
@Service
public class VoucherProofDerivatives {
    static final String KIND="VOUCHER_PROOF";
    private final VoucherAccountRepository proofs;private final ImageDerivativeRepository derivatives;private final ImageDerivativeService images;
    private final SensitiveFieldCipher cipher;private final TransactionTemplate writes,reads;
    public VoucherProofDerivatives(VoucherAccountRepository proofs,ImageDerivativeRepository derivatives,ImageDerivativeService images,SensitiveFieldCipher cipher,PlatformTransactionManager transactions){
        this.proofs=proofs;this.derivatives=derivatives;this.images=images;this.cipher=cipher;
        writes=new TransactionTemplate(transactions);writes.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        reads=new TransactionTemplate(transactions);reads.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);reads.setReadOnly(true);
    }

    /** True when both variants exist afterwards; false when the proof is not a CLEAN decodable image. */
    public boolean ensure(String proofId) {
        if(complete(proofId)) return true;
        try { return Boolean.TRUE.equals(writes.execute(status->create(proofId))); }
        catch(ImageDerivativeService.Failure failure) { return false; }
        catch(RuntimeException failure) {
            if(complete(proofId)) return true;
            throw failure;
        }
    }
    private boolean complete(String id){return Boolean.TRUE.equals(reads.execute(status->derivatives.count(KIND,id)==2));}

    private boolean create(String id) {
        VoucherAccountProof proof=proofs.proof(id);
        if(proof==null||!VoucherAccountProof.CLEAN.equals(proof.getScanStatus())||!isImage(proof.getMediaType())) return false;
        String owner=proof.getMemberId();byte[] clear=null;
        try {
            clear=cipher.decryptBytes(proof.getContent(),id,owner,"voucherProofContent");
            if(clear.length!=proof.getByteSize()||!CredentialService.checksum(clear).equals(proof.getChecksum())) throw new VoucherAccountFailure(503,"VOUCHER_PROOF_INTEGRITY_FAILURE");
            for(ImageDerivativeService.Derivative value:images.derive(clear,proof.getMediaType())) {
                if(derivatives.find(KIND,id,value.variant)==null)
                    derivatives.insert(new ImageDerivative(KIND,id,value.variant,value.mediaType,value.width,value.height,value.bytes.length,
                        CredentialService.checksum(value.bytes),cipher.encryptBytes(value.bytes,id,owner,field(value.variant))));
                Arrays.fill(value.bytes,(byte)0);
            }
            return true;
        } catch(SensitiveDataException failure) { throw new VoucherAccountFailure(503,"VOUCHER_PROOF_INTEGRITY_FAILURE"); }
        finally { if(clear!=null) Arrays.fill(clear,(byte)0); }
    }

    static boolean isImage(String mediaType){return "image/png".equals(mediaType)||"image/jpeg".equals(mediaType);}
    private static String field(String variant){return "voucherProofDerivative"+variant.substring(0,1)+variant.substring(1).toLowerCase(Locale.ROOT);}

    /** Decrypted derivative for an already authorized request, or null. The caller clears the body. */
    public Stored read(String proofId,String owner,String variant) {
        ImageDerivative row=reads.execute(status->derivatives.find(KIND,proofId,variant));
        if(row==null) return null;
        byte[] clear=null;
        try {
            clear=cipher.decryptBytes(row.getContent(),proofId,owner,field(variant));
            if(clear.length!=row.getByteSize()||!CredentialService.checksum(clear).equals(row.getChecksum())) throw new VoucherAccountFailure(503,"VOUCHER_PROOF_INTEGRITY_FAILURE");
            Stored result=new Stored(row.getMediaType(),clear);clear=null;return result;
        } catch(SensitiveDataException failure) { throw new VoucherAccountFailure(503,"VOUCHER_PROOF_INTEGRITY_FAILURE"); }
        finally { if(clear!=null) Arrays.fill(clear,(byte)0); }
    }
    public static final class Stored {
        public final String mediaType;public final byte[] body;
        Stored(String mediaType,byte[] body){this.mediaType=mediaType;this.body=body;}
    }
}
