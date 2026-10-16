package kr.gcare.service;

/** One status card on a role service home. {@code menu} names the navigation entry the member acts on; the web layer resolves it to a path. */
public final class DashboardCard {
    private final String label, value, hint, menu;
    private final boolean attention, empty;

    DashboardCard(String label, String value, String hint, String menu, boolean attention, boolean empty) {
        this.label = label; this.value = value; this.hint = hint; this.menu = menu; this.attention = attention; this.empty = empty;
    }
    public String getLabel() { return label; }
    public String getValue() { return value; }
    public String getHint() { return hint; }
    public String getMenu() { return menu; }
    /** True when the member has something to act on. */
    public boolean isAttention() { return attention; }
    /** True when a count is zero and nothing needs doing. */
    public boolean isEmpty() { return empty; }
}
