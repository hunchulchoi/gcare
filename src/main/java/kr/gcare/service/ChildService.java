package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.child.Child;
import kr.gcare.persistence.child.ChildRepository;
import kr.gcare.security.AccessPolicy;
import kr.gcare.security.MemberPrincipal;
import kr.gcare.security.SensitiveFieldCipher;
import org.springframework.core.env.Environment;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;

@Service
@Transactional(readOnly = true)
public class ChildService {
    private final ChildRepository repository;
    private final ConsentService consents;
    private final AccessPolicy access;
    private final SensitiveFieldCipher cipher;
    private final Environment environment;

    public ChildService(ChildRepository repository, ConsentService consents, AccessPolicy access,
            SensitiveFieldCipher cipher, Environment environment) {
        this.repository = repository; this.consents = consents; this.access = access;
        this.cipher = cipher; this.environment = environment;
    }

    public List<Map<String, Object>> list(Authentication authentication) {
        String owner = owner(authentication);
        consents.requireRequiredConsents(authentication);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Child child : repository.list(owner)) result.add(summary(child));
        return result;
    }

    public Map<String, Object> formPolicy(Authentication authentication) {
        owner(authentication);
        consents.requireRequiredConsents(authentication);
        List<String> fields = requiredFields();
        boolean sensitive = false;
        try { requireSensitiveConsent(authentication); sensitive = true; }
        catch (ChildFailure | ConsentFailure failure) { /* The write/detail boundary still enforces consent. */ }
        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("completeAvailable", fields != null);
        policy.put("requiredFields", fields == null ? Collections.emptyList() : fields);
        policy.put("sensitiveAllowed", sensitive);
        policy.put("archiveAvailable", "ARCHIVE".equals(environment.getProperty("gcare.child.deletion-mode")));
        return policy;
    }

    public Map<String, Object> detail(Authentication authentication, String childId) {
        Child child = owned(authentication, childId, false, false);
        consents.requireRequiredConsents(authentication);
        if (child.hasSensitiveData()) requireSensitiveConsent(authentication);
        Map<String, Object> result = summary(child);
        result.put("allergy", decrypt(child, child.getAllergy(), "allergy"));
        result.put("medication", decrypt(child, child.getMedication(), "medication"));
        result.put("disabilityDisease", decrypt(child, child.getDisabilityDisease(), "disabilityDisease"));
        result.put("notes", decrypt(child, child.getNotes(), "notes"));
        return result;
    }

    @Transactional
    public Map<String, Object> create(Authentication authentication, String key, ChildInput input) {
        String owner = owner(authentication);
        validateUuid(key);
        validate(input);
        if (input.expectedRevision == null || input.expectedRevision != -1L) throw new ChildFailure(400, "INVALID_CHILD_REVISION");
        consents.requireRequiredConsents(authentication);
        if (input.hasSensitiveData()) requireSensitiveConsent(authentication);
        Child existing = repository.findCreateRequest(owner, key);
        if (existing != null) {
            if (existing.hasSensitiveData()) requireSensitiveConsent(authentication);
            if (existing.isArchived() || !matches(existing, input)) throw new ChildFailure(409, "CHILD_CREATE_CONFLICT");
            return summary(existing);
        }
        Child child = new Child(owner, key);
        replace(child, input);
        repository.insert(child);
        repository.flush();
        return summary(child);
    }

    @Transactional
    public Map<String, Object> replace(Authentication authentication, String childId, ChildInput input) {
        Child child = owned(authentication, childId, false, true);
        validate(input);
        if (input.expectedRevision == null || input.expectedRevision < 0) throw new ChildFailure(400, "INVALID_CHILD_REVISION");
        consents.requireRequiredConsents(authentication);
        if (input.hasSensitiveData() || child.hasSensitiveData()) requireSensitiveConsent(authentication);
        long actual = child.getRevision();
        if (input.expectedRevision != null && input.expectedRevision >= 0
                && (input.expectedRevision == actual || input.expectedRevision == actual - 1)
                && matches(child, input)) return summary(child);
        if (input.expectedRevision == null || !input.expectedRevision.equals(child.getRevision())) {
            throw new ChildFailure(409, "CHILD_REVISION_CONFLICT");
        }
        replace(child, input);
        repository.flush();
        return summary(child);
    }

    @Transactional
    public void archive(Authentication authentication, String childId, long expectedRevision) {
        Child child = owned(authentication, childId, true, true);
        if (expectedRevision < 0) throw new ChildFailure(400, "INVALID_CHILD_REVISION");
        long actual = child.getRevision();
        if (child.isArchived() && (expectedRevision == actual || expectedRevision == actual - 1)) return;
        if (expectedRevision != actual) throw new ChildFailure(412, "CHILD_REVISION_CONFLICT");
        if (repository.hasActiveDemand(childId)) throw new ChildFailure(409, "CHILD_IN_USE");
        if (!"ARCHIVE".equals(environment.getProperty("gcare.child.deletion-mode"))) {
            throw new ChildFailure(503, "CHILD_DELETION_POLICY_UNAVAILABLE");
        }
        child.archive();
        repository.flush();
    }

    private void replace(Child child, ChildInput input) {
        child.replace(input.gender, input.relation, input.birthYearMonth, input.writeStatus,
            encrypt(child, input.allergy, "allergy"), encrypt(child, input.medication, "medication"),
            encrypt(child, input.disabilityDisease, "disabilityDisease"), encrypt(child, input.notes, "notes"));
    }

    private boolean matches(Child child, ChildInput input) {
        return Objects.equals(child.getGender(), input.gender) && Objects.equals(child.getRelation(), input.relation)
            && Objects.equals(child.getBirthYearMonth(), input.birthYearMonth) && Objects.equals(child.getWriteStatus(), input.writeStatus)
            && Objects.equals(decrypt(child, child.getAllergy(), "allergy"), input.allergy)
            && Objects.equals(decrypt(child, child.getMedication(), "medication"), input.medication)
            && Objects.equals(decrypt(child, child.getDisabilityDisease(), "disabilityDisease"), input.disabilityDisease)
            && Objects.equals(decrypt(child, child.getNotes(), "notes"), input.notes);
    }

    private Map<String, Object> summary(Child child) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("childId", child.getChildId()); row.put("gender", child.getGender()); row.put("relation", child.getRelation());
        row.put("birthYearMonth", child.getBirthYearMonth()); row.put("writeStatus", child.getWriteStatus());
        row.put("revision", child.getRevision()); row.put("createdAt", child.getCreatedAt()); row.put("updatedAt", child.getUpdatedAt());
        return row;
    }

    private Child owned(Authentication authentication, String childId, boolean archived, boolean lock) {
        String owner = owner(authentication);
        validateUuid(childId);
        Child child = repository.findOwned(childId, owner, archived, lock);
        if (child == null) throw new ChildFailure(404, "CHILD_NOT_FOUND");
        return child;
    }

    private String owner(Authentication authentication) {
        if (!access.hasRole(authentication, "USER")) throw new ChildFailure(403, "ACCESS_DENIED");
        String id = ((MemberPrincipal) authentication.getPrincipal()).getMemberId();
        if (id.length() > 255) throw new ChildFailure(400, "INVALID_MEMBER_ID");
        return id;
    }

    private void requireSensitiveConsent(Authentication authentication) {
        String item = environment.getProperty("gcare.consent.sensitive-item-code");
        if (item == null || !item.matches("[A-Za-z0-9_-]{1,64}")) throw new ChildFailure(503, "SENSITIVE_CONSENT_POLICY_UNAVAILABLE");
        Map<String, Object> consent;
        try { consent = consents.ownConsent(authentication, item); }
        catch (ConsentFailure failure) {
            if (failure.getStatus() == 404) throw new ChildFailure(503, "SENSITIVE_CONSENT_POLICY_UNAVAILABLE");
            throw failure;
        }
        if (!Boolean.TRUE.equals(consent.get("satisfied"))) throw new ChildFailure(403, "SENSITIVE_CONSENT_MISSING");
    }

    private byte[] encrypt(Child child, String value, String field) {
        return cipher.encrypt(value, child.getChildId(), child.getMemberId(), field);
    }
    private String decrypt(Child child, byte[] value, String field) {
        return cipher.decrypt(value, child.getChildId(), child.getMemberId(), field);
    }
    private void validateUuid(String value) {
        if (value == null || !value.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            throw new ChildFailure(400, "INVALID_CHILD_IDENTIFIER");
        }
    }
    private void validate(ChildInput input) {
        if (input == null || !("DRAFT".equals(input.writeStatus) || "COMPLETE".equals(input.writeStatus))) {
            throw new ChildFailure(400, "INVALID_CHILD_INPUT");
        }
        length(input.gender, 16); length(input.relation, 64);
        for (String text : Arrays.asList(input.allergy, input.medication, input.disabilityDisease, input.notes)) length(text, 4000);
        if (input.birthYearMonth != null && (!input.birthYearMonth.matches("[0-9]{4}-(0[1-9]|1[0-2])")
                || input.birthYearMonth.startsWith("0000"))) throw new ChildFailure(400, "INVALID_BIRTH_YEAR_MONTH");
        if ("COMPLETE".equals(input.writeStatus)) {
            List<String> fields = requiredFields();
            if (fields == null) throw new ChildFailure(503, "CHILD_FORM_POLICY_UNAVAILABLE");
                for (String field : fields) {
                    String value;
                    switch (field.trim()) {
                        case "gender": value = input.gender; break;
                        case "relation": value = input.relation; break;
                        case "birthYearMonth": value = input.birthYearMonth; break;
                        default: throw new ChildFailure(503, "CHILD_FORM_POLICY_UNAVAILABLE");
                    }
                    if (value == null || value.trim().isEmpty()) throw new ChildFailure(400, "REQUIRED_CHILD_FIELD_MISSING");
                }
        }
    }
    private List<String> requiredFields() {
        String configured = environment.getProperty("gcare.child.required-fields");
        if (configured == null || configured.trim().isEmpty()) return null;
        if ("NONE".equals(configured)) return Collections.emptyList();
        List<String> fields = new ArrayList<>();
        for (String field : configured.split(",", -1)) {
            String name = field.trim();
            if (!Arrays.asList("gender", "relation", "birthYearMonth").contains(name)) return null;
            if (!fields.contains(name)) fields.add(name);
        }
        return fields;
    }
    private void length(String value, int max) {
        if (value != null && value.length() > max) throw new ChildFailure(400, "CHILD_FIELD_TOO_LONG");
        if (value != null && !StandardCharsets.UTF_8.newEncoder().canEncode(value)) throw new ChildFailure(400, "INVALID_CHILD_TEXT");
    }
}
