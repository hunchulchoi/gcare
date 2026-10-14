package kr.gcare.service;

public class ChildInput {
    public String gender;
    public String relation;
    public String birthYearMonth;
    public String allergy;
    public String medication;
    public String disabilityDisease;
    public String notes;
    public String writeStatus;
    public Long expectedRevision;
    public boolean hasSensitiveData() {
        return allergy != null || medication != null || disabilityDisease != null || notes != null;
    }
}
