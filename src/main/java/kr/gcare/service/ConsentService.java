package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.consent.*;
import kr.gcare.security.AccessPolicy;
import kr.gcare.security.MemberPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ConsentService {
    private final ConsentRepository repository;
    private final AccessPolicy accessPolicy;

    public ConsentService(ConsentRepository repository, AccessPolicy accessPolicy) {
        this.repository = repository;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly=true,noRollbackFor=ConsentFailure.class)
    public List<Map<String, Object>> ownConsents(Authentication authentication) {
        String memberId = ownMemberId(authentication);
        Map<String, Consent> current = new HashMap<>();
        for (Consent consent : repository.current(memberId)) current.put(consent.getItemCode(), consent);
        List<Map<String, Object>> result = new ArrayList<>();
        for (ConsentDocument document : latestDocuments(authentication).values()) {
            Consent consent = current.get(document.getItemCode());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("itemCode", document.getItemCode());
            item.put("documentVersion", document.getDocumentVersion());
            item.put("title", document.getTitle());
            item.put("body", document.getBody());
            item.put("required", document.isRequired());
            item.put("state", consent == null ? null : consent.getState());
            item.put("savedDocumentVersion", consent == null ? null : consent.getDocumentVersion());
            item.put("stateChangedAt", consent == null ? null : consent.getStateChangedAt());
            item.put("revision", consent == null ? -1L : consent.getRevision());
            item.put("satisfied", consent != null && consent.getState() == ConsentState.AGREED
                && consent.getDocumentVersion() == document.getDocumentVersion());
            result.add(item);
        }
        return result;
    }

    public Map<String, Object> ownConsent(Authentication authentication, String itemCode) {
        validateItemCode(itemCode);
        for (Map<String, Object> consent : ownConsents(authentication)) {
            if (itemCode.equals(consent.get("itemCode"))) return consent;
        }
        throw new ConsentFailure(404, "CONSENT_ITEM_NOT_FOUND");
    }

    @Transactional
    public Consent changeOwn(Authentication authentication, String itemCode,
            Integer documentVersion, ConsentState state, Long expectedRevision) {
        String memberId = ownMemberId(authentication);
        validateItemCode(itemCode);
        if (documentVersion == null || documentVersion < 1 || state == null
                || expectedRevision == null || expectedRevision < -1) {
            throw new ConsentFailure(400, "INVALID_CONSENT_CHANGE");
        }
        Consent current = repository.find(memberId, itemCode, true);
        long actualRevision = current == null ? -1L : current.getRevision();

        // A lost successful response may be retried without writing another history event.
        if (current != null && current.getDocumentVersion() == documentVersion
                && current.getState() == state && (expectedRevision == actualRevision
                    || expectedRevision == actualRevision - 1)) return current;
        if (expectedRevision != actualRevision) throw new ConsentFailure(409, "CONSENT_REVISION_CONFLICT");

        if (state == ConsentState.WITHDRAWN) {
            if (current == null || current.getState() != ConsentState.AGREED
                    || current.getDocumentVersion() != documentVersion) {
                throw new ConsentFailure(409, "CONSENT_WITHDRAWAL_CONFLICT");
            }
        } else {
            ConsentDocument document = latestDocuments(authentication).get(itemCode);
            if (document == null) throw new ConsentFailure(404, "CONSENT_ITEM_NOT_FOUND");
            if (document.getDocumentVersion() != documentVersion) {
                throw new ConsentFailure(409, "CONSENT_DOCUMENT_CHANGED");
            }
            if (state == ConsentState.DISAGREED && current != null
                    && current.getState() == ConsentState.AGREED) {
                throw new ConsentFailure(409, "CONSENT_WITHDRAWAL_REQUIRED");
            }
        }
        Date now = new Date();
        if (current == null) {
            current = new Consent(memberId, itemCode);
            current.change(documentVersion, state, now);
            repository.insert(current);
        } else {
            current.change(documentVersion, state, now);
        }
        repository.flush();
        repository.append(new ConsentHistory(current));
        repository.flush();
        return current;
    }

    public void requireRequiredConsents(Authentication authentication) {
        for (Map<String, Object> consent : ownConsents(authentication)) {
            if (Boolean.TRUE.equals(consent.get("required"))
                    && !Boolean.TRUE.equals(consent.get("satisfied"))) {
                throw new ConsentFailure(403, "REQUIRED_CONSENT_MISSING");
            }
        }
    }

    public List<ConsentHistory> ownHistory(Authentication authentication, String itemCode, int page, int size) {
        return history(ownMemberId(authentication), itemCode, page, size);
    }

    public List<Consent> adminCurrent(Authentication authentication, String memberId) {
        requireAdmin(authentication);
        validateMemberId(memberId);
        return repository.current(memberId);
    }

    public Map<String, Object> adminPage(Authentication authentication, boolean history, String query,
            String memberId, String itemCode, ConsentState state, String sort, int page, int size) {
        requireAdmin(authentication);
        ConsentSearch search;
        try {
            search = new ConsentSearch(history, query, memberId, itemCode, state, sort, page, size);
        } catch (IllegalArgumentException failure) {
            throw new ConsentFailure(400, "INVALID_CONSENT_SEARCH");
        }
        Map<String, Object> result = repository.adminPage(search);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object record : (List<?>) result.get("items")) {
            Map<String, Object> row = new LinkedHashMap<>();
            if (record instanceof Consent) {
                Consent consent = (Consent) record;
                row.put("memberId", consent.getMemberId());
                row.put("itemCode", consent.getItemCode());
                row.put("documentVersion", consent.getDocumentVersion());
                row.put("state", consent.getState());
                row.put("changedAt", consent.getStateChangedAt());
                row.put("revision", consent.getRevision());
            } else {
                ConsentHistory event = (ConsentHistory) record;
                row.put("historyId", event.getHistoryId());
                row.put("memberId", event.getMemberId());
                row.put("itemCode", event.getItemCode());
                row.put("documentVersion", event.getDocumentVersion());
                row.put("state", event.getAction());
                row.put("changedAt", event.getActedAt());
                row.put("revision", event.getRevision());
            }
            rows.add(row);
        }
        result.put("items", rows);
        return result;
    }

    public List<ConsentHistory> adminHistory(Authentication authentication, String memberId,
            String itemCode, int page, int size) {
        requireAdmin(authentication);
        validateMemberId(memberId);
        return history(memberId, itemCode, page, size);
    }

    private List<ConsentHistory> history(String memberId, String itemCode, int page, int size) {
        validateItemCode(itemCode);
        if (page < 0 || page > 1000000 || size < 1 || size > 100) {
            throw new ConsentFailure(400, "INVALID_PAGE");
        }
        return repository.history(memberId, itemCode, page, size);
    }

    private Map<String, ConsentDocument> latestDocuments(Authentication authentication) {
        ownMemberId(authentication);
        List<String> audiences = new ArrayList<>();
        audiences.add("BOTH");
        if (accessPolicy.hasRole(authentication, "USER")) audiences.add("USER");
        if (accessPolicy.hasRole(authentication, "CAREGIVER")) audiences.add("CAREGIVER");
        Map<String, ConsentDocument> latest = new LinkedHashMap<>();
        for (ConsentDocument document : repository.publishedDocuments(audiences, new Date())) {
            if (!latest.containsKey(document.getItemCode())) latest.put(document.getItemCode(), document);
        }
        if (latest.isEmpty()) throw new ConsentFailure(503, "CONSENT_DOCUMENTS_UNAVAILABLE");
        return latest;
    }

    private String ownMemberId(Authentication authentication) {
        if (!accessPolicy.hasRole(authentication, "USER") && !accessPolicy.hasRole(authentication, "CAREGIVER")) {
            throw new ConsentFailure(403, "ACCESS_DENIED");
        }
        String memberId = ((MemberPrincipal) authentication.getPrincipal()).getMemberId();
        validateMemberId(memberId);
        return memberId;
    }

    private void requireAdmin(Authentication authentication) {
        if (!accessPolicy.hasRole(authentication, "ADMIN")) throw new ConsentFailure(403, "ACCESS_DENIED");
    }

    private void validateMemberId(String memberId) {
        if (memberId == null || memberId.trim().isEmpty() || !memberId.equals(memberId.trim()) || memberId.length() > 255) {
            throw new ConsentFailure(400, "INVALID_MEMBER_ID");
        }
    }

    private void validateItemCode(String itemCode) {
        if (itemCode == null || !itemCode.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new ConsentFailure(400, "INVALID_CONSENT_ITEM");
        }
    }
}
