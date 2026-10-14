package kr.gcare.service;

public class VoucherAmountRuleFailure extends RuntimeException {
    private final int status;
    private final String code;
    public VoucherAmountRuleFailure(int status,String code){super(code);this.status=status;this.code=code;}
    public int getStatus(){return status;}
    public String getCode(){return code;}
}
