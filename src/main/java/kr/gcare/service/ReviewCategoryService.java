package kr.gcare.service;

import java.util.*;
import java.nio.charset.StandardCharsets;
import kr.gcare.persistence.review.*;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.core.env.Environment;

@Service @Transactional(readOnly=true)
public class ReviewCategoryService {
    private final ReviewCategoryRepository repository;
    private final AccessPolicy access;
    private final Environment environment;
    public ReviewCategoryService(ReviewCategoryRepository repository,AccessPolicy access,Environment environment){this.repository=repository;this.access=access;this.environment=environment;}
    public static final class Saved {
        public final Map<String,Object> value;
        public final boolean created;
        private Saved(Map<String,Object> value,boolean created){this.value=value;this.created=created;}
    }
    private String administrator(Authentication auth) {
        if(!access.hasRole(auth,"ADMIN"))throw new ReviewCategoryFailure(403,"ACCESS_DENIED");
        String actor=((MemberPrincipal)auth.getPrincipal()).getMemberId();
        if(actor.length()>255)throw new ReviewCategoryFailure(400,"INVALID_ADMINISTRATOR_ID");return actor;
    }
    private void code(String value) {
        if(value==null||!value.matches("[A-Za-z0-9_-]{1,64}"))throw new ReviewCategoryFailure(400,"INVALID_REVIEW_CATEGORY_CODE");
    }
    private void input(ReviewCategoryInput input) {
        if(input==null||input.expectedRevision==null||input.expectedRevision < -1||input.name==null||input.name.trim().isEmpty()
                ||!input.name.equals(input.name.trim())||input.name.length()>128||!StandardCharsets.UTF_8.newEncoder().canEncode(input.name)
                ||!Arrays.asList("PROFILE","CREDENTIAL","OTHER").contains(input.targetKind))
            throw new ReviewCategoryFailure(400,"INVALID_REVIEW_CATEGORY_INPUT");
        for(int i=0;i<input.name.length();i++)if(Character.isISOControl(input.name.charAt(i)))
            throw new ReviewCategoryFailure(400,"INVALID_REVIEW_CATEGORY_INPUT");
    }
    private ReviewCategoryDef require(String code,boolean lock) {
        code(code);ReviewCategoryDef value=repository.find(code,lock);
        if(value==null)throw new ReviewCategoryFailure(404,"REVIEW_CATEGORY_NOT_FOUND");return value;
    }
    public Map<String,Object> detail(Authentication auth,String code){administrator(auth);return view(require(code,false));}
    private String publicationPolicyVersion() {
        String value=environment.getProperty("gcare.review.criteria-publication-policy-version");
        return value!=null&&value.matches("[A-Za-z0-9_-]{1,64}")?value:null;
    }
    public Map<String,Object> publicationPolicy(Authentication auth,String code) {
        administrator(auth);ReviewCategoryDef value=require(code,false);String policy=publicationPolicyVersion();
        Map<String,Object> result=new LinkedHashMap<>();result.put("policyVersion",policy);
        result.put("publicationAvailable",policy!=null&&!value.isActive()&&value.getArchivedAt()==null&&repository.publication(code)==null);return result;
    }
    public Map<String,Object> publication(Authentication auth,String code) {
        administrator(auth);require(code,false);ReviewCategoryPublication value=repository.publication(code);
        if(value==null)throw new ReviewCategoryFailure(404,"REVIEW_CATEGORY_PUBLICATION_NOT_FOUND");return publicationView(value);
    }
    public Map<String,Object> publication(Authentication auth,String code,String id) {
        administrator(auth);code(code);
        if(id==null||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw new ReviewCategoryFailure(400,"INVALID_REVIEW_CATEGORY_PUBLICATION_ID");
        ReviewCategoryPublication value=repository.publication(code,id);
        if(value==null)throw new ReviewCategoryFailure(404,"REVIEW_CATEGORY_PUBLICATION_NOT_FOUND");return publicationView(value);
    }
    @Transactional public Saved publish(Authentication auth,String code,ReviewCategoryPublicationInput input) {
        String actor=administrator(auth);
        if(input==null||input.expectedRevision==null||input.expectedRevision<0||input.policyVersion==null
                ||!input.policyVersion.matches("[A-Za-z0-9_-]{1,64}"))throw new ReviewCategoryFailure(400,"INVALID_REVIEW_CATEGORY_PUBLICATION");
        ReviewCategoryDef category=require(code,true);
        ReviewCategoryPublication previous=repository.publication(code,input.expectedRevision);
        if(previous!=null) {
            if(previous.getSourceRevision()!=input.expectedRevision||!previous.getPolicyVersion().equals(input.policyVersion))
                throw new ReviewCategoryFailure(409,"REVIEW_CATEGORY_PUBLICATION_CONFLICT");
            return new Saved(publicationView(previous),false);
        }
        if(category.isActive()||category.getArchivedAt()!=null||repository.publication(code)!=null)throw new ReviewCategoryFailure(409,"REVIEW_CATEGORY_NOT_EDITABLE");
        long revision=category.getRevision();
        if(revision!=input.expectedRevision)throw new ReviewCategoryFailure(409,"REVIEW_CATEGORY_REVISION_CONFLICT");
        String policy=publicationPolicyVersion();
        if(policy==null)throw new ReviewCategoryFailure(503,"REVIEW_CATEGORY_PUBLICATION_POLICY_UNAVAILABLE");
        if(!policy.equals(input.policyVersion))throw new ReviewCategoryFailure(409,"REVIEW_CATEGORY_POLICY_CHANGED");
        ReviewCategoryInput definition=new ReviewCategoryInput();definition.name=category.getName();definition.targetKind=category.getTargetKind();definition.expectedRevision=revision;input(definition);
        category.apply();repository.flush();
        ReviewCategoryPublication published=new ReviewCategoryPublication(category,revision,policy,actor);
        repository.insert(published);repository.event(new ReviewCategoryEvent(category,"PUBLISHED",actor));repository.flush();
        return new Saved(publicationView(published),true);
    }
    private Map<String,Object> publicationView(ReviewCategoryPublication value) {
        Map<String,Object> result=new LinkedHashMap<>();result.put("publicationId",value.getPublicationId());result.put("code",value.getCode());result.put("name",value.getName());
        result.put("targetKind",value.getTargetKind());result.put("sourceRevision",value.getSourceRevision());result.put("appliedRevision",value.getAppliedRevision());
        result.put("policyVersion",value.getPolicyVersion());result.put("actorMemberId",value.getActorMemberId());result.put("appliedAt",value.getAppliedAt());return result;
    }
    @Transactional public Saved save(Authentication auth,String code,ReviewCategoryInput input) {
        String actor=administrator(auth);code(code);input(input);
        ReviewCategoryDef value=repository.find(code,true);boolean created=value==null;
        if(created) {
            if(input.expectedRevision!=-1)throw new ReviewCategoryFailure(409,"REVIEW_CATEGORY_REVISION_CONFLICT");
            value=new ReviewCategoryDef(code,input.name,input.targetKind);repository.insert(value);
        } else {
            if(value.isActive()||value.getArchivedAt()!=null||repository.publication(code)!=null)throw new ReviewCategoryFailure(409,"REVIEW_CATEGORY_NOT_EDITABLE");
            long actual=value.getRevision();
            if(value.getName().equals(input.name)&&value.getTargetKind().equals(input.targetKind)
                    &&(input.expectedRevision==actual||input.expectedRevision==actual-1))return new Saved(view(value),false);
            if(input.expectedRevision!=actual)throw new ReviewCategoryFailure(409,"REVIEW_CATEGORY_REVISION_CONFLICT");
            value.replace(input.name,input.targetKind);
        }
        repository.flush();repository.event(new ReviewCategoryEvent(value,created?"CREATED":"UPDATED",actor));repository.flush();
        return new Saved(view(value),created);
    }
    @Transactional public void archive(Authentication auth,String code,long revision) {
        String actor=administrator(auth);if(revision<0)throw new ReviewCategoryFailure(400,"INVALID_REVIEW_CATEGORY_REVISION");
        ReviewCategoryDef value=require(code,true);long actual=value.getRevision();
        if(value.isActive()||repository.publication(code)!=null)throw new ReviewCategoryFailure(409,"REVIEW_CATEGORY_NOT_EDITABLE");
        if(value.getArchivedAt()!=null&&(revision==actual||revision==actual-1))return;
        if(revision!=actual)throw new ReviewCategoryFailure(412,"REVIEW_CATEGORY_REVISION_CONFLICT");
        if(value.getArchivedAt()!=null)throw new ReviewCategoryFailure(409,"REVIEW_CATEGORY_NOT_EDITABLE");
        value.archive();repository.flush();repository.event(new ReviewCategoryEvent(value,"ARCHIVED",actor));repository.flush();
    }
    public Map<String,Object> list(Authentication auth,int page,int size,String query,String kind,String status,String sort) {
        administrator(auth);page(page,size);ReviewCategorySearch search=search(query,kind,status,sort,false);
        List<Map<String,Object>> items=new ArrayList<>();for(ReviewCategoryDef value:repository.list(ReviewCategoryDef.class,search,null,page,size))items.add(view(value));
        return page(items,repository.count(ReviewCategoryDef.class,search,null),page,size);
    }
    public Map<String,Object> history(Authentication auth,String code,int page,int size,String query,String action,String status,String sort) {
        administrator(auth);require(code,false);page(page,size);ReviewCategorySearch search=search(query,action,status,sort,true);
        List<Map<String,Object>> items=new ArrayList<>();
        for(ReviewCategoryEvent value:repository.list(ReviewCategoryEvent.class,search,code,page,size)) {
            Map<String,Object> item=new LinkedHashMap<>();item.put("eventId",value.getEventId());item.put("revision",value.getRevision());
            item.put("action",value.getAction());item.put("name",value.getName());item.put("targetKind",value.getTargetKind());
            item.put("status",value.getStatus());item.put("actorMemberId",value.getActorMemberId());item.put("occurredAt",value.getOccurredAt());items.add(item);
        }
        return page(items,repository.count(ReviewCategoryEvent.class,search,code),page,size);
    }
    private ReviewCategorySearch search(String query,String filter,String status,String sort,boolean history) {
        try{return new ReviewCategorySearch(query,filter,status,sort,history);}
        catch(IllegalArgumentException failure){throw new ReviewCategoryFailure(400,"INVALID_REVIEW_CATEGORY_SEARCH");}
    }
    private void page(int page,int size){if(page<0||page>1000000||size<1||size>100)throw new ReviewCategoryFailure(400,"INVALID_REVIEW_CATEGORY_PAGE");}
    private Map<String,Object> page(List<Map<String,Object>> items,long total,int page,int size) {
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",total);result.put("page",page);result.put("size",size);return result;
    }
    private Map<String,Object> view(ReviewCategoryDef value) {
        Map<String,Object> result=new LinkedHashMap<>();result.put("code",value.getCode());result.put("name",value.getName());
        result.put("targetKind",value.getTargetKind());result.put("active",value.isActive());result.put("status",value.getStatus());
        result.put("revision",value.getRevision());result.put("updatedAt",value.getUpdatedAt());result.put("archivedAt",value.getArchivedAt());return result;
    }
}
