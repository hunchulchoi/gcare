package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.worknote.WorkNoteSubjectType;

/** Resolves who the parties of a business subject are. One implementation per wired subject type. */
public interface WorkNoteSubjectResolver {
    WorkNoteSubjectType type();
    /** Returns null when the subject does not exist. The caller hides existence from non-parties. */
    Subject find(String subjectId);

    final class Subject {
        /** Notes sharing a case key form one timeline (for example a submission and its decisions). */
        public final String caseKey;
        /** True when reading this subject returns the whole case timeline instead of its own notes only. */
        public final boolean caseRoot;
        public final Set<String> parties;
        /** Role a party must hold for party access. */
        public final String partyRole;
        /** Whether parties may add notes at the current stage. Administrators may always add notes. */
        public final boolean partyWritable;
        /** Role per party for subjects whose parties hold different roles (for example a user and a caregiver); empty otherwise. */
        private final Map<String,String> rolesByParty;
        public Subject(String caseKey,boolean caseRoot,Set<String> parties,String partyRole,boolean partyWritable) {
            this.caseKey=caseKey;this.caseRoot=caseRoot;this.parties=Collections.unmodifiableSet(new HashSet<>(parties));
            this.partyRole=partyRole;this.partyWritable=partyWritable;this.rolesByParty=Collections.emptyMap();
        }
        public Subject(String caseKey,boolean caseRoot,Map<String,String> rolesByParty,boolean partyWritable) {
            this.caseKey=caseKey;this.caseRoot=caseRoot;this.rolesByParty=Collections.unmodifiableMap(new HashMap<>(rolesByParty));
            this.parties=this.rolesByParty.keySet();this.partyRole=null;this.partyWritable=partyWritable;
        }
        /** The role the given party must hold. */
        public String roleOf(String memberId){String role=rolesByParty.get(memberId);return role!=null?role:partyRole;}
    }
}
