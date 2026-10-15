package kr.gcare.service;

/** Standalone note request. Author, role, link and time are always decided by the server. */
public class WorkNoteInput {
    public String subjectType;
    public String subjectId;
    public String stage;
    public String visibility;
    public String body;
}
