package kr.gcare.service;

import java.util.*;

public class VoucherClaimFailure extends RuntimeException {
    private static final long serialVersionUID=1L;
    private final int status; private final String code; private final List<String> matchRequestIds;
    public VoucherClaimFailure(int status,String code){this(status,code,Collections.<String>emptyList());}
    public VoucherClaimFailure(int status,String code,Collection<String> matchRequestIds){
        super(code);this.status=status;this.code=code;this.matchRequestIds=Collections.unmodifiableList(new ArrayList<>(matchRequestIds));
    }
    public int getStatus(){return status;}
    public String getCode(){return code;}
    /** The caller's own usages that caused the failure; empty when not applicable. */
    public List<String> getMatchRequestIds(){return matchRequestIds;}
}
