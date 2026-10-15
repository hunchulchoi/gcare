package kr.gcare.persistence.account;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import javax.persistence.EntityManager;
import javax.persistence.PersistenceContext;
import kr.gcare.security.MemberRole;
import org.springframework.stereotype.Repository;

@Repository
public class LocalAccountRepository {
    @PersistenceContext private EntityManager entityManager;

    public LocalAccount find(String loginId) {
        return entityManager.find(LocalAccount.class, loginId);
    }

    /** Read-only lookup by member ID; member IDs are unique per account. */
    public List<LocalAccount> findByMemberIds(Collection<String> memberIds) {
        if (memberIds.isEmpty()) return Collections.emptyList();
        return entityManager.createQuery("select a from LocalAccount a where a.memberId in :ids", LocalAccount.class)
            .setParameter("ids", memberIds).getResultList();
    }

    /** Accounts with the role whose display name contains {@code query} or whose member ID starts with it (literal text). */
    public List<LocalAccount> search(MemberRole role, String query) {
        String text = escape(query);
        return entityManager.createQuery("select a from LocalAccount a where :role member of a.roles and "
            + "(lower(a.displayName) like :name escape '!' or lower(a.memberId) like :id escape '!') order by a.memberId", LocalAccount.class)
            .setParameter("role", role).setParameter("name", "%" + text + "%").setParameter("id", text + "%").getResultList();
    }

    private static String escape(String query) {
        return query.toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
