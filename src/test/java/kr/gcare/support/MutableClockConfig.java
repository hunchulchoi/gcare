package kr.gcare.support;

import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Replaces the production clock bean ("gcareClock") with a controllable one. */
@Configuration
public class MutableClockConfig {
    @Bean(name = "gcareClock") public MutableClock gcareClock() { return new MutableClock(ZoneId.of("Asia/Seoul")); }
}
