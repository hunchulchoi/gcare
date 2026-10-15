package kr.gcare.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Demo build sender selected by {@code gcare.notification.sender=demo} (the default). It sends nothing, needs no contact and records the attempt as DEMO.
 * It must be replaced by a real vendor {@link NotificationSender} before production; set {@code gcare.notification.sender=disabled} to send nothing at all.
 */
@Component
public class DemoNotificationSender implements NotificationSender {
    private final Environment environment;
    @Autowired public DemoNotificationSender(Environment environment){this.environment=environment;}
    @Override public boolean isDemo(){return true;}
    @Override public boolean isEnabled(){return "demo".equalsIgnoreCase(environment.getProperty("gcare.notification.sender","demo").trim());}
    @Override public SendResult send(SendRequest request){return SendResult.demo();}
}
