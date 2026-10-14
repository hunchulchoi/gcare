package kr.gcare.persistence.credential;

import java.util.*;
import javax.persistence.criteria.*;

public class CredentialSearch {
 public final String q,type,status,archive,sort;public final boolean descending;
 public CredentialSearch(String q,String type,String status,String archive,String sort){
  this.q=q==null?"":q;this.type=type==null?"":type;this.status=status==null?"":status;this.archive=archive==null?"ALL":archive;
  String[] order=(sort==null?"createdAt,desc":sort).split(",",-1);
  if(this.q.length()>64||!this.type.matches("[A-Za-z0-9_-]{0,64}")||!Arrays.asList("","QUARANTINED","REJECTED","CLEAN").contains(this.status)
    ||!Arrays.asList("ALL","ACTIVE","ARCHIVED").contains(this.archive)||order.length!=2
    ||!Arrays.asList("documentType","documentVersion","createdAt","byteSize","scanStatus").contains(order[0])||!Arrays.asList("asc","desc").contains(order[1]))throw new IllegalArgumentException();
  this.sort=order[0];descending="desc".equals(order[1]);
 }
 public Predicate[] conditions(CriteriaBuilder b,Root<CredentialDoc> root,String owner){
  List<Predicate> values=new ArrayList<>();values.add(b.equal(root.get("working").get("memberId"),owner));
  if(!type.isEmpty())values.add(b.equal(root.get("documentType"),type));if(!status.isEmpty())values.add(b.equal(root.get("scanStatus"),status));
  if("ACTIVE".equals(archive))values.add(b.isNull(root.get("archivedAt")));if("ARCHIVED".equals(archive))values.add(b.isNotNull(root.get("archivedAt")));
  if(!q.isEmpty()){
   if(q.matches("[0-9]+")){long number;try{number=Long.parseLong(q);}catch(NumberFormatException ignored){number=-1;}values.add(b.equal(root.get("documentVersion"),number));}
   else{String text="%"+q.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";
    values.add(b.or(b.like(b.lower(root.get("credentialId")),text,'!'),b.like(b.lower(root.get("documentType")),text,'!')));}
  }
  return values.toArray(new Predicate[0]);
 }
}
