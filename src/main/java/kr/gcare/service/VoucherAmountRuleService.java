package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.voucher.*;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly=true)
public class VoucherAmountRuleService {
    private final VoucherAmountRuleRepository rules;
    private final VoucherCategoryRepository categories;
    private final AccessPolicy access;

    public VoucherAmountRuleService(VoucherAmountRuleRepository rules,VoucherCategoryRepository categories,AccessPolicy access) {
        this.rules=rules;this.categories=categories;this.access=access;
    }

    private String administrator(Authentication auth) {
        if(!access.hasRole(auth,"ADMIN")) throw new VoucherAmountRuleFailure(403,"ACCESS_DENIED");
        String actor=((MemberPrincipal)auth.getPrincipal()).getMemberId();
        if(actor.length()>255) throw new VoucherAmountRuleFailure(400,"INVALID_ADMINISTRATOR_ID");
        return actor;
    }

    private void code(String value) {
        if(value==null||!value.matches("[A-Za-z0-9_-]{1,64}")) throw new VoucherAmountRuleFailure(400,"INVALID_VOUCHER_CATEGORY_CODE");
    }

    private VoucherCategory requireCategory(String code,boolean lock) {
        code(code);
        VoucherCategory category=categories.find(code,lock);
        if(category==null) throw new VoucherAmountRuleFailure(404,"VOUCHER_CATEGORY_NOT_FOUND");
        return category;
    }

    private void amount(VoucherAmountRuleInput input) {
        if(input==null||input.amount==null||input.amount<=0L) throw new VoucherAmountRuleFailure(400,"INVALID_VOUCHER_AMOUNT");
    }

    private void page(int page,int size) {
        if(page<0||page>100000||size<1||size>100) throw new VoucherAmountRuleFailure(400,"INVALID_VOUCHER_AMOUNT_PAGE");
    }

    private String status(String value) {
        if(value==null||value.isEmpty()) return "STORED";
        if("STORED".equals(value)||"ARCHIVED".equals(value)||"ALL".equals(value)) return value;
        throw new VoucherAmountRuleFailure(400,"INVALID_VOUCHER_AMOUNT_STATUS");
    }

    @Transactional
    public Map<String,Object> append(Authentication auth,String categoryCode,VoucherAmountRuleInput input) {
        administrator(auth);
        amount(input);
        requireCategory(categoryCode,true);
        VoucherAmountRule rule=new VoucherAmountRule(categoryCode,rules.nextVersion(categoryCode),input.amount);
        rules.insert(rule);
        rules.flush();
        return view(rule);
    }

    public Map<String,Object> detail(Authentication auth,String categoryCode,String amountRuleId) {
        administrator(auth);
        return view(requireRule(categoryCode,amountRuleId,false));
    }

    public Map<String,Object> list(Authentication auth,String categoryCode,int page,int size,String statusFilter) {
        administrator(auth);
        requireCategory(categoryCode,false);
        page(page,size);
        String status=status(statusFilter);
        List<Map<String,Object>> items=new ArrayList<>();
        for(VoucherAmountRule rule:rules.list(categoryCode,status,page,size)) items.add(view(rule));
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("items",items);
        value.put("total",rules.count(categoryCode,status));
        value.put("page",page);
        value.put("size",size);
        return value;
    }

    @Transactional
    public void archive(Authentication auth,String categoryCode,String amountRuleId) {
        administrator(auth);
        VoucherAmountRule rule=requireRule(categoryCode,amountRuleId,true);
        if(!rule.isActive()) return;
        rule.archive();
        rules.flush();
    }

    private VoucherAmountRule requireRule(String categoryCode,String amountRuleId,boolean lock) {
        code(categoryCode);
        if(amountRuleId==null||!amountRuleId.matches("[0-9a-fA-F-]{36}")) throw new VoucherAmountRuleFailure(404,"VOUCHER_AMOUNT_RULE_NOT_FOUND");
        VoucherAmountRule rule=rules.find(amountRuleId,lock);
        if(rule==null||!categoryCode.equals(rule.getCategoryCode())) throw new VoucherAmountRuleFailure(404,"VOUCHER_AMOUNT_RULE_NOT_FOUND");
        return rule;
    }

    private Map<String,Object> view(VoucherAmountRule rule) {
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("amountRuleId",rule.getAmountRuleId());
        value.put("categoryCode",rule.getCategoryCode());
        value.put("amountVersion",rule.getAmountVersion());
        value.put("amount",rule.getAmount());
        value.put("status",rule.getStatus());
        value.put("createdAt",rule.getCreatedAt());
        value.put("archivedAt",rule.getArchivedAt());
        value.put("effectiveForClaims",false);
        return value;
    }
}
