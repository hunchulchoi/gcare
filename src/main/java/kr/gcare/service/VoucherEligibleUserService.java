package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.voucher.*;
import kr.gcare.security.*;
import kr.gcare.support.BoundedMultipart;
import kr.gcare.support.FileTransferResponses;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional(readOnly=true)
public class VoucherEligibleUserService {
    static final long MAX_UPLOAD_BYTES=262144L;
    private final VoucherEligibleUserRepository repository;
    private final VoucherCategoryRepository categories;
    private final AccessPolicy access;

    public VoucherEligibleUserService(VoucherEligibleUserRepository repository,VoucherCategoryRepository categories,AccessPolicy access) {
        this.repository=repository;this.categories=categories;this.access=access;
    }

    private String administrator(Authentication auth) {
        if(!access.hasRole(auth,"ADMIN")) throw new VoucherEligibleUserFailure(403,"ACCESS_DENIED");
        String actor=((MemberPrincipal)auth.getPrincipal()).getMemberId();
        if(actor.length()>255) throw new VoucherEligibleUserFailure(400,"INVALID_ADMINISTRATOR_ID");
        return actor;
    }

    private String memberId(String value) {
        if(value==null||value.trim().isEmpty()) throw new VoucherEligibleUserFailure(400,"REQUIRED_ELIGIBLE_FIELD");
        String memberId=value.trim();
        if(!memberId.matches("[A-Za-z0-9][A-Za-z0-9._@:-]{0,254}")) throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_MEMBER_ID");
        return memberId;
    }

    private String categoryCode(String value) {
        if(value==null||value.trim().isEmpty()) throw new VoucherEligibleUserFailure(400,"REQUIRED_ELIGIBLE_FIELD");
        String code=value.trim();
        if(!code.matches("[A-Za-z0-9_-]{1,64}")) throw new VoucherEligibleUserFailure(400,"INVALID_VOUCHER_CATEGORY_CODE");
        return code;
    }

    private void requireStoredCategory(String code) {
        VoucherCategory category=categories.find(code,true);
        if(category==null||!category.isActive()) throw new VoucherEligibleUserFailure(404,"VOUCHER_CATEGORY_NOT_FOUND");
    }

    private Map<String,Object> view(VoucherEligibleUser user) {
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("memberId",user.getMemberId());
        value.put("categoryCode",user.getCategoryCode());
        value.put("eligibilityStatus",user.getEligibilityStatus());
        value.put("approvedAt",user.getApprovedAt().getTime());
        return value;
    }

    public Map<String,Object> list(Authentication auth,int page,int size,String query,String categoryCode,String sort) {
        administrator(auth);
        if(page<0||page>1000000||size<1||size>100) throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_PAGE");
        String q=query==null?"":query.trim();
        if(q.length()>255) throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_SEARCH");
        String category=categoryCode==null?"":categoryCode.trim();
        if(!category.isEmpty()&&!category.matches("[A-Za-z0-9_-]{1,64}")) throw new VoucherEligibleUserFailure(400,"INVALID_VOUCHER_CATEGORY_CODE");
        String[] parts=(sort==null||sort.trim().isEmpty()?"approvedAt,desc":sort.trim()).split(",",2);
        if(parts.length!=2) throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_SORT");
        String field=parts[0].trim();
        String direction=parts[1].trim().toLowerCase(Locale.ROOT);
        if(!"approvedAt".equals(field)&&!"memberId".equals(field)&&!"categoryCode".equals(field))
            throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_SORT");
        if(!"asc".equals(direction)&&!"desc".equals(direction)) throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_SORT");
        List<Map<String,Object>> items=new ArrayList<>();
        for(VoucherEligibleUser user:repository.list(q,category,field,"desc".equals(direction),page,size)) items.add(view(user));
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("items",items);
        value.put("total",repository.count(q,category));
        value.put("page",page);
        value.put("size",size);
        return value;
    }

    @Transactional
    public Map<String,Object> register(Authentication auth,VoucherEligibleUserInput input) {
        String actor=administrator(auth);
        if(input==null) throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_REQUEST");
        String memberId=memberId(input.memberId);
        String categoryCode=categoryCode(input.categoryCode);
        requireStoredCategory(categoryCode);
        if(repository.find(memberId,true)!=null) throw new VoucherEligibleUserFailure(409,"DUPLICATE_ELIGIBLE_USER");
        VoucherEligibleUser user=new VoucherEligibleUser(memberId,categoryCode);
        repository.insert(user);
        repository.event(new VoucherEligibleUserEvent(user,"REGISTER",actor));
        repository.flush();
        return view(user);
    }

    @Transactional
    public Map<String,Object> upload(Authentication auth,MultipartFile file) {
        String actor=administrator(auth);
        byte[] body;
        try { body=BoundedMultipart.read(file,MAX_UPLOAD_BYTES); }
        catch(BoundedMultipart.TooLarge failure){ throw new VoucherEligibleUserFailure(413,"ELIGIBLE_UPLOAD_TOO_LARGE"); }
        catch(BoundedMultipart.Unavailable failure){ throw new VoucherEligibleUserFailure(503,"ELIGIBLE_UPLOAD_UNAVAILABLE"); }
        List<List<String>> rows=FileTransferResponses.parseExcelCsv(body,true);
        if(rows.size()>1000) throw new VoucherEligibleUserFailure(400,"ELIGIBLE_UPLOAD_TOO_MANY_ROWS");
        int accepted=0;
        List<Map<String,Object>> errors=new ArrayList<>();
        for(int index=0;index<rows.size();index++){
            List<String> row=rows.get(index);
            int rowNumber=index+2;
            try {
                String memberId=memberId(cell(row,0));
                String categoryCode=categoryCode(cell(row,1));
                requireStoredCategory(categoryCode);
                if(repository.find(memberId,true)!=null) throw new VoucherEligibleUserFailure(409,"DUPLICATE_ELIGIBLE_USER");
                VoucherEligibleUser user=new VoucherEligibleUser(memberId,categoryCode);
                repository.insert(user);
                repository.event(new VoucherEligibleUserEvent(user,"UPLOAD",actor));
                repository.flush();
                accepted++;
            } catch(VoucherEligibleUserFailure failure) {
                Map<String,Object> error=new LinkedHashMap<>();
                error.put("row",rowNumber);
                error.put("code",failure.getCode());
                if(row!=null&&!row.isEmpty()) error.put("memberId",cell(row,0));
                errors.add(error);
            }
        }
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("accepted",accepted);
        value.put("rejected",errors.size());
        value.put("errors",errors);
        return value;
    }

    private static String cell(List<String> row,int index) {
        if(row==null||index>=row.size()||row.get(index)==null) return "";
        return row.get(index);
    }
}
