package kr.gcare.service;

import java.time.*;
import org.springframework.stereotype.Component;

/** The application clock for deadline decisions. Injected so tests and operators never pass a client-supplied time to the API. */
@Component("gcareClock")
public class SeoulSystemClock extends Clock {
    private final ZoneId zone;
    public SeoulSystemClock(){this(ZoneId.of("Asia/Seoul"));}
    private SeoulSystemClock(ZoneId zone){this.zone=zone;}
    @Override public ZoneId getZone(){return zone;}
    @Override public Clock withZone(ZoneId other){return new SeoulSystemClock(other);}
    @Override public Instant instant(){return Instant.now();}
}
