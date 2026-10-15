package kr.gcare.support;

import java.time.*;

/** Test clock: follows the system time until a fixed instant is set. */
public class MutableClock extends Clock {
    private final ZoneId zone;
    private volatile Instant fixed;
    public MutableClock(ZoneId zone) { this.zone = zone; }
    public void set(Instant instant) { fixed = instant; }
    public void reset() { fixed = null; }
    @Override public ZoneId getZone() { return zone; }
    @Override public Clock withZone(ZoneId other) { MutableClock copy = new MutableClock(other); copy.fixed = fixed; return copy; }
    @Override public Instant instant() { Instant value = fixed; return value == null ? Instant.now() : value; }
}
