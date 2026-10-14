package kr.gcare.persistence.consent;

import java.util.Date;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.persistence.*;
import javax.persistence.criteria.*;
import org.springframework.stereotype.Repository;

@Repository
public class ConsentRepository {
    @PersistenceContext private EntityManager entityManager;

    public List<ConsentDocument> publishedDocuments(List<String> audiences, Date now) {
        return entityManager.createQuery("select d from ConsentDocument d "
            + "where d.published = :published and d.effectiveAt <= :now and d.audience in :audiences "
            + "order by d.itemCode, d.documentVersion desc", ConsentDocument.class)
            .setParameter("published", Boolean.TRUE).setParameter("now", now)
            .setParameter("audiences", audiences).getResultList();
    }
    public Consent find(String memberId, String itemCode, boolean optimisticLock) {
        ConsentKey key = new ConsentKey(memberId, itemCode);
        return optimisticLock ? entityManager.find(Consent.class, key, LockModeType.OPTIMISTIC)
            : entityManager.find(Consent.class, key);
    }
    public List<Consent> current(String memberId) {
        return entityManager.createQuery("select c from Consent c where c.memberId = :memberId "
            + "order by c.itemCode", Consent.class).setParameter("memberId", memberId).getResultList();
    }
    public List<ConsentHistory> history(String memberId, String itemCode, int page, int size) {
        return entityManager.createQuery("select h from ConsentHistory h "
            + "where h.memberId = :memberId and h.itemCode = :itemCode order by h.revision", ConsentHistory.class)
            .setParameter("memberId", memberId).setParameter("itemCode", itemCode)
            .setFirstResult(page * size).setMaxResults(size).getResultList();
    }
    public void insert(Consent consent) { entityManager.persist(consent); }

    public Map<String, Object> adminPage(ConsentSearch search) {
        return search.history ? page(ConsentHistory.class, search) : page(Consent.class, search);
    }

    private <T> Map<String, Object> page(Class<T> type, ConsentSearch search) {
        CriteriaBuilder builder = entityManager.getCriteriaBuilder();
        CriteriaQuery<T> criteria = builder.createQuery(type);
        Root<T> root = criteria.from(type);
        criteria.select(root).where(filters(builder, root, search));
        criteria.orderBy(search.descending ? builder.desc(root.get(search.sortField)) : builder.asc(root.get(search.sortField)),
            builder.asc(root.get("memberId")), builder.asc(root.get("itemCode")), builder.desc(root.get("revision")));
        TypedQuery<T> rows = entityManager.createQuery(criteria);
        bind(rows, search);

        CriteriaQuery<Long> countCriteria = builder.createQuery(Long.class);
        Root<T> countRoot = countCriteria.from(type);
        countCriteria.select(builder.count(countRoot)).where(filters(builder, countRoot, search));
        TypedQuery<Long> count = entityManager.createQuery(countCriteria);
        bind(count, search);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", rows.setFirstResult(search.page * search.size).setMaxResults(search.size).getResultList());
        result.put("total", count.getSingleResult());
        result.put("page", search.page);
        result.put("size", search.size);
        return result;
    }

    private Predicate[] filters(CriteriaBuilder builder, Root<?> root, ConsentSearch search) {
        List<Predicate> filters = new ArrayList<>();
        if (!search.query.isEmpty()) {
            ParameterExpression<String> pattern = builder.parameter(String.class, "query");
            filters.add(builder.or(builder.like(builder.lower(root.<String>get("memberId")), pattern, '\\'),
                builder.like(builder.lower(root.<String>get("itemCode")), pattern, '\\')));
        }
        if (!search.memberId.isEmpty()) filters.add(builder.equal(root.get("memberId"), builder.parameter(String.class, "memberId")));
        if (!search.itemCode.isEmpty()) filters.add(builder.equal(root.get("itemCode"), builder.parameter(String.class, "itemCode")));
        if (search.state != null) filters.add(builder.equal(root.get(search.history ? "action" : "state"),
            builder.parameter(ConsentState.class, "state")));
        return filters.toArray(new Predicate[filters.size()]);
    }

    private void bind(Query query, ConsentSearch search) {
        if (!search.query.isEmpty()) query.setParameter("query", search.searchPattern());
        if (!search.memberId.isEmpty()) query.setParameter("memberId", search.memberId);
        if (!search.itemCode.isEmpty()) query.setParameter("itemCode", search.itemCode);
        if (search.state != null) query.setParameter("state", search.state);
    }

    public void append(ConsentHistory event) { entityManager.persist(event); }
    public void flush() { entityManager.flush(); }
}
