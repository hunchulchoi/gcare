package kr.gcare.service;

public class VoucherAccountFailure extends RuntimeException {
    private static final long serialVersionUID=1L;
    private final int status; private final String code;
    public VoucherAccountFailure(int status,String code){super(code);this.status=status;this.code=code;}
    public int getStatus(){return status;}
    public String getCode(){return code;}
}
