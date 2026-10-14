package kr.gcare.service;

public class VoucherEligibleUserFailure extends RuntimeException {
    private static final long serialVersionUID=1L;
    private final int status; private final String code;
    public VoucherEligibleUserFailure(int status,String code){this.status=status;this.code=code;}
    public int getStatus(){return status;}
    public String getCode(){return code;}
}
