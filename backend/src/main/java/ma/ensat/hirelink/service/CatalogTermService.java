package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class CatalogTermService {

    private static final Set<String> KINDS = Set.of(
            "job", "place", "city", "country", "nationality", "school",
            "domain", "contract", "mode", "availability", "language", "skill"
    );

    private final JdbcTemplate jdbc;

    public CatalogTermService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public Map<String, Object> submit(User user, String rawKind, String rawLabel) {
        requireCandidate(user);
        String kind = normalizeKind(rawKind);
        String label = normalizeLabel(rawLabel);
        String normalized = TextMatcher.fold(label);

        int inserted = jdbc.update("""
                INSERT IGNORE INTO catalog_term_submissions (kind, label, normalized_label, submitted_by)
                VALUES (?, ?, ?, ?)
                """, kind, label, normalized, user.getId());
        String status = jdbc.queryForObject("""
                SELECT status FROM catalog_term_submissions
                WHERE kind = ? AND normalized_label = ?
                """, String.class, kind, normalized);
        if (inserted == 0) {
            return Map.of("submitted", false, "status", status,
                    "message", "Cette valeur a déjà été proposée.");
        }
        return Map.of("submitted", true, "status", "PENDING",
                "message", "Valeur transmise à l’administration pour validation.");
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> approved(String kind) {
        try {
            return jdbc.queryForList("""
                    SELECT label FROM catalog_term_submissions
                    WHERE kind = ? AND status = 'APPROVED'
                    ORDER BY normalized_label
                    """, normalizeKind(kind));
        } catch (org.springframework.jdbc.BadSqlGrammarException ex) {
            // Table absente (ddl validate / base ISO partielle) : suggestions fixes seules.
            return List.of();
        }
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> pending() {
        return jdbc.queryForList("""
                SELECT id, kind, label, submitted_at
                FROM catalog_term_submissions
                WHERE status = 'PENDING'
                ORDER BY submitted_at, id
                LIMIT 200
                """);
    }

    @Transactional
    public Map<String, Object> review(Long id, User reviewer, String decision) {
        if (reviewer == null || reviewer.getRole() != Role.ADMINISTRATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé à l’administration");
        }
        String status = switch (decision == null ? "" : decision.trim().toLowerCase()) {
            case "approve" -> "APPROVED";
            case "reject" -> "REJECTED";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Décision invalide");
        };
        int updated = jdbc.update("""
                UPDATE catalog_term_submissions
                SET status = ?, reviewed_by = ?, reviewed_at = CURRENT_TIMESTAMP(6)
                WHERE id = ? AND status = 'PENDING'
                """, status, reviewer.getId(), id);
        if (updated != 1) {
            try {
                String existing = jdbc.queryForObject(
                        "SELECT status FROM catalog_term_submissions WHERE id = ?", String.class, id);
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Cette proposition a déjà été traitée (" + existing + ").");
            } catch (EmptyResultDataAccessException e) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Proposition introuvable.");
            }
        }
        return Map.of("reviewed", true, "status", status);
    }

    static String normalizeKind(String raw) {
        String kind = raw == null ? "" : raw.trim().toLowerCase();
        if (!KINDS.contains(kind)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type de catalogue invalide.");
        }
        return kind;
    }

    static String normalizeLabel(String raw) {
        String label = raw == null ? "" : raw.replaceAll("[\\p{Cntrl}<>]", "")
                .replaceAll("\\s+", " ").trim();
        if (label.length() < 2 || label.length() > 160) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "La valeur doit contenir de 2 à 160 caractères.");
        }
        return label;
    }

    private void requireCandidate(User user) {
        if (user == null || user.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
    }
}
