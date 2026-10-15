package kr.gcare.service;

import java.time.Instant;

/** Time-of-day policy for sending reminder notices. Policy point. */
public interface NoticeQuietHours {
    boolean allowedAt(Instant instant);
    /** {@code instant} itself when allowed, otherwise the end of the quiet period. */
    Instant nextAllowed(Instant instant);
}
