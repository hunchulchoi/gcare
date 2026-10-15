package kr.gcare.service;

/** Optional JSON body of a match transition (cancel, approve, decline, confirm). An absent body means no memo. */
public class MatchTransitionInput {
    public WorkNoteDraft note;
}
