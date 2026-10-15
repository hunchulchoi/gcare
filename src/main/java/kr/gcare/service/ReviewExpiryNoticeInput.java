package kr.gcare.service;

import java.util.List;

/** Caregiver and expiry date pairs an administrator selected in the expiry list. */
public class ReviewExpiryNoticeInput {
    public List<Target> targets;
    public static class Target {
        public String memberId;
        public String validTo;
    }
}
