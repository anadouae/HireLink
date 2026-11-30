package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.RefusalReason;
import ma.ensat.hirelink.repository.RefusalReasonRepository;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class RefusalReasonService {

    private static final String[][] DEFAULTS = {
            {"REF01", "Profil non conforme aux exigences."},
            {"REF02", "Experience insuffisante."},
            {"REF03", "Competences techniques insuffisantes."},
            {"REF04", "Candidature incomplete."},
            {"REF05", "Poste deja pourvu."},
            {"REF06", "Autre."}
    };

    private final RefusalReasonRepository repository;

    public RefusalReasonService(RefusalReasonRepository repository) {
        this.repository = repository;
    }

    /** Catalogue fixe minimal si la table est vide (tests create-drop, demarrages sans seed demo). */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void ensureDefaults() {
        if (repository.count() > 0) return;
        for (String[] row : DEFAULTS) {
            RefusalReason rr = new RefusalReason();
            rr.setCode(row[0]);
            rr.setLabel(row[1]);
            rr.setActive(true);
            repository.save(rr);
        }
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listActive() {
        return repository.findByActiveTrue().stream().map(this::toMap).toList();
    }

    private Map<String, Object> toMap(RefusalReason r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getId());
        m.put("code", r.getCode());
        m.put("label", r.getLabel());
        m.put("active", r.isActive());
        return m;
    }
}
