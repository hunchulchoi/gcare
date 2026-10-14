package kr.gcare.service;

public class VoucherCategoryFailure extends RuntimeException {
    private final int status;
    private final String code;
    public VoucherCategoryFailure(int status,String code){super(code);this.status=status;this.code=code;}
    public int getStatus(){return status;}
    public String getCode(){return code;}
}
