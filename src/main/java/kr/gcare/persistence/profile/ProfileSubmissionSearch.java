package kr.gcare.persistence.profile;

import java.util.Arrays;

public class ProfileSubmissionSearch {
    public final String query;
    public final String policyVersion;
    public final Long sourceRevision;
    public final String sort;
    public final boolean descending;
    public ProfileSubmissionSearch(String query,String policyVersion,Long sourceRevision,String sort) {
        this.query=query==null?"":query;this.policyVersion=policyVersion==null?"":policyVersion;this.sourceRevision=sourceRevision;
        String[] order=(sort==null?"submissionNo,desc":sort).split(",",-1);
        if(this.query.length()>64||!this.policyVersion.matches("[A-Za-z0-9_-]{0,64}")||sourceRevision!=null&&sourceRevision<0
                ||order.length!=2||!Arrays.asList("submissionNo","sourceRevision","submittedAt","policyVersion").contains(order[0])
                ||!("asc".equals(order[1])||"desc".equals(order[1])))
            throw new IllegalArgumentException("Invalid profile submission search");
        this.sort=order[0];descending="desc".equals(order[1]);
    }
}
