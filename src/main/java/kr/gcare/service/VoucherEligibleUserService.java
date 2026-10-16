package kr.gcare.service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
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
    @org.springframework.beans.factory.annotation.Autowired private MemberLabels labels;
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

    private LocalDate date(String value,String code) {
        if(value==null||value.trim().isEmpty()) return null;
        try { return LocalDate.parse(value.trim()); }
        catch(DateTimeParseException failure) { throw new VoucherEligibleUserFailure(400,code); }
    }

    private void validity(LocalDate from,LocalDate to) {
        if(from!=null&&to!=null&&to.isBefore(from)) throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_VALIDITY");
    }

    private Map<String,Object> view(VoucherEligibleUser user) {
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("memberId",user.getMemberId());
        value.put("categoryCode",user.getCategoryCode());
        VoucherCategory category=categories.find(user.getCategoryCode(),false);
        value.put("categoryName",category==null?null:category.getName());
        value.put("eligibilityStatus",user.getEligibilityStatus());
        value.put("approvedAt",user.getApprovedAt().getTime());
        value.put("validFrom",user.getValidFrom()==null?null:user.getValidFrom().toString());
        value.put("validTo",user.getValidTo()==null?null:user.getValidTo().toString());
        value.put("revision",user.getRevision());
        value.put("updatedAt",user.getUpdatedAt().getTime());
        value.put("deletedAt",user.getDeletedAt()==null?null:user.getDeletedAt().getTime());
        return value;
    }

    /**
     * Gate for voucher features (ICARE-38/39). 개발 가정: validFrom/validTo are inclusive calendar dates
     * calendar dates, and callers pass the Asia/Seoul date of the use being checked; a null bound is open-ended;
     * deleted members are never eligible.
     */
    public boolean isEligible(String memberId,LocalDate at) {
        if(memberId==null||at==null) return false;
        VoucherEligibleUser user=repository.find(memberId,false);
        return user!=null&&user.isEligibleOn(at);
    }

    public Map<String,Object> detail(Authentication auth,String memberId) {
        administrator(auth);
        VoucherEligibleUser user=repository.find(memberId(memberId),false);
        if(user==null) throw new VoucherEligibleUserFailure(404,"ELIGIBLE_USER_NOT_FOUND");
        return view(user);
    }

    @Transactional
    public Map<String,Object> update(Authentication auth,String memberId,VoucherEligibleUserInput input) {
        String actor=administrator(auth);
        String id=memberId(memberId);
        if(input==null||input.expectedRevision==null||input.expectedRevision<0) throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_REQUEST");
        String categoryCode=categoryCode(input.categoryCode);
        LocalDate from=date(input.validFrom,"INVALID_ELIGIBLE_VALIDITY"),to=date(input.validTo,"INVALID_ELIGIBLE_VALIDITY");
        validity(from,to);
        VoucherEligibleUser user=repository.find(id,true);
        if(user==null) throw new VoucherEligibleUserFailure(404,"ELIGIBLE_USER_NOT_FOUND");
        if(user.isDeleted()) throw new VoucherEligibleUserFailure(409,"ELIGIBLE_USER_DELETED");
        long actual=user.getRevision(),expected=input.expectedRevision;
        boolean same=categoryCode.equals(user.getCategoryCode())&&Objects.equals(from,user.getValidFrom())&&Objects.equals(to,user.getValidTo());
        if(same&&(expected==actual||expected==actual-1)) return view(user);
        if(expected!=actual) throw new VoucherEligibleUserFailure(409,"ELIGIBLE_REVISION_CONFLICT");
        if(!categoryCode.equals(user.getCategoryCode())) requireStoredCategory(categoryCode);
        VoucherEligibleUser.Snapshot before=user.snapshot();
        user.change(categoryCode,from,to);
        repository.flush();
        repository.event(new VoucherEligibleUserEvent(user,"UPDATE",actor,before));
        repository.flush();
        return view(user);
    }

    @Transactional
    public void delete(Authentication auth,String memberId,long revision) {
        String actor=administrator(auth);
        String id=memberId(memberId);
        if(revision<0) throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_REVISION");
        VoucherEligibleUser user=repository.find(id,true);
        if(user==null) throw new VoucherEligibleUserFailure(404,"ELIGIBLE_USER_NOT_FOUND");
        long actual=user.getRevision();
        if(user.isDeleted()&&(revision==actual||revision==actual-1)) return;
        if(revision!=actual) throw new VoucherEligibleUserFailure(412,"ELIGIBLE_REVISION_CONFLICT");
        if(user.isDeleted()) throw new VoucherEligibleUserFailure(409,"ELIGIBLE_USER_DELETED");
        VoucherEligibleUser.Snapshot before=user.snapshot();
        user.delete();
        repository.flush();
        repository.event(new VoucherEligibleUserEvent(user,"DELETE",actor,before));
        repository.flush();
    }

    /** New member, or re-approval of a soft-deleted member; an active member is a duplicate. */
    private Map<String,Object> enroll(String actor,String action,String memberId,String categoryCode,LocalDate from,LocalDate to) {
        requireStoredCategory(categoryCode);
        VoucherEligibleUser user=repository.find(memberId,true);
        VoucherEligibleUser.Snapshot before=null;
        if(user==null){ user=new VoucherEligibleUser(memberId,categoryCode,from,to);repository.insert(user); }
        else if(user.isDeleted()){ before=user.snapshot();user.approve(categoryCode,from,to); }
        else throw new VoucherEligibleUserFailure(409,"DUPLICATE_ELIGIBLE_USER");
        repository.flush();
        repository.event(new VoucherEligibleUserEvent(user,action,actor,before));
        repository.flush();
        return view(user);
    }

    public Map<String,Object> list(Authentication auth,int page,int size,String query,String categoryCode,String status,String validOn,String sort) {
        administrator(auth);
        String state=status==null||status.trim().isEmpty()?VoucherEligibleUser.APPROVED:status.trim();
        if(!"ALL".equals(state)&&!VoucherEligibleUser.APPROVED.equals(state)&&!VoucherEligibleUser.DELETED.equals(state))
            throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_STATUS");
        LocalDate on=date(validOn,"INVALID_ELIGIBLE_VALIDITY");
        if(page<0||page>1000000||size<1||size>100) throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_PAGE");
        String q=query==null?"":query.trim();
        if(q.length()>255) throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_SEARCH");
        String category=categoryCode==null?"":categoryCode.trim();
        if(!category.isEmpty()&&!category.matches("[A-Za-z0-9_-]{1,64}")) throw new VoucherEligibleUserFailure(400,"INVALID_VOUCHER_CATEGORY_CODE");
        String[] parts=(sort==null||sort.trim().isEmpty()?"approvedAt,desc":sort.trim()).split(",",2);
        if(parts.length!=2) throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_SORT");
        String field=parts[0].trim();
        String direction=parts[1].trim().toLowerCase(Locale.ROOT);
        if(!"approvedAt".equals(field)&&!"memberId".equals(field)&&!"categoryCode".equals(field)&&!"validFrom".equals(field)&&!"validTo".equals(field))
            throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_SORT");
        if(!"asc".equals(direction)&&!"desc".equals(direction)) throw new VoucherEligibleUserFailure(400,"INVALID_ELIGIBLE_SORT");
        String dbStatus="ALL".equals(state)?"":state;
        List<Map<String,Object>> items=new ArrayList<>();
        for(VoucherEligibleUser user:repository.list(q,category,dbStatus,on,field,"desc".equals(direction),page,size)) items.add(view(user));
        Set<String> ids=new HashSet<>();for(Map<String,Object> item:items)ids.add((String)item.get("memberId"));
        Map<String,String> names=labels.names(ids);
        for(Map<String,Object> item:items)item.put("memberName",names.get(item.get("memberId")));
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("items",items);
        value.put("total",repository.count(q,category,dbStatus,on));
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
        LocalDate from=date(input.validFrom,"INVALID_ELIGIBLE_VALIDITY"),to=date(input.validTo,"INVALID_ELIGIBLE_VALIDITY");
        validity(from,to);
        return enroll(actor,"REGISTER",memberId,categoryCode,from,to);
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
                enroll(actor,"UPLOAD",memberId,categoryCode,null,null);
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
