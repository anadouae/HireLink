package ma.ensat.hirelink.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.UserRepository;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class CvImportRollbackService {

    private static final long RETENTION_DAYS = 7;

    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final CvStorage cvStorage;
    private final ObjectMapper mapper = new ObjectMapper();

    public CvImportRollbackService(UserRepository users, JdbcTemplate jdbc, CvStorage cvStorage) {
        this.users = users;
        this.jdbc = jdbc;
        this.cvStorage = cvStorage;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> cancelable(User user) {
        requireCandidate(user);
        Map<String, Object> version = latestPending(user.getId());
        if (version != null) {
            boolean expired = isExpired(version);
            return Map.of(
                    "available", !expired,
                    "expired", expired,
                    "versionId", version.get("id"),
                    "message", expired
                            ? "La version précédente a expiré et n’est plus annulable."
                            : "Vous pouvez annuler le dernier import pendant 7 jours."
            );
        }

        Long restored = jdbc.queryForObject("""
                SELECT COUNT(*) FROM profile_versions
                WHERE user_id = ? AND reason = 'CV_IMPORT_RESTORED'
                """, Long.class, user.getId());
        Long committedImports = jdbc.queryForObject("""
                SELECT COUNT(*) FROM cv_import_drafts
                WHERE user_id = ? AND status = 'COMMITTED'
                """, Long.class, user.getId());
        boolean expired = committedImports != null && committedImports > 0
                && (restored == null || restored == 0);
        return Map.of(
                "available", false,
                "expired", expired,
                "message", expired
                        ? "La version précédente a expiré et n’est plus annulable."
                        : "Aucun import annulable."
        );
    }

    @Transactional
    public Map<String, Object> cancel(User user, long versionId) {
        requireCandidate(user);
        Map<String, Object> version;
        try {
            version = jdbc.queryForMap("""
                    SELECT id, reason, snapshot_json, created_at, expires_at,
                           (expires_at <= CURRENT_TIMESTAMP(6)
                            OR created_at <= DATE_SUB(CURRENT_TIMESTAMP(6), INTERVAL 7 DAY)) AS expired
                    FROM profile_versions
                    WHERE id = ? AND user_id = ?
                    FOR UPDATE
                    """, versionId, user.getId());
        } catch (EmptyResultDataAccessException e) {
            throw new ResponseStatusException(
                    HttpStatus.GONE,
                    "La version à annuler a expiré ou n’est plus disponible."
            );
        }

        String reason = String.valueOf(version.get("reason"));
        if ("CV_IMPORT_RESTORED".equals(reason)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cet import a déjà été annulé.");
        }
        if (!"CV_IMPORT".equals(reason)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette version ne correspond pas à un import CV.");
        }
        if (isExpired(version)) {
            throw new ResponseStatusException(
                    HttpStatus.GONE,
                    "La version à annuler a expiré et n’est plus disponible."
            );
        }

        JsonNode snapshot = readSnapshot(String.valueOf(version.get("snapshot_json")));
        if (snapshot.path("snapshotVersion").asInt() != 2 || !snapshot.has("cvStorageName")) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cette ancienne version ne contient pas les données nécessaires pour une restauration complète."
            );
        }

        String previousCv = nullableText(snapshot, "cvStorageName");
        if (previousCv != null && cvStorage.load(previousCv) == null) {
            throw new ResponseStatusException(
                    HttpStatus.GONE,
                    "Le fichier CV précédent n’est plus disponible; le profil n’a pas été modifié."
            );
        }
        String currentCv = user.getCvStorageName();
        restore(user, snapshot);
        users.save(user);
        int updated = jdbc.update("""
                UPDATE profile_versions
                SET reason = 'CV_IMPORT_RESTORED'
                WHERE id = ? AND user_id = ? AND reason = 'CV_IMPORT'
                """, versionId, user.getId());
        if (updated != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cet import a déjà été annulé.");
        }

        if (currentCv != null && !currentCv.isBlank() && !currentCv.equals(previousCv)
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    cvStorage.delete(currentCv);
                }
            });
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("restored", true);
        result.put("versionId", versionId);
        result.put("message", "Le profil et le CV précédant cet import ont été restaurés.");
        return result;
    }

    private Map<String, Object> latestPending(Long userId) {
        try {
            return jdbc.queryForMap("""
                    SELECT id, created_at, expires_at,
                           (expires_at <= CURRENT_TIMESTAMP(6)
                            OR created_at <= DATE_SUB(CURRENT_TIMESTAMP(6), INTERVAL 7 DAY)) AS expired
                    FROM profile_versions
                    WHERE user_id = ? AND reason = 'CV_IMPORT'
                    ORDER BY id DESC
                    LIMIT 1
                    """, userId);
        } catch (EmptyResultDataAccessException e) {
            return null;
        }
    }

    private boolean isExpired(Instant expiresAt, Instant createdAt) {
        Instant now = Instant.now();
        return expiresAt == null || !expiresAt.isAfter(now)
                || createdAt == null || !createdAt.plusSeconds(RETENTION_DAYS * 24 * 60 * 60).isAfter(now);
    }

    private boolean isExpired(Map<String, Object> version) {
        Object expired = version.get("expired");
        if (expired instanceof Boolean value) return value;
        if (expired instanceof Number value) return value.intValue() != 0;
        return isExpired(instant(version.get("expires_at")), instant(version.get("created_at")));
    }

    private Instant instant(Object value) {
        if (value instanceof Timestamp timestamp) return timestamp.toInstant();
        if (value instanceof Instant instant) return instant;
        if (value instanceof java.util.Date date) return date.toInstant();
        return null;
    }

    private JsonNode readSnapshot(String raw) {
        try {
            JsonNode snapshot = mapper.readTree(raw);
            if (snapshot == null || !snapshot.isObject()) throw new IllegalArgumentException();
            return snapshot;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La sauvegarde du profil est illisible.");
        }
    }

    private void restore(User user, JsonNode snapshot) {
        user.setFirstName(nullableText(snapshot, "firstName"));
        user.setLastName(nullableText(snapshot, "lastName"));
        user.setFullName(nullableText(snapshot, "fullName"));
        user.setPhone(nullableText(snapshot, "phone"));
        user.setCity(nullableText(snapshot, "city"));
        user.setCountry(nullableText(snapshot, "country"));
        user.setBirthDate(date(snapshot, "birthDate"));
        user.setGender(nullableText(snapshot, "gender"));
        user.setAvailability(nullableText(snapshot, "availability"));
        user.setNationality(nullableText(snapshot, "nationality"));
        user.setJobTitle(nullableText(snapshot, "jobTitle"));
        user.setCompanyPresentation(nullableText(snapshot, "companyPresentation"));
        user.setSkills(nullableText(snapshot, "skills"));
        user.setSoughtRoles(nullableText(snapshot, "soughtRoles"));
        user.setPreferredLocations(nullableText(snapshot, "preferredLocations"));
        user.setPreferredContracts(nullableText(snapshot, "preferredContracts"));
        user.setExperienceLevel(nullableText(snapshot, "experienceLevel"));
        user.setSchool(nullableText(snapshot, "school"));
        user.setEducationDomain(nullableText(snapshot, "educationDomain"));
        user.setGraduationYear(snapshot.hasNonNull("graduationYear")
                ? snapshot.path("graduationYear").asInt() : null);
        user.setWorkMode(nullableText(snapshot, "workMode"));
        user.setCvFileName(nullableText(snapshot, "cvFileName"));
        user.setCvStorageName(nullableText(snapshot, "cvStorageName"));
        user.setCvSections(nullableText(snapshot, "cvSections"));
        user.setProfileExperiences(nullableText(snapshot, "profileExperiences"));
        user.setProfileEducations(nullableText(snapshot, "profileEducations"));
        user.setProfileComplete(snapshot.path("profileComplete").asBoolean());
    }

    private LocalDate date(JsonNode snapshot, String field) {
        String value = nullableText(snapshot, field);
        if (value == null) return null;
        try {
            return LocalDate.parse(value);
        } catch (java.time.format.DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La sauvegarde contient une date invalide.");
        }
    }

    private String nullableText(JsonNode node, String key) {
        JsonNode value = node.get(key);
        return value == null || value.isNull() ? null : value.asText();
    }

    private void requireCandidate(User user) {
        if (user == null || user.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
    }
}
