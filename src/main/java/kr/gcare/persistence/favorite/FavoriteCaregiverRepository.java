package kr.gcare.persistence.favorite;

import java.util.*;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

@Repository
public class FavoriteCaregiverRepository {
    @PersistenceContext private EntityManager entityManager;
    public boolean exists(String member,String caregiver) {
        return entityManager.createQuery("select count(f) from FavoriteCaregiver f where f.memberId=:member and f.caregiverId=:caregiver",Long.class)
            .setParameter("member",member).setParameter("caregiver",caregiver).getSingleResult()>0;
    }
    public long count(String member) {
        return entityManager.createQuery("select count(f) from FavoriteCaregiver f where f.memberId=:member",Long.class).setParameter("member",member).getSingleResult();
    }
    public void insert(FavoriteCaregiver value){entityManager.persist(value);}
    public int delete(String member,String caregiver) {
        return entityManager.createQuery("delete from FavoriteCaregiver f where f.memberId=:member and f.caregiverId=:caregiver")
            .setParameter("member",member).setParameter("caregiver",caregiver).executeUpdate();
    }
    public List<FavoriteCaregiver> forMember(String member) {
        return entityManager.createQuery("select f from FavoriteCaregiver f where f.memberId=:member",FavoriteCaregiver.class).setParameter("member",member).getResultList();
    }
    public Set<String> caregiverIds(String member) {
        return new HashSet<>(entityManager.createQuery("select f.caregiverId from FavoriteCaregiver f where f.memberId=:member",String.class).setParameter("member",member).getResultList());
    }
}
