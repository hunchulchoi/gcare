package kr.gcare.service;

import java.math.BigDecimal;
import java.util.*;

public class CaregiverProfileInput {
    public String gender;
    public String birthYearMonth;
    public List<String> qualifications=new ArrayList<>();
    public List<String> experiences=new ArrayList<>();
    public List<String> availableAgeBands=new ArrayList<>();
    public List<String> careTypes=new ArrayList<>();
    public List<String> regionCodes=new ArrayList<>();
    public String activityTime;
    public BigDecimal desiredHourlyRate;
    public Boolean emergencyCareAvailable;
    public String selfIntroduction;
    public Long expectedRevision;
}
