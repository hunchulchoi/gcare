package kr.gcare.persistence.account;

import javax.persistence.EntityManager;
import javax.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

@Repository
public class LocalAccountRepository {
    @PersistenceContext private EntityManager entityManager;

    public LocalAccount find(String loginId) {
        return entityManager.find(LocalAccount.class, loginId);
    }
}
