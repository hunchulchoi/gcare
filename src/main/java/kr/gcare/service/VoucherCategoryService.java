package kr.gcare.service;
import java.util.*;
import java.nio.charset.StandardCharsets;
import kr.gcare.persistence.voucher.*;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service @Transactional(readOnly=true)
public class VoucherCategoryService {
 private final VoucherCategoryRepository repository;private final AccessPolicy access;
 public VoucherCategoryService(VoucherCategoryRepository repository,AccessPolicy access){this.repository=repository;this.access=access;}
 public static final class Saved{public final Map<String,Object> value;public final boolean created;private Saved(Map<String,Object> value,boolean created){this.value=value;this.created=created;}}
 private String administrator(Authentication auth){if(!access.hasRole(auth,"ADMIN"))throw new VoucherCategoryFailure(403,"ACCESS_DENIED");String actor=((MemberPrincipal)auth.getPrincipal()).getMemberId();if(actor.length()>255)throw new VoucherCategoryFailure(400,"INVALID_ADMINISTRATOR_ID");return actor;}
 private void code(String value){if(value==null||!value.matches("[A-Za-z0-9_-]{1,64}"))throw new VoucherCategoryFailure(400,"INVALID_VOUCHER_CATEGORY_CODE");}
 private void input(VoucherCategoryInput value){if(value==null||value.expectedRevision==null||value.expectedRevision < -1||value.name==null||value.name.trim().isEmpty()||!value.name.equals(value.name.trim())||value.name.length()>128||!StandardCharsets.UTF_8.newEncoder().canEncode(value.name))throw new VoucherCategoryFailure(400,"INVALID_VOUCHER_CATEGORY_INPUT");for(int index=0;index<value.name.length();index++)if(Character.isISOControl(value.name.charAt(index)))throw new VoucherCategoryFailure(400,"INVALID_VOUCHER_CATEGORY_INPUT");}
 private VoucherCategory require(String code,boolean lock){code(code);VoucherCategory value=repository.find(code,lock);if(value==null)throw new VoucherCategoryFailure(404,"VOUCHER_CATEGORY_NOT_FOUND");return value;}
 public Map<String,Object> detail(Authentication auth,String code){administrator(auth);return view(require(code,false));}
 @Transactional public Saved save(Authentication auth,String code,VoucherCategoryInput input){
  String actor=administrator(auth);code(code);input(input);VoucherCategory value=repository.find(code,true);boolean created=value==null;
  if(created){if(input.expectedRevision!=-1)throw new VoucherCategoryFailure(409,"VOUCHER_CATEGORY_REVISION_CONFLICT");value=new VoucherCategory(code,input.name);repository.insert(value);}
  else{if(!value.isActive())throw new VoucherCategoryFailure(409,"VOUCHER_CATEGORY_ARCHIVED");long actual=value.getRevision();if(value.getName().equals(input.name)&&(input.expectedRevision==actual||input.expectedRevision==actual-1))return new Saved(view(value),false);if(input.expectedRevision!=actual)throw new VoucherCategoryFailure(409,"VOUCHER_CATEGORY_REVISION_CONFLICT");value.replace(input.name);}
  repository.flush();repository.event(new VoucherCategoryEvent(value,created?"CREATED":"UPDATED",actor));repository.flush();return new Saved(view(value),created);
 }
 @Transactional public void archive(Authentication auth,String code,long revision){String actor=administrator(auth);if(revision<0)throw new VoucherCategoryFailure(400,"INVALID_VOUCHER_CATEGORY_REVISION");VoucherCategory value=require(code,true);long actual=value.getRevision();if(!value.isActive()&&(revision==actual||revision==actual-1))return;if(revision!=actual)throw new VoucherCategoryFailure(412,"VOUCHER_CATEGORY_REVISION_CONFLICT");if(!value.isActive())throw new VoucherCategoryFailure(409,"VOUCHER_CATEGORY_ARCHIVED");value.archive();repository.flush();repository.event(new VoucherCategoryEvent(value,"ARCHIVED",actor));repository.flush();}
 public Map<String,Object> list(Authentication auth,int page,int size,String query,String status,String sort){administrator(auth);page(page,size);VoucherCategorySearch search=search(query,status,sort,false);List<Map<String,Object>> items=new ArrayList<>();for(VoucherCategory value:repository.list(VoucherCategory.class,search,null,page,size))items.add(view(value));return page(items,repository.count(VoucherCategory.class,search,null),page,size);}
 public Map<String,Object> history(Authentication auth,String code,int page,int size,String query,String status,String sort){administrator(auth);require(code,false);page(page,size);VoucherCategorySearch search=search(query,status,sort,true);List<Map<String,Object>> items=new ArrayList<>();for(VoucherCategoryEvent event:repository.list(VoucherCategoryEvent.class,search,code,page,size)){Map<String,Object> item=new LinkedHashMap<>();item.put("eventId",event.getEventId());item.put("revision",event.getRevision());item.put("name",event.getName());item.put("status",event.getStatus());item.put("action",event.getAction());item.put("actorMemberId",event.getActorMemberId());item.put("occurredAt",event.getOccurredAt());items.add(item);}return page(items,repository.count(VoucherCategoryEvent.class,search,code),page,size);}
 private VoucherCategorySearch search(String query,String status,String sort,boolean history){try{return new VoucherCategorySearch(query,status,sort,history);}catch(IllegalArgumentException failure){throw new VoucherCategoryFailure(400,"INVALID_VOUCHER_CATEGORY_SEARCH");}}
 private void page(int page,int size){if(page<0||page>100000||size<1||size>100)throw new VoucherCategoryFailure(400,"INVALID_VOUCHER_CATEGORY_PAGE");}
 private Map<String,Object> page(List<Map<String,Object>> items,long total,int page,int size){Map<String,Object> value=new LinkedHashMap<>();value.put("items",items);value.put("total",total);value.put("page",page);value.put("size",size);return value;}
 private Map<String,Object> view(VoucherCategory category){Map<String,Object> value=new LinkedHashMap<>();value.put("code",category.getCode());value.put("name",category.getName());value.put("revision",category.getRevision());value.put("status",category.getStatus());value.put("active",category.isActive());value.put("updatedAt",category.getUpdatedAt());value.put("archivedAt",category.getArchivedAt());value.put("effectiveForClaims",false);return value;}
}
