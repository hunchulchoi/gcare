package kr.gcare.persistence.match;

import java.util.*;

/** Validated list conditions for a member's own match requests; all values are bound as JPQL parameters. */
public final class MatchRequestFilter {
    public static final Set<String> STATUSES=Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList("REQUESTED","APPROVED","CONFIRMED","CANCELLED")));
    private final Set<String> statuses;private final Long from,to;private final String query,sortField;private final boolean descending;
    public MatchRequestFilter(Set<String> statuses,Long from,Long to,String query,String sortField,boolean descending) {
        this.statuses=statuses;this.from=from;this.to=to;this.query=query;this.sortField=sortField;this.descending=descending;
    }
    public static MatchRequestFilter none(){return new MatchRequestFilter(Collections.<String>emptySet(),null,null,null,"createdAt",true);}
    public Set<String> getStatuses(){return statuses;}
    public Long getFrom(){return from;}
    public Long getTo(){return to;}
    public String getQuery(){return query;}
    /** Whitelisted entity attribute name: createdAt or careStartAt. */
    public String getSortField(){return sortField;}
    public boolean isDescending(){return descending;}
}
