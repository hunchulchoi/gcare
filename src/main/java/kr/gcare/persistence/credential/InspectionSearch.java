package kr.gcare.persistence.credential;

import java.util.*;
import javax.persistence.TypedQuery;

public class InspectionSearch {
 public final String query,outcome,policyVersion,sort;public final boolean descending;
 public InspectionSearch(String query,String outcome,String policyVersion,String sort){
  this.query=query==null?"":query;this.outcome=outcome==null?"":outcome;this.policyVersion=policyVersion==null?"":policyVersion;
  String[] order=(sort==null?"startedAt,desc":sort).split(",",-1);
  if(this.query.length()>64||!Arrays.asList("","PENDING","AV_PASSED","MALWARE_FOUND","OUTDATED","POLICY_CHANGED","AUTHORIZATION_CHANGED","INTEGRITY_FAILED","FILE_VALIDATION_FAILED","SCANNER_UNAVAILABLE").contains(this.outcome)
    ||!this.policyVersion.matches("[A-Za-z0-9_-]{0,64}")||order.length!=2||!Arrays.asList("startedAt","finishedAt","sourceRevision","policyVersion","outcome").contains(order[0])||!Arrays.asList("asc","desc").contains(order[1]))throw new IllegalArgumentException();
  this.sort=order[0];descending="desc".equals(order[1]);
 }
 public String conditions(){return (!query.isEmpty()?" and (lower(i.inspectionId) like :query escape '!' or lower(i.policyVersion) like :query escape '!')":"")
   +(!outcome.isEmpty()?" and i.outcome=:outcome":"")+(!policyVersion.isEmpty()?" and i.policyVersion=:policy":"");}
 public <T> TypedQuery<T> bind(TypedQuery<T> query){
  if(!this.query.isEmpty())query.setParameter("query","%"+this.query.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%");
  if(!outcome.isEmpty())query.setParameter("outcome",outcome);if(!policyVersion.isEmpty())query.setParameter("policy",policyVersion);return query;
 }
}
