package kr.gcare.service;
import java.util.*;
import java.nio.charset.StandardCharsets;
import kr.gcare.persistence.visibility.*;
import kr.gcare.security.*;
import org.springframework.core.env.Environment;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional(readOnly=true)
public class ProfileVisibilityService {
 private static final List<String> FIELDS=Collections.unmodifiableList(Arrays.asList("gender","birthYearMonth","qualifications","experiences","availableAgeBands","careTypes","regionCodes","activityTime","desiredHourlyRate","emergencyCareAvailable","selfIntroduction"));
 private final ProfileVisibilityRepository repository;private final AccessPolicy access;private final Environment environment;private final CaregiverPublicProfileService publicProfiles;
 public ProfileVisibilityService(ProfileVisibilityRepository repository,AccessPolicy access,Environment environment,CaregiverPublicProfileService publicProfiles){this.publicProfiles=publicProfiles;this.repository=repository;this.access=access;this.environment=environment;}
 public static final class Saved {public final Map<String,Object> value;public final boolean created;private Saved(Map<String,Object> value,boolean created){this.value=value;this.created=created;}}
 private String administrator(Authentication auth){
  if(!access.hasRole(auth,"ADMIN"))throw new ProfileVisibilityFailure(403,"ACCESS_DENIED");
  String id=((MemberPrincipal)auth.getPrincipal()).getMemberId();if(id.length()>255)throw new ProfileVisibilityFailure(400,"INVALID_ADMINISTRATOR_ID");return id;
 }
 private String policyVersion(){String value=environment.getProperty("gcare.profile.visibility-policy-version");if(value==null||!value.matches("[A-Za-z0-9_-]{1,64}"))throw unavailable();return value;}
 private List<String> allowedFields(){
  String configured=environment.getProperty("gcare.profile.visibility-allowed-fields");if(configured==null||configured.isEmpty())throw unavailable();
  Set<String> chosen=new HashSet<>();for(String part:configured.split(",",-1)){String field=part.trim();if(!FIELDS.contains(field)||!chosen.add(field))throw unavailable();}
  List<String> result=new ArrayList<>();for(String field:FIELDS)if(chosen.contains(field))result.add(field);return result;
 }
 private ProfileVisibilityFailure unavailable(){return new ProfileVisibilityFailure(503,"PROFILE_VISIBILITY_POLICY_UNAVAILABLE");}
 public Map<String,Object> policy(Authentication auth){
  administrator(auth);Map<String,Object> result=new LinkedHashMap<>();result.put("saveAvailable",false);result.put("allowedFields",Collections.emptyList());result.put("policyVersion",null);
  try{String version=policyVersion();List<String> fields=allowedFields();result.put("saveAvailable",true);result.put("allowedFields",fields);result.put("policyVersion",version);}catch(ProfileVisibilityFailure failure){if(failure.getStatus()!=503)throw failure;}
  result.put("effectiveForSearch",true);result.put("effectiveForDetail",true);return result;
 }
 public Map<String,Object> current(Authentication auth){administrator(auth);ProfileVisibilityRule value=repository.current(false);if(value==null)throw new ProfileVisibilityFailure(404,"PROFILE_VISIBILITY_NOT_FOUND");return view(value);}
 @Transactional public Saved save(Authentication auth,ProfileVisibilityInput input){
  String actor=administrator(auth);String policy=policyVersion();List<String> allowed=allowedFields();
  if(input==null||input.expectedRevision==null||input.expectedRevision< -1||input.visibleFields==null||input.visibleFields.size()>FIELDS.size()||input.policyVersion==null||!input.policyVersion.matches("[A-Za-z0-9_-]{1,64}"))throw new ProfileVisibilityFailure(400,"INVALID_PROFILE_VISIBILITY");
  if(!policy.equals(input.policyVersion))throw new ProfileVisibilityFailure(409,"PROFILE_VISIBILITY_POLICY_CHANGED");
  Set<String> chosen=new HashSet<>();for(String field:input.visibleFields)if(!allowed.contains(field)||!chosen.add(field))throw new ProfileVisibilityFailure(400,"INVALID_PROFILE_VISIBILITY_FIELD");
  List<String> fields=new ArrayList<>();for(String field:FIELDS)if(chosen.contains(field))fields.add(field);
  ProfileVisibilityRule value=repository.current(true);boolean created=value==null;
  if(created){if(input.expectedRevision!= -1)throw new ProfileVisibilityFailure(409,"PROFILE_VISIBILITY_REVISION_CONFLICT");value=new ProfileVisibilityRule(fields,policy);repository.insert(value);}
  else{
   long revision=value.getRevision();
   if(value.getVisibleFields().equals(fields)&&value.getPolicyVersion().equals(policy)&&(input.expectedRevision==revision||input.expectedRevision==revision-1))return new Saved(view(value),false);
   if(input.expectedRevision!=revision)throw new ProfileVisibilityFailure(409,"PROFILE_VISIBILITY_REVISION_CONFLICT");value.replace(fields,policy);
  }
  repository.flush();repository.event(new ProfileVisibilityEvent(value,actor));repository.flush();publicProfiles.republishAll();return new Saved(view(value),created);
 }
 private Map<String,Object> view(ProfileVisibilityRule value){Map<String,Object> result=new LinkedHashMap<>();result.put("ruleKey",value.getKey());result.put("revision",value.getRevision());result.put("visibleFields",value.getVisibleFields());result.put("policyVersion",value.getPolicyVersion());result.put("updatedAt",value.getUpdatedAt().getTime());result.put("effectiveForSearch",true);result.put("effectiveForDetail",true);return result;}
 public Map<String,Object> history(Authentication auth,int page,int size,String query,String policy,String sort){
  administrator(auth);
  if(page<0||page>100000||size<1||size>100||query==null||query.length()>128||!StandardCharsets.UTF_8.newEncoder().canEncode(query)||policy==null||(!policy.isEmpty()&&!policy.matches("[A-Za-z0-9_-]{1,64}")))throw new ProfileVisibilityFailure(400,"INVALID_PROFILE_VISIBILITY_SEARCH");
  for(int index=0;index<query.length();index++)if(Character.isISOControl(query.charAt(index)))throw new ProfileVisibilityFailure(400,"INVALID_PROFILE_VISIBILITY_SEARCH");
  String[] order=sort==null?new String[0]:sort.split(",",-1);if(order.length!=2||!Arrays.asList("revision","occurredAt","policyVersion").contains(order[0])||!Arrays.asList("asc","desc").contains(order[1]))throw new ProfileVisibilityFailure(400,"INVALID_PROFILE_VISIBILITY_SEARCH");
  List<Map<String,Object>> items=new ArrayList<>();for(ProfileVisibilityEvent event:repository.history(page,size,query,policy,order[0],order[1].equals("desc"))){
   Map<String,Object> item=new LinkedHashMap<>();item.put("eventId",event.getEventId());item.put("revision",event.getRevision());item.put("visibleFields",event.getVisibleFields());item.put("policyVersion",event.getPolicyVersion());item.put("actorMemberId",event.getActorMemberId());item.put("occurredAt",event.getOccurredAt().getTime());items.add(item);
  }
  Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",repository.count(query,policy));result.put("page",page);result.put("size",size);return result;
 }
}
