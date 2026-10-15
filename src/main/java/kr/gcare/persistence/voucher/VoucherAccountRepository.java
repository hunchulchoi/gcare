package kr.gcare.persistence.voucher;

import java.util.List;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

@Repository
public class VoucherAccountRepository {
    @PersistenceContext private EntityManager entityManager;
    public VoucherAccount find(String memberId,boolean lock){
        return entityManager.find(VoucherAccount.class,memberId,lock?LockModeType.PESSIMISTIC_WRITE:LockModeType.NONE);
    }
    public VoucherAccountVersion version(String versionId){return entityManager.find(VoucherAccountVersion.class,versionId);}
    public int nextVersionNo(String memberId){
        Integer max=entityManager.createQuery("select max(v.versionNo) from VoucherAccountVersion v where v.memberId=:member",Integer.class)
            .setParameter("member",memberId).getSingleResult();
        return max==null?1:max+1;
    }
    public VoucherAccountProof proof(String proofId){return entityManager.find(VoucherAccountProof.class,proofId);}
    public VoucherAccountProof latestProof(String versionId){
        List<VoucherAccountProof> rows=entityManager.createQuery("select p from VoucherAccountProof p where p.versionId=:version order by p.proofNo desc",VoucherAccountProof.class)
            .setParameter("version",versionId).setMaxResults(1).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    public void insert(VoucherAccountProof proof){entityManager.persist(proof);}
    public void insert(VoucherAccount account){entityManager.persist(account);}
    public void insert(VoucherAccountVersion version){entityManager.persist(version);}
    public void flush(){entityManager.flush();}
}
