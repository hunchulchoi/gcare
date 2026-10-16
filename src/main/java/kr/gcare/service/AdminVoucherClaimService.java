package kr.gcare.service;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import kr.gcare.persistence.voucher.*;
import kr.gcare.persistence.voucher.AdminVoucherClaimRepository.Filter;
import kr.gcare.security.AccessPolicy;
import kr.gcare.security.SensitiveFieldCipher;
import org.springframework.core.env.Environment;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Administrator view of submitted voucher claims (ICARE-40): list with summary, detail with account snapshot and proof links, and the
 * CSV rows of the same filter. Read only; claim decisions and payouts are in {@link AdminVoucherClaimProcessingService}.
 *
 * <p>개발 가정 (no agreed policy yet): every claim status is listed; the summary counts all matching claims but leaves CANCELLED claims out of the item count and amount sum (they are reported under {@code byStatus}); the category filter uses the claimant category stored on the claim header;
 * {@code q} matches the start of the claim id; the export has one row per claim item and at most {@value #DEFAULT_EXPORT_MAX_ROWS} rows
 * (property {@code gcare.voucher-claim.export-max-rows}), more is refused with 413 instead of truncating; the export adds the paid date and paid amount of the effective payout (empty without a payout; CANCELLED claims stay in the export with their status); the export holds masked account
 * values only (the full account number for payout belongs to ICARE-41); the review text and activity report are not joined.
 */
@Service @Transactional(readOnly=true)
public class AdminVoucherClaimService {
    public static final int DEFAULT_EXPORT_MAX_ROWS=10000;
    public static final String INVALID_SEARCH="INVALID_ADMIN_VOUCHER_CLAIM_SEARCH";
    public static final ZoneId ZONE=ZoneId.of("Asia/Seoul");
    private static final String UUID_PATTERN="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final List<String> STATUSES=Arrays.asList(VoucherClaim.SUBMITTED,VoucherClaim.CANCELLED,VoucherClaim.APPROVED,VoucherClaim.REJECTED,VoucherClaim.PAID);
    private static final Map<String,String> SORTS=new HashMap<>();
    static{SORTS.put("submittedAt","submittedAt");SORTS.put("totalAmount","totalAmount");SORTS.put("itemCount","itemCount");}
    public static final List<String> EXPORT_HEADERS=Collections.unmodifiableList(Arrays.asList("claimId","submittedAt","memberId","claimStatus","categoryCode",
        "claimTotalAmount","matchRequestId","caregiverId","careStartAt","careEndAt","itemCategoryCode","amountVersion","lineAmount","accountVersionNo","bankCode","maskedAccountNumber","maskedHolderName","paidOn","paidAmount"));

    @org.springframework.beans.factory.annotation.Autowired private kr.gcare.persistence.voucher.VoucherCategoryRepository categories;
    @org.springframework.beans.factory.annotation.Autowired private MemberLabels labels;
    private final AdminVoucherClaimRepository repository;private final VoucherAccountProofs proofs;private final AccessPolicy access;
    private final SensitiveFieldCipher cipher;private final Environment environment;private final VoucherPayoutViews payoutViews;
    public AdminVoucherClaimService(AdminVoucherClaimRepository repository,VoucherAccountProofs proofs,AccessPolicy access,SensitiveFieldCipher cipher,Environment environment,VoucherPayoutViews payoutViews) {
        this.repository=repository;this.proofs=proofs;this.access=access;this.cipher=cipher;this.environment=environment;this.payoutViews=payoutViews;
    }

    public Map<String,Object> list(Authentication auth,String status,Long from,Long to,String memberId,String categoryCode,String q,String sort,int page,int size) {
        requireAdmin(auth);
        Filter filter=filter(status,from,to,memberId,categoryCode,q);
        String[] order=sort==null?new String[0]:sort.split(",",-1);
        if(page<0||page>1000000||size<1||size>100||order.length!=2||!SORTS.containsKey(order[0])||!Arrays.asList("asc","desc").contains(order[1]))throw invalid();
        List<Map<String,Object>> items=new ArrayList<>();
        List<VoucherClaim> pageClaims=repository.claims(filter,SORTS.get(order[0]),"asc".equals(order[1]),page,size);
        Set<String> memberIds=new HashSet<>();for(VoucherClaim claim:pageClaims)memberIds.add(claim.getMemberId());
        Map<String,String> memberNames=labels.names(memberIds);Map<String,String> categoryNames=new HashMap<>();
        for(VoucherClaim claim:pageClaims) {
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("claimId",claim.getClaimId());item.put("memberId",claim.getMemberId());item.put("memberName",memberNames.get(claim.getMemberId()));item.put("status",claim.getStatus());item.put("submittedAt",claim.getSubmittedAt().getTime());
            item.put("categoryCode",claim.getCategoryCode());item.put("categoryName",categoryNames.computeIfAbsent(claim.getCategoryCode(),this::categoryName));item.put("itemCount",claim.getItemCount());item.put("totalAmount",claim.getTotalAmount());
            items.add(item);
        }
        Map<String,long[]> byStatus=repository.summaryByStatus(filter);
        long claims=0,itemCount=0,amount=0;
        Map<String,Object> statuses=new LinkedHashMap<>();
        for(String name:STATUSES) {
            long[] row=byStatus.containsKey(name)?byStatus.get(name):new long[3];
            Map<String,Object> entry=new LinkedHashMap<>();entry.put("claimCount",row[0]);entry.put("itemCount",row[1]);entry.put("amountSum",row[2]);statuses.put(name,entry);
            claims+=row[0];
            if(!VoucherClaim.CANCELLED.equals(name)){itemCount+=row[1];amount+=row[2];}
        }
        Map<String,Object> summary=new LinkedHashMap<>();summary.put("claimCount",claims);summary.put("itemCount",itemCount);summary.put("amountSum",amount);summary.put("byStatus",statuses);
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("items",items);result.put("total",claims);result.put("page",page);result.put("size",size);result.put("summary",summary);
        return result;
    }

    private String categoryName(String code) {
        kr.gcare.persistence.voucher.VoucherCategory category=code==null?null:categories.find(code,false);
        return category==null?null:category.getName();
    }

    public Map<String,Object> detail(Authentication auth,String claimId) {
        requireAdmin(auth);
        if(claimId==null||!claimId.matches(UUID_PATTERN))throw new VoucherClaimFailure(400,"INVALID_ADMIN_VOUCHER_CLAIM_ID");
        VoucherClaim claim=repository.claim(claimId);
        if(claim==null)throw new VoucherClaimFailure(404,"VOUCHER_CLAIM_NOT_FOUND");
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("claimId",claim.getClaimId());result.put("memberId",claim.getMemberId());result.put("status",claim.getStatus());result.put("submittedAt",claim.getSubmittedAt().getTime());
        result.put("categoryCode",claim.getCategoryCode());result.put("categoryName",categoryName(claim.getCategoryCode()));result.put("eligibleValidFrom",claim.getEligibleValidFrom()==null?null:claim.getEligibleValidFrom().toString());
        result.put("eligibleValidTo",claim.getEligibleValidTo()==null?null:claim.getEligibleValidTo().toString());result.put("eligibleCheckedOn",claim.getEligibleCheckedOn().toString());
        result.put("itemCount",claim.getItemCount());result.put("totalAmount",claim.getTotalAmount());
        result.put("memberName",labels.names(Collections.singleton(claim.getMemberId())).get(claim.getMemberId()));
        List<Map<String,Object>> items=new ArrayList<>();
        List<VoucherClaimItem> claimItems=repository.items(claimId);
        Set<String> caregiverIds=new HashSet<>();for(VoucherClaimItem item:claimItems)caregiverIds.add(item.getCaregiverId());
        Map<String,String> caregiverNames=labels.names(caregiverIds);
        for(VoucherClaimItem item:claimItems) {
            Map<String,Object> row=new LinkedHashMap<>();
            row.put("matchRequestId",item.getMatchRequestId());row.put("caregiverId",item.getCaregiverId());row.put("caregiverName",caregiverNames.get(item.getCaregiverId()));row.put("careStartAt",item.getCareStartAt());row.put("careEndAt",item.getCareEndAt());
            row.put("categoryCode",item.getCategoryCode());row.put("categoryName",categoryName(item.getCategoryCode()));row.put("amountRuleId",item.getAmountRuleId());row.put("amountVersion",item.getAmountVersion());row.put("lineAmount",item.getLineAmount());
            items.add(row);
        }
        result.put("items",items);
        result.put("decidedAt",claim.getDecidedAt()==null?null:claim.getDecidedAt().getTime());
        result.put("rejectReason",claim.getRejectReason()==null?null:cipher.decrypt(claim.getRejectReason(),claim.getClaimId(),claim.getMemberId(),AdminVoucherClaimProcessingService.REJECT_FIELD));
        List<VoucherPayout> history=repository.payouts(claimId);
        List<Map<String,Object>> payouts=new ArrayList<>();
        for(int i=0;i<history.size();i++)payouts.add(payoutViews.view(history.get(i),claim.getMemberId(),i==history.size()-1));
        result.put("payouts",payouts);
        result.put("payout",payoutViews.summary(history.isEmpty()?null:history.get(history.size()-1),claim.getTotalAmount()));
        VoucherAccountVersion version=repository.version(claim.getAccountVersionId());
        Map<String,Object> account=new LinkedHashMap<>();
        if(version!=null) {
            String[] masked=masked(version,claim.getMemberId());
            account.put("versionNo",version.getVersionNo());account.put("bankCode",version.getBankCode());account.put("maskedAccountNumber",masked[0]);account.put("maskedHolderName",masked[1]);
            account.put("consentDocVersion",version.getConsentDocVersion());account.put("createdAt",version.getCreatedAt().getTime());
            List<Map<String,Object>> list=new ArrayList<>();
            for(VoucherAccountProof proof:repository.proofs(version.getVersionId())) {
                Map<String,Object> view=proofs.view(proof);
                view.put("downloadable",VoucherAccountProof.CLEAN.equals(proof.getScanStatus()));
                view.put("downloadUrl","/api/admin/voucher-accounts/"+claim.getMemberId()+"/proofs/"+proof.getProofId()+"/content");
                list.add(view);
            }
            account.put("proofs",list);
        }
        result.put("account",version==null?null:account);
        Map<String,Object> notes=new LinkedHashMap<>();notes.put("subjectType","VOUCHER_CLAIM");notes.put("subjectId",claimId);result.put("workNotes",notes);
        return result;
    }

    /** One CSV row per claim item for exactly the list filter. Refuses (413) instead of truncating when over the row limit. */
    public List<List<String>> exportRows(Authentication auth,String status,Long from,Long to,String memberId,String categoryCode,String q) {
        requireAdmin(auth);
        Filter filter=filter(status,from,to,memberId,categoryCode,q);
        Integer configured=environment.getProperty("gcare.voucher-claim.export-max-rows",Integer.class);
        int limit=configured==null||configured<1?DEFAULT_EXPORT_MAX_ROWS:configured;
        if(repository.countItems(filter)>limit)throw new VoucherClaimFailure(413,"VOUCHER_CLAIM_EXPORT_TOO_LARGE");
        DateTimeFormatter time=DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX").withZone(ZONE);
        Map<String,String[]> accounts=new HashMap<>();
        Map<String,VoucherPayout> payouts=repository.effectivePayouts(filter);
        List<List<String>> rows=new ArrayList<>();
        for(Object[] pair:repository.exportRows(filter)) {
            VoucherClaim claim=(VoucherClaim)pair[0];VoucherClaimItem item=(VoucherClaimItem)pair[1];
            VoucherAccountVersion version=repository.version(claim.getAccountVersionId());
            String[] masked=version==null?new String[]{"",""}:accounts.computeIfAbsent(version.getVersionId(),id->masked(version,claim.getMemberId()));
            VoucherPayout payout=payouts.get(claim.getClaimId());
            rows.add(Arrays.asList(claim.getClaimId(),time.format(claim.getSubmittedAt().toInstant()),claim.getMemberId(),claim.getStatus(),claim.getCategoryCode(),
                String.valueOf(claim.getTotalAmount()),item.getMatchRequestId(),item.getCaregiverId(),time.format(Instant.ofEpochMilli(item.getCareStartAt())),
                time.format(Instant.ofEpochMilli(item.getCareEndAt())),item.getCategoryCode(),String.valueOf(item.getAmountVersion()),String.valueOf(item.getLineAmount()),
                version==null?"":String.valueOf(version.getVersionNo()),version==null?"":version.getBankCode(),masked[0],masked[1],payout==null?"":payout.getPaidOn().toString(),payout==null?"":String.valueOf(payout.getAmount())));
        }
        for(List<String> row:rows)for(int i=0;i<row.size();i++)row.set(i,spreadsheetSafe(row.get(i)));
        return rows;
    }

    /** Excel and similar tools run cells that start with these characters as formulas; a leading apostrophe makes them plain text. */
    static String spreadsheetSafe(String value) {
        if(value==null||value.isEmpty())return "";
        char first=value.charAt(0);
        return first=='='||first=='+'||first=='-'||first=='@'||first=='\t'||first=='\r'?"'"+value:value;
    }

    private String[] masked(VoucherAccountVersion version,String owner) {
        return new String[]{VoucherAccountService.maskAccount(cipher.decrypt(version.getAccountNumber(),version.getVersionId(),owner,VoucherAccountService.ACCOUNT_FIELD)),
            VoucherAccountService.maskName(cipher.decrypt(version.getHolderName(),version.getVersionId(),owner,VoucherAccountService.HOLDER_FIELD))};
    }

    private Filter filter(String status,Long from,Long to,String memberId,String categoryCode,String q) {
        Filter filter=new Filter();
        if(!blank(status)){if(!STATUSES.contains(status))throw invalid();filter.status=status;}
        if(!blank(memberId)){if(memberId.length()>255)throw invalid();filter.memberId=memberId;}
        if(!blank(categoryCode)){if(categoryCode.length()>64)throw invalid();filter.categoryCode=categoryCode;}
        if(!blank(q)){if(q.length()>36||!q.matches("[A-Za-z0-9-]+"))throw invalid();filter.idPrefix=q.toLowerCase(Locale.ROOT)+"%";}
        if(invalidDate(from)||invalidDate(to)||from!=null&&to!=null&&from>=to)throw invalid();
        filter.from=from;filter.to=to;
        return filter;
    }
    private static boolean blank(String value){return value==null||value.isEmpty();}
    private static boolean invalidDate(Long value){return value!=null&&(value<-62135596800000L||value>253402300799999L);}
    private static VoucherClaimFailure invalid(){return new VoucherClaimFailure(400,INVALID_SEARCH);}
    private void requireAdmin(Authentication auth){if(!access.hasRole(auth,"ADMIN"))throw new VoucherClaimFailure(403,"ACCESS_DENIED");}
}
