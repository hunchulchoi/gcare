package kr.gcare.service;

import java.util.*;
import java.nio.charset.StandardCharsets;
import kr.gcare.persistence.directory.AdminMemberDirectoryRepository;
import kr.gcare.security.AccessPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional(readOnly=true)
public class AdminMemberDirectoryService {
    private final AdminMemberDirectoryRepository repository;private final AccessPolicy access;
    public AdminMemberDirectoryService(AdminMemberDirectoryRepository repository,AccessPolicy access){this.repository=repository;this.access=access;}
    public Map<String,Object> list(Authentication auth,boolean caregiver,String query,String sort,boolean nameFilterPresent,int page,int size) {
        if(!access.hasRole(auth,"ADMIN"))throw new AdminMemberDirectoryFailure(403,"ACCESS_DENIED");
        if(nameFilterPresent)throw new AdminMemberDirectoryFailure(400,"INVALID_ADMIN_DIRECTORY_FILTER");
        String[] order=sort.split(",",-1);
        if(query.length()>64||!StandardCharsets.UTF_8.newEncoder().canEncode(query)||query.chars().anyMatch(Character::isISOControl)
            ||page<0||page>1000000||size<1||size>100||order.length!=2||!Arrays.asList("memberId","updatedAt").contains(order[0])
            ||!Arrays.asList("asc","desc").contains(order[1]))throw new AdminMemberDirectoryFailure(400,"INVALID_ADMIN_DIRECTORY_SEARCH");
        List<Object[]> rows=caregiver?repository.caregivers(query,order[0],"desc".equals(order[1]),page,size)
            :repository.careUsers(query,order[0],"desc".equals(order[1]),page,size);
        List<String> owners=new ArrayList<>();for(Object[] row:rows)owners.add((String)row[0]);
        Map<String,Object[]> counts=new HashMap<>();
        for(Object[] row:caregiver?repository.submissions(owners):repository.children(owners))counts.put((String)row[0],row);
        List<Map<String,Object>> items=new ArrayList<>();
        for(Object[] row:rows) {
            Map<String,Object> item=new LinkedHashMap<>();item.put("memberId",row[0]);Object[] count=counts.get((String)row[0]);
            if(caregiver) {
                item.put("profileId",row[1]);item.put("revision",row[2]);item.put("updatedAt",row[3]);
                item.put("submissionCount",count==null?0L:count[1]);item.put("latestSubmittedAt",count==null?null:count[2]);
            }else {
                item.put("demandCount",row[1]);item.put("activeDemandCount",row[2]);item.put("updatedAt",row[3]);
                item.put("childCount",count==null?0L:count[1]);item.put("activeChildCount",count==null?0L:count[2]);
            }
            items.add(item);
        }
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);
        result.put("total",caregiver?repository.caregiverCount(query):repository.careUserCount(query));result.put("page",page);result.put("size",size);
        result.put("source",caregiver?"PROFILE_WORKING":"CARE_DEMAND_OWNERS");result.put("memberDirectoryAvailable",false);result.put("nameSearchAvailable",false);return result;
    }
}
