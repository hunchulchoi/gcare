package kr.gcare.persistence.image;

import java.util.List;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

@Repository
public class ImageDerivativeRepository {
 @PersistenceContext private EntityManager entityManager;
 public ImageDerivative find(String kind,String ref,String variant){
  List<ImageDerivative> rows=entityManager.createQuery("select d from ImageDerivative d where d.ownerKind=:kind and d.ownerRef=:ref and d.variant=:variant",ImageDerivative.class)
   .setParameter("kind",kind).setParameter("ref",ref).setParameter("variant",variant).getResultList();
  return rows.isEmpty()?null:rows.get(0);
 }
 public long count(String kind,String ref){
  return entityManager.createQuery("select count(d) from ImageDerivative d where d.ownerKind=:kind and d.ownerRef=:ref",Long.class).setParameter("kind",kind).setParameter("ref",ref).getSingleResult();
 }
 /** Flushes immediately so a concurrent duplicate fails here, inside the caller's transaction. */
 public void insert(ImageDerivative value){entityManager.persist(value);entityManager.flush();}
}
