package kr.gcare.service;

import java.io.IOException;
import java.util.*;
import com.fasterxml.jackson.databind.*;
import kr.gcare.persistence.favorite.*;
import kr.gcare.persistence.profile.*;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * USER favorite caregiver list (ICARE-20). Development assumptions: only a caregiver that is currently approved and has a current public
 * profile can be added; a saved caregiver that later loses approval stays in the list as UNAVAILABLE without any profile field so the user
 * can remove it; one user may keep at most {@link #LIMIT} favorites. Add and remove are idempotent. Failures reuse {@link CaregiverPublicProfileFailure}.
 */
@Service @Transactional(readOnly=true)
public class FavoriteCaregiverService {
    public static final int LIMIT=100;
    private static final String ID_PATTERN="[A-Za-z0-9][A-Za-z0-9._@:-]{0,254}";
    private final FavoriteCaregiverRepository favorites;
    private final CaregiverApprovalService approval;
    private final CaregiverProfilePublicRepository publications;
    private final SensitiveFieldCipher cipher;
    private final AccessPolicy access;
    private final ConsentService consents;
    private final SatisfactionAggregateService satisfaction;
    @org.springframework.beans.factory.annotation.Autowired private MemberLabels labels;
    private final ObjectMapper json=new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    public FavoriteCaregiverService(FavoriteCaregiverRepository favorites,CaregiverApprovalService approval,CaregiverProfilePublicRepository publications,
            SensitiveFieldCipher cipher,AccessPolicy access,ConsentService consents,SatisfactionAggregateService satisfaction) {
        this.favorites=favorites;this.approval=approval;this.publications=publications;this.cipher=cipher;this.access=access;this.consents=consents;this.satisfaction=satisfaction;
    }

    @Transactional public Map<String,Object> add(Authentication auth,String caregiver) {
        String owner=owner(auth);requireId(caregiver);
        String submissionId=approval.currentApprovedSubmissionId(caregiver);
        if(caregiver.equals(owner)||submissionId==null||publications.latestForSubmission(submissionId)==null)throw new CaregiverPublicProfileFailure(404,"FAVORITE_CAREGIVER_NOT_FOUND");
        if(!favorites.exists(owner,caregiver)) {
            if(favorites.count(owner)>=LIMIT)throw new CaregiverPublicProfileFailure(409,"FAVORITE_LIMIT_REACHED");
            favorites.insert(new FavoriteCaregiver(UUID.randomUUID().toString(),owner,caregiver));
        }
        return state(caregiver,true);
    }
    @Transactional public void remove(Authentication auth,String caregiver) {
        String owner=owner(auth);requireId(caregiver);
        favorites.delete(owner,caregiver);
    }
    /** Identifiers the USER has saved, for marking search results. The caller has already checked role and consents. */
    public Set<String> savedIds(String owner){return favorites.caregiverIds(owner);}

    public Map<String,Object> list(Authentication auth,Map<String,String> params) {
        String owner=owner(auth);
        int page=integer(params.get("page"),0,0,1000000),size=integer(params.get("size"),20,1,100);
        String sort=params.get("sort");if(sort==null||sort.isEmpty())sort="createdAt,desc";
        if(!sort.matches("(createdAt|caregiverId),(asc|desc)"))throw new CaregiverPublicProfileFailure(400,"INVALID_FAVORITE_SORT");
        String status=params.get("status"),q=params.get("q");
        if(status!=null&&!status.isEmpty()&&!status.equals("AVAILABLE")&&!status.equals("UNAVAILABLE"))throw new CaregiverPublicProfileFailure(400,"INVALID_FAVORITE_FILTER");
        if(q!=null&&q.length()>100)throw new CaregiverPublicProfileFailure(400,"INVALID_FAVORITE_FILTER");
        List<FavoriteCaregiver> saved=favorites.forMember(owner);
        Map<String,CaregiverApprovalService.Approval> approved=approval.currentApprovals();
        Set<String> submissions=new HashSet<>();
        for(FavoriteCaregiver favorite:saved){CaregiverApprovalService.Approval a=approved.get(favorite.getCaregiverId());if(a!=null)submissions.add(a.getSubmissionId());}
        Map<String,CaregiverProfilePublic> latest=publications.latestForSubmissions(submissions);
        List<Map<String,Object>> rows=new ArrayList<>();
        String needle=q==null?"":q.trim().toLowerCase(Locale.ROOT);
        List<String> savedIds=new ArrayList<>();for(FavoriteCaregiver favorite:saved)savedIds.add(favorite.getCaregiverId());
        Map<String,String> names=labels.names(savedIds);int ordinal=0;
        for(FavoriteCaregiver favorite:saved) {
            String id=favorite.getCaregiverId();
            String label=MemberLabels.label(names.get(id),"돌보미",++ordinal);
            if(!needle.isEmpty()&&!label.toLowerCase(Locale.ROOT).contains(needle))continue;
            CaregiverApprovalService.Approval a=approved.get(id);CaregiverProfilePublic publication=a==null?null:latest.get(a.getSubmissionId());
            boolean available=publication!=null;
            if(status!=null&&!status.isEmpty()&&available!=status.equals("AVAILABLE"))continue;
            Map<String,Object> item=new LinkedHashMap<>();item.put("caregiverId",id);item.put("displayLabel",label);item.put("createdAt",favorite.getCreatedAt().getTime());
            item.put("status",available?"AVAILABLE":"UNAVAILABLE");
            if(available) {
                item.put("fields",read(cipher.decrypt(publication.getFields(),publication.getPublicId(),id,"publicProfileFields")));
                Map<String,Object> badge=new LinkedHashMap<>();badge.put("validUntil",a.getValidUntil());item.put("approval",badge);
            }
            rows.add(item);
        }
        String field=sort.substring(0,sort.indexOf(','));boolean descending=sort.endsWith(",desc");
        Comparator<Map<String,Object>> byId=(x,y)->((String)x.get("caregiverId")).compareTo((String)y.get("caregiverId"));
        Comparator<Map<String,Object>> primary="createdAt".equals(field)?(x,y)->Long.compare((Long)x.get("createdAt"),(Long)y.get("createdAt")):byId;
        Collections.sort(rows,(descending?primary.reversed():primary).thenComparing(byId));
        List<Map<String,Object>> pageRows=rows.subList(Math.min(rows.size(),page*size),Math.min(rows.size(),page*size+size));
        List<String> shown=new ArrayList<>();for(Map<String,Object> row:pageRows)if("AVAILABLE".equals(row.get("status")))shown.add((String)row.get("caregiverId"));
        Map<String,SatisfactionSummary> summaries=satisfaction.summaries(shown);
        for(Map<String,Object> row:pageRows)if(summaries.containsKey(row.get("caregiverId")))row.put("satisfaction",summaries.get(row.get("caregiverId")).toView());
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("items",pageRows);result.put("total",rows.size());
        result.put("page",page);result.put("size",size);result.put("limit",LIMIT);result.put("savedCount",saved.size());
        return result;
    }

    private String owner(Authentication auth) {
        if(!access.hasRole(auth,"USER"))throw new CaregiverPublicProfileFailure(403,"ACCESS_DENIED");
        consents.requireRequiredConsents(auth);
        return ((MemberPrincipal)auth.getPrincipal()).getMemberId();
    }
    private void requireId(String caregiver) {
        if(caregiver==null||!caregiver.matches(ID_PATTERN))throw new CaregiverPublicProfileFailure(400,"INVALID_CAREGIVER_IDENTIFIER");
    }
    private Map<String,Object> state(String caregiver,boolean favorite){Map<String,Object> result=new LinkedHashMap<>();result.put("caregiverId",caregiver);result.put("favorite",favorite);return result;}
    private int integer(String value,int fallback,int min,int max) {
        if(value==null||value.isEmpty())return fallback;
        try{int number=Integer.parseInt(value);if(number<min||number>max)throw new NumberFormatException();return number;}
        catch(NumberFormatException failure){throw new CaregiverPublicProfileFailure(400,"INVALID_FAVORITE_PAGE");}
    }
    private Map<String,Object> read(String content) {
        try{return json.readValue(content,Map.class);}catch(IOException failure){throw new CaregiverPublicProfileFailure(503,"PUBLIC_PROFILE_STORAGE_UNAVAILABLE");}
    }
}
