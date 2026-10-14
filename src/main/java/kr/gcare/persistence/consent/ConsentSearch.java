package kr.gcare.persistence.consent;

import java.util.Arrays;
import java.util.Locale;

public final class ConsentSearch {
    public final boolean history;
    public final String query;
    public final String memberId;
    public final String itemCode;
    public final ConsentState state;
    public final String sortField;
    public final boolean descending;
    public final int page;
    public final int size;

    public ConsentSearch(boolean history, String query, String memberId, String itemCode,
            ConsentState state, String sort, int page, int size) {
        this.history = history;
        this.query = query == null ? "" : query.trim();
        this.memberId = memberId == null ? "" : memberId;
        this.itemCode = itemCode == null ? "" : itemCode;
        this.state = state;
        this.page = page;
        this.size = size;
        String[] parts = sort == null ? new String[0] : sort.split(",", -1);
        if (this.query.length() > 255 || this.memberId.length() > 255
                || !this.memberId.equals(this.memberId.trim())
                || (!this.itemCode.isEmpty() && !this.itemCode.matches("[A-Za-z0-9_-]{1,64}"))
                || page < 0 || page > 1000000 || size < 1 || size > 100
                || parts.length != 2 || !Arrays.asList("memberId", "itemCode", "documentVersion",
                    "state", "changedAt", "revision").contains(parts[0])
                || !("asc".equals(parts[1]) || "desc".equals(parts[1]))) {
            throw new IllegalArgumentException("Invalid consent search");
        }
        descending = "desc".equals(parts[1]);
        sortField = "state".equals(parts[0]) ? (history ? "action" : "state")
            : "changedAt".equals(parts[0]) ? (history ? "actedAt" : "stateChangedAt") : parts[0];
    }

    public String searchPattern() {
        return "%" + query.toLowerCase(Locale.ROOT).replace("\\", "\\\\")
            .replace("%", "\\%").replace("_", "\\_") + "%";
    }
}
