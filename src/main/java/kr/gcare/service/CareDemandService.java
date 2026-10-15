package kr.gcare.service;

import java.util.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import kr.gcare.persistence.child.*;
import kr.gcare.persistence.demand.*;
import kr.gcare.security.*;
import org.springframework.core.env.Environment;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional(readOnly=true)
public class CareDemandService {
    private final CareDemandRepository repository; private final ChildRepository children;
    private final ConsentService consents; private final AccessPolicy access;
    private final SensitiveFieldCipher cipher; private final Environment environment;
    public CareDemandService(CareDemandRepository repository,ChildRepository children,ConsentService consents,
            AccessPolicy access,SensitiveFieldCipher cipher,Environment environment) {
        this.repository=repository;this.children=children;this.consents=consents;this.access=access;this.cipher=cipher;this.environment=environment;
    }
    public List<Map<String,Object>> list(Authentication auth) {
        String owner=owner(auth);consents.requireRequiredConsents(auth);List<Map<String,Object>> result=new ArrayList<>();
        for(CareDemand d:repository.list(owner))result.add(summary(d));return result;
    }
    public Map<String,Object> formPolicy(Authentication auth) {
        String owner=owner(auth);consents.requireRequiredConsents(auth);
        List<String> required=additionalRequiredFields();boolean addressAllowed=false;
        try{requireAddress(auth);addressAllowed=true;}catch(CareDemandFailure|ConsentFailure ignored){ }
        Map<String,Object> result=new LinkedHashMap<>();result.put("completeAvailable",required!=null);
        List<String> fields=new ArrayList<>(Arrays.asList("careStartAt","careEndAt","childIds","multiChildCare"));
        if(required!=null)fields.addAll(required);result.put("requiredFields",fields);
        result.put("sensitiveAllowed",addressAllowed);result.put("archiveAvailable","ARCHIVE".equals(environment.getProperty("gcare.demand.deletion-mode")));
        List<Map<String,Object>> choices=new ArrayList<>();
        for(Child c:children.list(owner)){Map<String,Object> row=new LinkedHashMap<>();row.put("childId",c.getChildId());
            row.put("relation",c.getRelation());row.put("birthYearMonth",c.getBirthYearMonth());row.put("writeStatus",c.getWriteStatus());choices.add(row);}
        result.put("children",choices);return result;
    }
    public Map<String,Object> detail(Authentication auth,String id) {
        CareDemand d=owned(auth,id,false,false);consents.requireRequiredConsents(auth);
        if(d.getAddressDetail()!=null)requireAddress(auth);Map<String,Object> result=summary(d);result.put("addressDetail",address(d));return result;
    }
    public Map<String,Object> snapshots(Authentication auth,String demandId,int page,int size) {
        return snapshots(auth,demandId,null,null,null,null,page,size);
    }
    /** Lists owned snapshots; q matches the snapshot number, captured bounds are epoch milliseconds [from,to). */
    public Map<String,Object> snapshots(Authentication auth,String demandId,String q,String capturedFrom,String capturedTo,String sort,int page,int size) {
        CareDemand demand=owned(auth,demandId,true,false);consents.requireRequiredConsents(auth);
        if(page<0||page>1000000||size<1||size>100)throw new CareDemandFailure(400,"INVALID_DEMAND_PAGE");
        Long number=null;
        if(q!=null&&!q.isEmpty()){if(!q.matches("[0-9]{1,18}"))throw new CareDemandFailure(400,"INVALID_DEMAND_SNAPSHOT_QUERY");number=Long.valueOf(q);}
        Date from=epoch(capturedFrom),to=epoch(capturedTo);
        if(from!=null&&to!=null&&!from.before(to))throw new CareDemandFailure(400,"INVALID_DEMAND_SNAPSHOT_QUERY");
        String sortField="snapshotNo";boolean descending=true;
        if(sort!=null&&!sort.isEmpty()){
            if(!sort.matches("(snapshotNo|capturedAt),(asc|desc)"))throw new CareDemandFailure(400,"INVALID_DEMAND_SNAPSHOT_SORT");
            sortField=sort.substring(0,sort.indexOf(','));descending=sort.endsWith(",desc");
        }
        List<Object[]> rows=repository.snapshots(demandId,demand.getMemberId(),number,from,to,sortField,descending,page,size);
        List<String> ids=new ArrayList<>();for(Object[] row:rows)ids.add((String)row[0]);
        Map<String,Long> counts=new HashMap<>();for(Object[] row:repository.snapshotChildCounts(ids))counts.put((String)row[0],(Long)row[1]);
        List<Map<String,Object>> items=new ArrayList<>();
        for(Object[] row:rows){Map<String,Object> item=snapshotView(row);item.put("childCount",counts.getOrDefault((String)row[0],0L));items.add(item);}
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);
        result.put("total",repository.countSnapshots(demandId,demand.getMemberId(),number,from,to));result.put("page",page);result.put("size",size);return result;
    }
    public Map<String,Object> snapshot(Authentication auth,String demandId,String snapshotId) {
        CareDemand demand=owned(auth,demandId,true,false);consents.requireRequiredConsents(auth);uuid(snapshotId);
        List<Object[]> rows=repository.snapshot(demandId,demand.getMemberId(),snapshotId);
        if(rows.isEmpty())throw new CareDemandFailure(404,"DEMAND_SNAPSHOT_NOT_FOUND");
        Map<String,Object> result=snapshotView(rows.get(0));List<Map<String,Object>> copies=new ArrayList<>();
        for(Object[] row:repository.snapshotChildren(snapshotId)) {
            JsonNode values=readPayload((String)row[1]);Map<String,Object> child=new LinkedHashMap<>();child.put("childId",row[0]);
            for(String field:Arrays.asList("gender","relation","birthYearMonth"))child.put(field,values.get(field));copies.add(child);
        }
        result.put("childCount",copies.size());result.put("children",copies);return result;
    }
    private Map<String,Object> snapshotView(Object[] row) {
        Map<String,Object> result=new LinkedHashMap<>();result.put("demandSnapshotId",row[0]);result.put("snapshotNo",row[1]);result.put("capturedAt",row[2]);
        JsonNode values=readPayload((String)row[3]);
        for(String field:Arrays.asList("regionCode","preferredPool","contactableTime","careType","careStartAt","careEndAt","multiChildCare","cctvPresent"))
            result.put(field,values.get(field));return result;
    }
    private static Date epoch(String value) {
        if(value==null||value.isEmpty())return null;
        if(!value.matches("[0-9]{1,15}"))throw new CareDemandFailure(400,"INVALID_DEMAND_SNAPSHOT_QUERY");
        return new Date(Long.parseLong(value));
    }
    private JsonNode readPayload(String value) {
        try{JsonNode result=new ObjectMapper().readTree(value);if(result==null||!result.isObject())throw new IllegalArgumentException();return result;}
        catch(java.io.IOException|IllegalArgumentException failure){throw new CareDemandFailure(503,"DEMAND_SNAPSHOT_UNAVAILABLE");}
    }
    @Transactional public Map<String,Object> create(Authentication auth,String key,CareDemandInput input) {
        String owner=owner(auth);uuid(key);validate(input);
        if(input.expectedRevision==null||input.expectedRevision!=-1L)throw new CareDemandFailure(400,"INVALID_DEMAND_REVISION");
        consents.requireRequiredConsents(auth);if(input.addressDetail!=null)requireAddress(auth);
        Set<Child> selected=select(owner,input);CareDemand existing=repository.findCreateRequest(owner,key);
        if(existing!=null){if(existing.getAddressDetail()!=null)requireAddress(auth);
            if(existing.isArchived()||!matches(existing,input))throw new CareDemandFailure(409,"DEMAND_CREATE_CONFLICT");return summary(existing);}
        CareDemand d=new CareDemand(owner,key);replace(d,input,selected);repository.insert(d);repository.flush();capture(d,input);repository.flush();return summary(d);
    }
    @Transactional public Map<String,Object> replace(Authentication auth,String id,CareDemandInput input) {
        CareDemand d=owned(auth,id,false,true);validate(input);
        if(input.expectedRevision==null||input.expectedRevision<0)throw new CareDemandFailure(400,"INVALID_DEMAND_REVISION");
        consents.requireRequiredConsents(auth);if(input.addressDetail!=null||d.getAddressDetail()!=null)requireAddress(auth);
        Set<Child> selected=select(d.getMemberId(),input);long actual=d.getRevision();
        if((input.expectedRevision==actual||input.expectedRevision==actual-1)&&matches(d,input))return summary(d);
        if(input.expectedRevision!=actual)throw new CareDemandFailure(409,"DEMAND_REVISION_CONFLICT");
        replace(d,input,selected);repository.flush();capture(d,input);repository.flush();return summary(d);
    }
    @Transactional public void archive(Authentication auth,String id,long revision) {
        CareDemand d=owned(auth,id,true,true);long actual=d.getRevision();
        if(revision<0)throw new CareDemandFailure(400,"INVALID_DEMAND_REVISION");
        if(d.isArchived()&&(revision==actual||revision==actual-1))return;
        if(revision!=actual)throw new CareDemandFailure(412,"DEMAND_REVISION_CONFLICT");
        if(!"ARCHIVE".equals(environment.getProperty("gcare.demand.deletion-mode")))throw new CareDemandFailure(503,"DEMAND_DELETION_POLICY_UNAVAILABLE");
        d.archive();repository.flush();
    }
    private void replace(CareDemand d,CareDemandInput i,Set<Child> selected) {
        d.replace(cipher.encrypt(i.addressDetail,d.getDemandId(),d.getMemberId(),"addressDetail"),i.regionCode,i.preferredPool,
            i.contactableTime,i.careType,i.careStartAt,i.careEndAt,i.multiChildCare,i.cctvPresent,i.writeStatus,selected);
    }
    private void capture(CareDemand d,CareDemandInput input) {
        if(!"COMPLETE".equals(d.getWriteStatus()))return;
        String id=CareDemandSnapshot.newId();
        Map<String,Object> conditions=new LinkedHashMap<>();
        conditions.put("regionCode",d.getRegionCode());conditions.put("preferredPool",d.getPreferredPool());
        conditions.put("contactableTime",d.getContactableTime());conditions.put("careType",d.getCareType());
        conditions.put("careStartAt",d.getCareStartAt());conditions.put("careEndAt",d.getCareEndAt());
        conditions.put("multiChildCare",d.getMultiChildCare());conditions.put("cctvPresent",d.getCctvPresent());
        CareDemandSnapshot snapshot=new CareDemandSnapshot(id,d,repository.nextSnapshotNo(d.getDemandId()),payload(conditions),
            cipher.encrypt(input.addressDetail,id,d.getMemberId(),"addressDetail"));
        List<DemandChildSnapshot> copies=new ArrayList<>();
        for(Child child:d.getChildren()) {
            Map<String,Object> values=new LinkedHashMap<>();values.put("gender",child.getGender());values.put("relation",child.getRelation());
            values.put("birthYearMonth",child.getBirthYearMonth());values.put("writeStatus",child.getWriteStatus());values.put("revision",child.getRevision());
            // Envelopes retain the original child/owner/field AAD; JSON encodes their bytes as Base64.
            values.put("allergyEnc",child.getAllergy());values.put("medicationEnc",child.getMedication());
            values.put("disabilityDiseaseEnc",child.getDisabilityDisease());values.put("notesEnc",child.getNotes());
            copies.add(new DemandChildSnapshot(snapshot,child.getChildId(),payload(values)));
        }
        repository.insertSnapshot(snapshot,copies);
    }
    private String payload(Map<String,Object> values) {
        try{return new ObjectMapper().writeValueAsString(values);}
        catch(JsonProcessingException failure){throw new CareDemandFailure(503,"DEMAND_SNAPSHOT_UNAVAILABLE");}
    }
    private Set<Child> select(String owner,CareDemandInput input) {
        Set<Child> selected=new LinkedHashSet<>();
        for(String id:input.childIds)uuid(id);
        for(String id:new TreeSet<>(input.childIds)){Child child=children.findOwned(id,owner,false,true);
            if(child==null)throw new CareDemandFailure(400,"INVALID_DEMAND_CHILD");
            if("COMPLETE".equals(input.writeStatus)&&!"COMPLETE".equals(child.getWriteStatus()))throw new CareDemandFailure(409,"CHILD_NOT_COMPLETE");selected.add(child);}
        return selected;
    }
    private Map<String,Object> summary(CareDemand d) {
        Map<String,Object> r=new LinkedHashMap<>();r.put("demandId",d.getDemandId());r.put("regionCode",d.getRegionCode());
        r.put("preferredPool",d.getPreferredPool());r.put("contactableTime",d.getContactableTime());r.put("careType",d.getCareType());
        r.put("careStartAt",d.getCareStartAt());r.put("careEndAt",d.getCareEndAt());r.put("multiChildCare",d.getMultiChildCare());
        r.put("cctvPresent",d.getCctvPresent());r.put("writeStatus",d.getWriteStatus());r.put("revision",d.getRevision());
        List<String> ids=new ArrayList<>();for(Child c:d.getChildren())ids.add(c.getChildId());Collections.sort(ids);r.put("childIds",ids);
        r.put("createdAt",d.getCreatedAt());r.put("updatedAt",d.getUpdatedAt());return r;
    }
    private boolean matches(CareDemand d,CareDemandInput i) {
        return Objects.equals(address(d),i.addressDetail)&&Objects.equals(d.getRegionCode(),i.regionCode)
            &&Objects.equals(d.getPreferredPool(),i.preferredPool)&&Objects.equals(d.getContactableTime(),i.contactableTime)
            &&Objects.equals(d.getCareType(),i.careType)&&Objects.equals(d.getCareStartAt(),i.careStartAt)&&Objects.equals(d.getCareEndAt(),i.careEndAt)
            &&Objects.equals(d.getMultiChildCare(),i.multiChildCare)&&Objects.equals(d.getCctvPresent(),i.cctvPresent)
            &&Objects.equals(d.getWriteStatus(),i.writeStatus)&&new HashSet<>((List<?>)summary(d).get("childIds")).equals(new HashSet<>(i.childIds));
    }
    private String address(CareDemand d){return cipher.decrypt(d.getAddressDetail(),d.getDemandId(),d.getMemberId(),"addressDetail");}
    private String owner(Authentication auth){if(!access.hasRole(auth,"USER"))throw new CareDemandFailure(403,"ACCESS_DENIED");
        String id=((MemberPrincipal)auth.getPrincipal()).getMemberId();if(id.length()>255)throw new CareDemandFailure(400,"INVALID_MEMBER_ID");return id;}
    private CareDemand owned(Authentication auth,String id,boolean archived,boolean lock){String owner=owner(auth);uuid(id);
        CareDemand d=repository.findOwned(id,owner,archived,lock);if(d==null)throw new CareDemandFailure(404,"DEMAND_NOT_FOUND");return d;}
    private void requireAddress(Authentication auth) {
        String code=environment.getProperty("gcare.consent.address-item-code");
        if(code==null||!code.matches("[A-Za-z0-9_-]{1,64}"))throw new CareDemandFailure(503,"ADDRESS_CONSENT_POLICY_UNAVAILABLE");
        try{if(!Boolean.TRUE.equals(consents.ownConsent(auth,code).get("satisfied")))throw new CareDemandFailure(403,"ADDRESS_CONSENT_MISSING");}
        catch(ConsentFailure failure){if(failure.getStatus()==404)throw new CareDemandFailure(503,"ADDRESS_CONSENT_POLICY_UNAVAILABLE");throw failure;}
    }
    private void uuid(String value){if(value==null||!value.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new CareDemandFailure(400,"INVALID_DEMAND_IDENTIFIER");}
    private void text(String value,int max){if(value!=null&&(value.length()>max||!StandardCharsets.UTF_8.newEncoder().canEncode(value)))throw new CareDemandFailure(400,"INVALID_DEMAND_TEXT");}
    private void instant(Long value){if(value!=null&&(value < -62135596800000L||value > 253402300799999L))throw new CareDemandFailure(400,"INVALID_DEMAND_TIME");}
    private void validate(CareDemandInput i) {
        if(i==null||!("DRAFT".equals(i.writeStatus)||"COMPLETE".equals(i.writeStatus)))throw new CareDemandFailure(400,"INVALID_DEMAND_INPUT");
        text(i.addressDetail,4000);text(i.regionCode,64);text(i.preferredPool,64);text(i.contactableTime,128);text(i.careType,64);
        instant(i.careStartAt);instant(i.careEndAt);
        if(i.careStartAt!=null&&i.careEndAt!=null&&i.careEndAt<=i.careStartAt)throw new CareDemandFailure(400,"INVALID_DEMAND_TIME");
        if(i.childIds==null||i.childIds.size()>100||new HashSet<>(i.childIds).size()!=i.childIds.size())throw new CareDemandFailure(400,"INVALID_DEMAND_CHILDREN");
        if("COMPLETE".equals(i.writeStatus)) {
            List<String> required=additionalRequiredFields();
            if(required==null)throw new CareDemandFailure(503,"DEMAND_FORM_POLICY_UNAVAILABLE");
            for(String field:required) {
                Object value;switch(field.trim()){case "addressDetail":value=i.addressDetail;break;case "regionCode":value=i.regionCode;break;
                    case "preferredPool":value=i.preferredPool;break;case "contactableTime":value=i.contactableTime;break;
                    case "careType":value=i.careType;break;case "cctvPresent":value=i.cctvPresent;break;
                    default:throw new CareDemandFailure(503,"DEMAND_FORM_POLICY_UNAVAILABLE");}
                if(value==null||value instanceof String&&((String)value).trim().isEmpty())throw new CareDemandFailure(400,"REQUIRED_DEMAND_FIELD_MISSING");
            }
            if(i.careStartAt==null||i.careEndAt==null||i.childIds.isEmpty()||i.multiChildCare==null
                    ||i.multiChildCare!=(i.childIds.size()>=2))throw new CareDemandFailure(400,"INVALID_COMPLETE_DEMAND");
        }
    }
    private List<String> additionalRequiredFields(){
        String value=environment.getProperty("gcare.demand.required-fields");
        if(value==null||value.trim().isEmpty())return null;if("NONE".equals(value))return Collections.emptyList();
        List<String> result=new ArrayList<>();
        for(String field:value.split(",",-1)){String name=field.trim();
            if(!Arrays.asList("addressDetail","regionCode","preferredPool","contactableTime","careType","cctvPresent").contains(name))return null;
            if(!result.contains(name))result.add(name);}
        return result;
    }
}
