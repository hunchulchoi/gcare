package kr.gcare.service;

public class NextDayNoticeFailure extends RuntimeException {
    private final int status;private final String code;
    public NextDayNoticeFailure(int status,String code){this.status=status;this.code=code;}
    public int getStatus(){return status;}
    public String getCode(){return code;}
}
