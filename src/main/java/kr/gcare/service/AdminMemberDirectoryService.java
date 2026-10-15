package kr.gcare.service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.nio.charset.StandardCharsets;
import kr.gcare.persistence.directory.AdminMemberDirectoryRepository;
import kr.gcare.persistence.voucher.VoucherEligibleUser;
import kr.gcare.security.AccessPolicy;
import kr.gcare.security.MemberDirectory;
import kr.gcare.security.MemberRole;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin member directory: registered members (from the {@link MemberDirectory}) united with profile / demand authors.
 * Authors and directory matches are merged and paged in memory because the two sources live in different stores.
 */
@Service @Transactional(readOnly=true)
public class AdminMemberDirectoryService {
    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    private final AdminMemberDirectoryRepository repository;private final AccessPolicy access;private final MemberDirectory directory;
    public AdminMemberDirectoryService(AdminMemberDirectoryRepository repository,AccessPolicy access,MemberDirectory directory){this.repository=repository;this.access=access;this.directory=directory;}

    public Map<String,Object> list(Authentication auth,boolean caregiver,String query,String sort,boolean nameFilterPresent,int page,int size) {
        administrator(auth);
        if(nameFilterPresent)throw new AdminMemberDirectoryFailure(400,"INVALID_ADMIN_DIRECTORY_FILTER");
        String[] order=sort.split(",",-1);
        if(!text(query,64)||page<0||page>1000000||size<1||size>100||order.length!=2||!Arrays.asList("memberId","updatedAt").contains(order[0])
            ||!Arrays.asList("asc","desc").contains(order[1]))throw new AdminMemberDirectoryFailure(400,"INVALID_ADMIN_DIRECTORY_SEARCH");
        String lower=query.toLowerCase(Locale.ROOT);
        Set<String> matched=new HashSet<>();
        for(MemberDirectory.Entry entry:directory.search(caregiver?MemberRole.CAREGIVER:MemberRole.USER,query))matched.add(entry.getMemberId());
        Map<String,Object[]> members=new HashMap<>();
        for(Object[] row:caregiver?repository.caregiverAuthors():repository.careUserAuthors()) {
            String id=(String)row[0];
            if(id.toLowerCase(Locale.ROOT).startsWith(lower)||matched.contains(id))members.put(id,row);
        }
        for(String id:matched)if(!members.containsKey(id))members.put(id,null);
        final int updatedIndex=3;
        List<String> ids=new ArrayList<>(members.keySet());
        final boolean descending="desc".equals(order[1]),byUpdated="updatedAt".equals(order[0]);
        Collections.sort(ids,new Comparator<String>(){@Override public int compare(String a,String b){
            int result=byUpdated?Long.compare(time(members.get(a),updatedIndex),time(members.get(b),updatedIndex)):a.compareTo(b);
            if(descending)result=-result;return result!=0?result:a.compareTo(b);}});
        int from=(int)Math.min((long)page*size,ids.size());
        List<String> pageIds=ids.subList(from,Math.min(ids.size(),from+size));
        Map<String,Object[]> counts=new HashMap<>();
        for(Object[] row:caregiver?repository.submissions(pageIds):repository.children(pageIds))counts.put((String)row[0],row);
        Map<String,MemberDirectory.Entry> names=directory.findAll(pageIds);
        List<Map<String,Object>> items=new ArrayList<>();
        for(String id:pageIds) {
            Object[] row=members.get(id),count=counts.get(id);MemberDirectory.Entry entry=names.get(id);
            Map<String,Object> item=new LinkedHashMap<>();item.put("memberId",id);
            item.put("displayName",entry==null?null:entry.getDisplayName());item.put("enabled",entry==null?null:entry.isEnabled());
            if(caregiver) {
                item.put("profileId",row==null?null:row[1]);item.put("revision",row==null?null:row[2]);item.put("updatedAt",row==null?null:row[3]);
                item.put("submissionCount",count==null?0L:count[1]);item.put("latestSubmittedAt",count==null?null:count[2]);
            }else {
                item.put("demandCount",row==null?0L:row[1]);item.put("activeDemandCount",row==null?0L:row[2]);item.put("updatedAt",row==null?null:row[3]);
                item.put("childCount",count==null?0L:count[1]);item.put("activeChildCount",count==null?0L:count[2]);
            }
            items.add(item);
        }
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);
        result.put("total",(long)ids.size());result.put("page",page);result.put("size",size);
        result.put("source",caregiver?"ACCOUNTS_AND_PROFILE_WORKING":"ACCOUNTS_AND_CARE_DEMANDS");result.put("memberDirectoryAvailable",true);result.put("nameSearchAvailable",true);return result;
    }

    /** Read-only summary of one member with links to the admin pages that hold the full records. */
    public Map<String,Object> detail(Authentication auth,boolean caregiver,String memberId) {
        administrator(auth);
        if(!text(memberId,255)||memberId.isEmpty())throw new AdminMemberDirectoryFailure(400,"INVALID_ADMIN_DIRECTORY_MEMBER");
        MemberRole role=caregiver?MemberRole.CAREGIVER:MemberRole.USER;
        MemberDirectory.Entry entry=directory.find(memberId);
        boolean registered=entry!=null&&entry.getRoles().contains(role);
        Object[] profile=caregiver?repository.profile(memberId):null,demands=caregiver?null:repository.demandSummary(memberId),children=caregiver?null:repository.childSummary(memberId);
        boolean authored=caregiver?profile!=null:number(demands[0])>0||number(children[0])>0;
        if(!registered&&!authored)throw new AdminMemberDirectoryFailure(404,"MEMBER_NOT_FOUND");
        Map<String,Object> result=new LinkedHashMap<>();result.put("memberId",memberId);
        result.put("displayName",entry==null?null:entry.getDisplayName());result.put("enabled",entry==null?null:entry.isEnabled());
        result.put("registered",registered);
        Map<String,Long> statuses=new TreeMap<>();long total=0;
        for(Object[] row:repository.matchStatuses(memberId,caregiver)){statuses.put((String)row[0],(Long)row[1]);total+=(Long)row[1];}
        Map<String,Object> matches=new LinkedHashMap<>();matches.put("total",total);matches.put("byStatus",statuses);
        Object[] reviews=repository.reviews(memberId,caregiver);
        Map<String,Object> reviewCounts=new LinkedHashMap<>();reviewCounts.put("count",number(reviews[0]));reviewCounts.put("completedCount",number(reviews[1]));
        List<Map<String,String>> links=new ArrayList<>();
        if(caregiver) {
            Map<String,Object> profileView=new LinkedHashMap<>();profileView.put("exists",profile!=null);
            profileView.put("profileId",profile==null?null:profile[0]);profileView.put("revision",profile==null?null:profile[1]);profileView.put("updatedAt",profile==null?null:profile[2]);
            Object[] submissions=repository.submissionSummary(memberId);Map<String,Object> submissionView=new LinkedHashMap<>();
            submissionView.put("count",number(submissions[0]));submissionView.put("latestSubmittedAt",submissions[1]);
            String today=LocalDate.now(SEOUL).toString();long current=0,expired=0,openEnded=0;String next=null;
            for(String validTo:repository.currentApprovalExpiries(memberId)) {
                current++;
                if(validTo==null)openEnded++;else if(validTo.compareTo(today)<0)expired++;else if(next==null||validTo.compareTo(next)<0)next=validTo;
            }
            Map<String,Object> review=new LinkedHashMap<>();review.put("currentApprovalCount",current);review.put("openEndedCount",openEnded);
            review.put("expiredCount",expired);review.put("nextExpiry",next);
            Object[] published=repository.latestPublic(memberId);Map<String,Object> publicView=new LinkedHashMap<>();
            publicView.put("published",published!=null);publicView.put("latestVersion",published==null?null:published[0]);publicView.put("publishedAt",published==null?null:published[1]);
            Map<String,Object> activity=new LinkedHashMap<>();activity.put("count",repository.activityReports(memberId));
            result.put("profile",profileView);result.put("submissions",submissionView);result.put("review",review);result.put("publicProfile",publicView);
            result.put("matchRequests",matches);result.put("activityReports",activity);result.put("satisfactionReviews",reviewCounts);
            link(links,"profileSubmissions","/admin/profile-submissions");link(links,"reviewExpiries","/admin/review-expiries");
            link(links,"matchRequests","/admin/match-requests");link(links,"activityReviews","/admin/activity-reviews");link(links,"notificationDispatches","/admin/notification-dispatches");
        }else {
            Map<String,Object> demandView=new LinkedHashMap<>();demandView.put("count",number(demands[0]));demandView.put("activeCount",number(demands[1]));
            Map<String,Object> childView=new LinkedHashMap<>();childView.put("count",number(children[0]));childView.put("activeCount",number(children[1]));
            VoucherEligibleUser user=repository.voucherEligibility(memberId);Map<String,Object> voucher=new LinkedHashMap<>();voucher.put("registered",user!=null);
            voucher.put("status",user==null?null:user.getEligibilityStatus());voucher.put("categoryCode",user==null?null:user.getCategoryCode());
            voucher.put("validFrom",user==null||user.getValidFrom()==null?null:user.getValidFrom().toString());voucher.put("validTo",user==null||user.getValidTo()==null?null:user.getValidTo().toString());
            voucher.put("eligibleToday",user!=null&&user.isEligibleOn(LocalDate.now(SEOUL)));
            result.put("demands",demandView);result.put("children",childView);result.put("matchRequests",matches);result.put("satisfactionReviews",reviewCounts);result.put("voucher",voucher);
            link(links,"matchRequests","/admin/match-requests");link(links,"activityReviews","/admin/activity-reviews");
            link(links,"voucherEligibleUsers","/admin/voucher-eligible-users");link(links,"voucherClaims","/admin/voucher-claims");
        }
        result.put("links",links);return result;
    }

    private void administrator(Authentication auth){if(!access.hasRole(auth,"ADMIN"))throw new AdminMemberDirectoryFailure(403,"ACCESS_DENIED");}
    private static boolean text(String value,int max){return value!=null&&value.length()<=max&&StandardCharsets.UTF_8.newEncoder().canEncode(value)&&value.chars().noneMatch(Character::isISOControl);}
    private static long number(Object value){return value==null?0L:((Number)value).longValue();}
    private static long time(Object[] row,int index){return row==null||row[index]==null?Long.MIN_VALUE:((Date)row[index]).getTime();}
    private static void link(List<Map<String,String>> links,String rel,String path){Map<String,String> link=new LinkedHashMap<>();link.put("rel",rel);link.put("path",path);links.add(link);}
}
