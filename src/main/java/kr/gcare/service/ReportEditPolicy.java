package kr.gcare.service;

import java.util.Date;

/** Decides until when the owner may edit an activity report or satisfaction review (ICARE-31/32). Interim policy; replace the implementation when the agency decides. */
public interface ReportEditPolicy {
    /** Last instant (inclusive) at which a report created at the given time can still be edited by its owner. */
    Date editableUntil(Date createdAt);
}
