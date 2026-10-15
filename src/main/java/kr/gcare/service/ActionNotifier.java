package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.notification.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Records notification events for business actions in the caller's transaction (outbox) and, while the sender is the demo build,
 * returns the content to show in the action response. Sending itself stays behind {@link NotificationSender}.
 */
@Component
public class ActionNotifier {
    private final NotificationEventRepository events;
    private final NotificationDispatchRepository dispatches;
    private final NotificationDispatchHistoryService content;
    private final ObjectProvider<NotificationSender> sender;
    public ActionNotifier(NotificationEventRepository events,NotificationDispatchRepository dispatches,NotificationDispatchHistoryService content,ObjectProvider<NotificationSender> sender) {
        this.events=events;this.dispatches=dispatches;this.content=content;this.sender=sender;
    }

    /** True when the demo sender is active; only then do action responses carry notification previews. */
    public boolean demo() {
        NotificationSender s=sender.getIfAvailable();return s!=null&&s.isDemo()&&s.isEnabled();
    }

    /**
     * Inserts one matching event. The business key is {@code <kind>:<matchEventId>}{@code suffix}, so repeating the same transition cannot create it twice.
     * Returns the demo preview of the event, or null when the sender is not the demo build or {@code preview} is false.
     */
    public Map<String,Object> match(String kind,String suffix,String recipient,String recipientRole,String matchRequestId,String matchEventId,boolean preview) {
        NotificationEvent event=new NotificationEvent(kind,kind+":"+matchEventId+suffix,recipient,matchRequestId,matchEventId);
        events.insert(event);
        return preview?preview(event.getEventId(),kind,recipientRole):null;
    }

    /** Inserts the claimant's voucher claim event (key {@code <kind>:<claimId>}) and returns its demo preview (null unless demo). */
    public Map<String,Object> voucherClaim(String kind,String claimId,String recipient) {
        NotificationEvent event=NotificationEvent.voucherClaim(kind,kind+":"+claimId,recipient,claimId);
        events.insert(event);
        return preview(event.getEventId(),kind,"USER");
    }

    /** Demo preview of an already inserted event, or null when the sender is not the demo build. */
    public Map<String,Object> preview(String eventId,String kind,String recipientRole) {
        if(!demo())return null;
        NotificationDispatch first=dispatches.firstOf(eventId);
        return content.content(kind,first==null?NotificationDispatch.ALIMTALK:first.getChannel(),recipientRole);
    }
}
