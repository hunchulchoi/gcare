package kr.gcare.service;

/** Policy point: claim states and transitions (ICARE-39). Interim decisions: docs/policy-consultation.md section 2. */
public interface VoucherClaimStatusPolicy {
    /** Whether the actor role ({@code USER} claimant or {@code ADMIN}) may move a claim from one state to another. */
    boolean allows(String from,String to,String actorRole);
    /** Whether a claim that reaches the state frees its usages for a new claim. */
    boolean releasesUsages(String state);
}
