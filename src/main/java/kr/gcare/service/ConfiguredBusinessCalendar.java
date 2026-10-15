package kr.gcare.service;

import java.time.*;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Monday to Friday, except the dates listed in {@code gcare.calendar.holidays} (comma separated yyyy-MM-dd; invalid entries are ignored). */
@Component
public class ConfiguredBusinessCalendar implements BusinessCalendar {
    private final Environment environment;
    public ConfiguredBusinessCalendar(Environment environment){this.environment=environment;}

    public boolean isBusinessDay(LocalDate date) {
        DayOfWeek day=date.getDayOfWeek();
        return day!=DayOfWeek.SATURDAY&&day!=DayOfWeek.SUNDAY&&!holidays().contains(date);
    }
    private Set<LocalDate> holidays() {
        Set<LocalDate> result=new HashSet<>();
        for(String part:environment.getProperty("gcare.calendar.holidays","").split(",")) {
            try{result.add(LocalDate.parse(part.trim()));}catch(RuntimeException invalid){/* ignored: a bad entry must not stop deadline calculation */}
        }
        return result;
    }
}
