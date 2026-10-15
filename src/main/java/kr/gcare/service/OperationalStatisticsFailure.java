package kr.gcare.service;

public class OperationalStatisticsFailure extends RuntimeException {
    private static final long serialVersionUID=1L;
    private final int status;private final String code;
    public OperationalStatisticsFailure(int status,String code){super(code);this.status=status;this.code=code;}
    public int getStatus(){return status;}
    public String getCode(){return code;}
}
