package kr.gcare.service;

import java.util.*;
import java.nio.charset.StandardCharsets;
import kr.gcare.persistence.notification.*;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional(readOnly=true)
public class NotificationTemplateService {
    private final NotificationTemplateRepository repository;
    private final AccessPolicy access;
    private final SensitiveFieldCipher cipher;
    public NotificationTemplateService(NotificationTemplateRepository repository,AccessPolicy access,SensitiveFieldCipher cipher){this.repository=repository;this.access=access;this.cipher=cipher;}
    public static final class Saved {
        public final Map<String,Object> value;public final boolean created;
        private Saved(Map<String,Object> value,boolean created){this.value=value;this.created=created;}
    }
    private String admin(Authentication auth) {
        if(!access.hasRole(auth,"ADMIN"))throw fail(403,"ACCESS_DENIED");String id=((MemberPrincipal)auth.getPrincipal()).getMemberId();if(id.length()>255)throw fail(400,"INVALID_ADMINISTRATOR_ID");return id;
    }
    private void key(String code,int version){if(code==null||!code.matches("[A-Za-z0-9_-]{1,64}")||version<1)throw fail(400,"INVALID_NOTIFICATION_TEMPLATE_KEY");}
    private void text(String value,int max,boolean multiline) {
        if(value==null||value.trim().isEmpty()||value.length()>max||!StandardCharsets.UTF_8.newEncoder().canEncode(value))throw fail(400,"INVALID_NOTIFICATION_TEMPLATE_TEXT");
        for(int i=0;i<value.length();i++)if(Character.isISOControl(value.charAt(i))&&!(multiline&&"\r\n\t".indexOf(value.charAt(i))>=0))throw fail(400,"INVALID_NOTIFICATION_TEMPLATE_TEXT");
    }
    private void validate(NotificationTemplateInput i) {
        if(i==null||i.expectedRevision==null||i.expectedRevision < -1||!Arrays.asList("ALIMTALK","SMS").contains(i.channel)||!"REVIEW_ITEM_DECIDED".equals(i.eventKind))throw fail(400,"INVALID_NOTIFICATION_TEMPLATE_INPUT");
        text(i.name,128,false);if(!i.name.equals(i.name.trim()))throw fail(400,"INVALID_NOTIFICATION_TEMPLATE_TEXT");text(i.body,4000,true);
    }
    private NotificationTemplateDraft require(String code,int version,boolean lock){key(code,version);NotificationTemplateDraft t=repository.find(code,version,lock);if(t==null)throw fail(404,"NOTIFICATION_TEMPLATE_NOT_FOUND");return t;}
    private String body(NotificationTemplateDraft t){return cipher.decrypt(t.getBody(),t.getTemplateId(),t.getCreatorMemberId(),"notificationTemplateBody");}
    public Map<String,Object> detail(Authentication auth,String code,int version){admin(auth);NotificationTemplateDraft t=require(code,version,false);return view(t,body(t));}
    @Transactional public Saved save(Authentication auth,String code,int version,NotificationTemplateInput i) {
        String actor=admin(auth);key(code,version);validate(i);NotificationTemplateDraft t=repository.find(code,version,true);boolean created=t==null;
        if(created){if(i.expectedRevision!=-1)throw fail(409,"NOTIFICATION_TEMPLATE_REVISION_CONFLICT");t=new NotificationTemplateDraft(code,version,actor);}
        else {
            if(!"DRAFT".equals(t.getStatus()))throw fail(409,"NOTIFICATION_TEMPLATE_NOT_EDITABLE");long revision=t.getRevision();
            if((i.expectedRevision==revision||i.expectedRevision==revision-1)&&t.getName().equals(i.name)&&t.getChannel().equals(i.channel)&&t.getEventKind().equals(i.eventKind)&&body(t).equals(i.body))return new Saved(view(t,i.body),false);
            if(i.expectedRevision!=revision)throw fail(409,"NOTIFICATION_TEMPLATE_REVISION_CONFLICT");
        }
        t.replace(i.name,i.channel,i.eventKind,cipher.encrypt(i.body,t.getTemplateId(),t.getCreatorMemberId(),"notificationTemplateBody"));if(created)repository.insert(t);repository.flush();
        record(t,created?"CREATED":"UPDATED",actor,i.body);return new Saved(view(t,i.body),created);
    }
    private void record(NotificationTemplateDraft t,String action,String actor,String body) {
        String id=UUID.randomUUID().toString();repository.snapshot(new NotificationTemplateSnapshot(id,t,action,actor,cipher.encrypt(body,id,actor,"notificationTemplateSnapshot")));
    }
    @Transactional public void archive(Authentication auth,String code,int version,long revision) {
        String actor=admin(auth);if(revision<0)throw fail(400,"INVALID_NOTIFICATION_TEMPLATE_REVISION");NotificationTemplateDraft t=require(code,version,true);long actual=t.getRevision();
        if("ARCHIVED".equals(t.getStatus())&&(revision==actual||revision==actual-1))return;
        if(revision!=actual)throw fail(412,"NOTIFICATION_TEMPLATE_REVISION_CONFLICT");if(!"DRAFT".equals(t.getStatus()))throw fail(409,"NOTIFICATION_TEMPLATE_NOT_EDITABLE");
        String text=body(t);t.archive();repository.flush();record(t,"ARCHIVED",actor,text);
    }
    public Map<String,Object> snapshot(Authentication auth,String code,int version,String id) {
        admin(auth);key(code,version);if(id==null||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw fail(400,"INVALID_NOTIFICATION_TEMPLATE_SNAPSHOT_ID");
        NotificationTemplateSnapshot s=repository.snapshot(code,version,id);if(s==null)throw fail(404,"NOTIFICATION_TEMPLATE_SNAPSHOT_NOT_FOUND");
        Map<String,Object> r=new LinkedHashMap<>();r.put("snapshotId",s.getSnapshotId());r.put("templateCode",s.getTemplateCode());r.put("templateVersion",s.getTemplateVersion());r.put("sourceRevision",s.getSourceRevision());
        r.put("name",s.getName());r.put("channel",s.getChannel());r.put("eventKind",s.getEventKind());r.put("status",s.getStatus());r.put("action",s.getAction());r.put("actorMemberId",s.getActorMemberId());r.put("changedAt",s.getChangedAt());
        r.put("body",cipher.decrypt(s.getBody(),s.getSnapshotId(),s.getActorMemberId(),"notificationTemplateSnapshot"));return r;
    }
    public Map<String,Object> list(Authentication auth,boolean history,String code,int version,int page,int size,String query,String channel,String status,String sort) {
        admin(auth);if(history){key(code,version);if(!repository.exists(code,version))throw fail(404,"NOTIFICATION_TEMPLATE_NOT_FOUND");}
        if(page<0||page>1000000||size<1||size>100||query==null||query.length()>128||!Arrays.asList("","ALIMTALK","SMS").contains(channel)||!Arrays.asList("DRAFT","ARCHIVED","ALL").contains(status))throw fail(400,"INVALID_NOTIFICATION_TEMPLATE_SEARCH");
        String[] order=sort==null?new String[0]:sort.split(",",-1);
        if(order.length!=2||!(history?Arrays.asList("sourceRevision","changedAt","action"):Arrays.asList("templateCode","templateVersion","name","channel","updatedAt")).contains(order[0])||!Arrays.asList("asc","desc").contains(order[1]))throw fail(400,"INVALID_NOTIFICATION_TEMPLATE_SORT");
        query=query.trim();List<Map<String,Object>> items=new ArrayList<>();
        String[] names=history?new String[]{"snapshotId","sourceRevision","name","channel","eventKind","status","action","actorMemberId","changedAt"}:new String[]{"templateId","templateCode","templateVersion","name","channel","eventKind","revision","updatedAt","archivedAt"};
        for(Object[] row:repository.metadata(history,code,version,query,channel,status,order[0],"desc".equals(order[1]),page,size)) {
            Map<String,Object> item=new LinkedHashMap<>();for(int n=0;n<names.length;n++)item.put(names[n],row[n]);if(!history){item.put("status",item.remove("archivedAt")==null?"DRAFT":"ARCHIVED");}items.add(item);
        }
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",repository.count(history,code,version,query,channel,status));result.put("page",page);result.put("size",size);return result;
    }
    private Map<String,Object> view(NotificationTemplateDraft t,String body) {
        Map<String,Object> r=new LinkedHashMap<>();r.put("templateId",t.getTemplateId());r.put("templateCode",t.getTemplateCode());r.put("templateVersion",t.getTemplateVersion());r.put("name",t.getName());r.put("channel",t.getChannel());r.put("eventKind",t.getEventKind());r.put("status",t.getStatus());r.put("revision",t.getRevision());r.put("updatedAt",t.getUpdatedAt());r.put("body",body);return r;
    }
    private ReviewDecisionFailure fail(int status,String code){return new ReviewDecisionFailure(status,code);}
}
