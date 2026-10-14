package kr.gcare.persistence.voucher;
import java.util.*;
import java.nio.charset.StandardCharsets;
import javax.persistence.criteria.*;
public class VoucherCategorySearch {
 public final String query,status,sort;public final boolean descending;private final boolean history;
 public VoucherCategorySearch(String query,String status,String sort,boolean history){
  this.query=query;this.status=status;this.history=history;String[] order=sort.split(",",-1);
  if(query==null||query.length()>128||!StandardCharsets.UTF_8.newEncoder().canEncode(query)||!Arrays.asList("STORED","ARCHIVED","ALL").contains(status)||order.length!=2||!(history?Arrays.asList("revision","occurredAt","action"):Arrays.asList("code","name","updatedAt")).contains(order[0])||!Arrays.asList("asc","desc").contains(order[1]))throw new IllegalArgumentException("Invalid voucher category search");
  for(int index=0;index<query.length();index++)if(Character.isISOControl(query.charAt(index)))throw new IllegalArgumentException("Invalid voucher category search");
  this.sort=order[0];descending=order[1].equals("desc");
 }
 public Predicate[] conditions(CriteriaBuilder b,Root<?> r,String code){
  List<Predicate> p=new ArrayList<>();if(history)p.add(b.equal(r.get("category").get("code"),code));
  if(!status.equals("ALL"))p.add(history?b.equal(r.get("status"),status):status.equals("ARCHIVED")?b.isNotNull(r.get("archivedAt")):b.isNull(r.get("archivedAt")));
  if(!query.isEmpty()){String value="%"+query.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";p.add(b.or(b.like(b.lower(r.<String>get("name")),value,'!'),b.like(b.lower(r.<String>get(history?"actorMemberId":"code")),value,'!')));}
  return p.toArray(new Predicate[0]);
 }
}
