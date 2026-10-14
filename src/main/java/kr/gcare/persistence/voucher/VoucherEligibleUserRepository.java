package kr.gcare.persistence.voucher;

import javax.persistence.*;
import org.springframework.stereotype.Repository;

@Repository
public class VoucherEligibleUserRepository {
    @PersistenceContext private EntityManager entityManager;
    public VoucherEligibleUser find(String memberId,boolean lock) {
        return entityManager.find(VoucherEligibleUser.class,memberId,lock?LockModeType.PESSIMISTIC_WRITE:LockModeType.NONE);
    }
    public void insert(VoucherEligibleUser user){entityManager.persist(user);}
    public void event(VoucherEligibleUserEvent event){entityManager.persist(event);}
    public void flush(){entityManager.flush();}
}
