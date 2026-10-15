package kr.gcare.service;

import java.util.Date;
import kr.gcare.persistence.match.MatchRequest;
import kr.gcare.persistence.voucher.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Interim default: a fixed amount per usage from the newest non-archived rule of the category at submission (not the usage date). */
@Component
public class DefaultVoucherAmountPolicy implements VoucherAmountPolicy {
    private final VoucherClaimRepository repository;
    public DefaultVoucherAmountPolicy(VoucherClaimRepository repository){this.repository=repository;}
    @Override @Transactional(readOnly=true) public VoucherAmountRule ruleFor(String categoryCode,Date submittedAt){return repository.latestRule(categoryCode);}
    @Override public long lineAmount(VoucherAmountRule rule,MatchRequest usage){return rule.getAmount();}
}
