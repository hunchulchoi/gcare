package kr.gcare.service;

import java.util.*;
public class CareDemandInput {
    public String addressDetail,regionCode,preferredPool,contactableTime,careType,writeStatus;
    public Long careStartAt,careEndAt,expectedRevision;
    public Boolean multiChildCare,cctvPresent;
    public List<String> childIds=new ArrayList<>();
}
