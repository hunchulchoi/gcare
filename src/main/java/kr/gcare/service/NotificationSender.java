package kr.gcare.service;

/** Vendor adapter boundary. No implementation exists until the vendor and its protocol are agreed. */
public interface NotificationSender {
    /** False while no vendor is configured; the pipeline then records attempts as not sent and sends nothing. */
    boolean isEnabled();
    /** Sends one message. May throw; the pipeline treats an exception as a retryable failure. */
    SendResult send(SendRequest request);
    /** True for the demo build: nothing is sent, no contact is resolved, and attempts are recorded as DEMO. Must be replaced before production. */
    default boolean isDemo(){return false;}

    final class SendRequest {
        public final String dispatchId,channel,eventKind,recipientContact;public final int attemptNo;
        public SendRequest(String dispatchId,int attemptNo,String channel,String eventKind,String recipientContact) {
            this.dispatchId=dispatchId;this.attemptNo=attemptNo;this.channel=channel;this.eventKind=eventKind;this.recipientContact=recipientContact;
        }
        /** Stable per dispatch attempt; usable as the vendor-side idempotency token. */
        public String requestId(){return dispatchId+"-"+attemptNo;}
        /** Deliberately omits the contact. */
        @Override public String toString(){return "SendRequest["+requestId()+","+channel+","+eventKind+"]";}
    }

    final class SendResult {
        public enum Outcome { SENT, RETRYABLE_FAILURE, PERMANENT_FAILURE, DEMO }
        public final Outcome outcome;public final String code,message,vendorRef;
        private SendResult(Outcome outcome,String code,String message,String vendorRef){this.outcome=outcome;this.code=code;this.message=message;this.vendorRef=vendorRef;}
        public static SendResult sent(String vendorRef){return new SendResult(Outcome.SENT,"OK",null,vendorRef);}
        public static SendResult demo(){return new SendResult(Outcome.DEMO,"DEMO",null,null);}
        public static SendResult retryable(String code,String message){return new SendResult(Outcome.RETRYABLE_FAILURE,code,message,null);}
        public static SendResult permanent(String code,String message){return new SendResult(Outcome.PERMANENT_FAILURE,code,message,null);}
    }
}
