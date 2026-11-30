package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.*;
import ma.ensat.hirelink.repository.ApplicationRepository;
import ma.ensat.hirelink.repository.JobOfferRepository;
import ma.ensat.hirelink.repository.OfferPipelineStageRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@Service
public class OfferPipelineService {

    public record DefaultDef(String code, String label, String candidateLabel, int position) {}

    public static final List<DefaultDef> DEFAULTS = List.of(
            new DefaultDef("SUBMITTED", "Reçues", "Candidature reçue", 10),
            new DefaultDef("SCREENING", "Présélection", "En cours d'examen", 20),
            new DefaultDef("SHORTLISTED", "Shortlist", "Présélectionnée", 30),
            new DefaultDef("INTERVIEW", "Entretien", "Entretien", 40)
    );

    private final OfferPipelineStageRepository stages;
    private final JobOfferRepository offers;
    private final ApplicationRepository applications;
    private final OrganizationService organizations;

    public OfferPipelineService(OfferPipelineStageRepository stages,
                                JobOfferRepository offers,
                                ApplicationRepository applications,
                                OrganizationService organizations) {
        this.stages = stages;
        this.offers = offers;
        this.applications = applications;
        this.organizations = organizations;
    }

    @Transactional
    public List<Map<String, Object>> listForOffer(User actor, Long offerId) {
        JobOffer offer = requireManageable(actor, offerId);
        ensureDefaults(offer);
        return stages.findByJobOfferIdAndActiveTrueOrderByPositionIndexAsc(offerId).stream()
                .map(this::toMap)
                .toList();
    }

    @Transactional
    public List<OfferPipelineStage> ensureDefaults(JobOffer offer) {
        List<OfferPipelineStage> existing = stages.findByJobOfferIdAndActiveTrueOrderByPositionIndexAsc(offer.getId());
        if (!existing.isEmpty()) return existing;
        List<OfferPipelineStage> created = new ArrayList<>();
        for (DefaultDef d : DEFAULTS) {
            OfferPipelineStage s = new OfferPipelineStage();
            s.setJobOffer(offer);
            s.setLabel(d.label());
            s.setCandidateLabel(d.candidateLabel());
            s.setPositionIndex(d.position());
            s.setSystemCode(d.code());
            s.setActive(true);
            created.add(stages.save(s));
        }
        return created;
    }

    @Transactional
    public Map<String, Object> createCustom(User actor, Long offerId, String label) {
        JobOffer offer = requireManageable(actor, offerId);
        ensureDefaults(offer);
        String clean = cleanLabel(label);
        int maxPos = stages.findByJobOfferIdAndActiveTrueOrderByPositionIndexAsc(offerId).stream()
                .mapToInt(OfferPipelineStage::getPositionIndex)
                .max().orElse(40);
        OfferPipelineStage s = new OfferPipelineStage();
        s.setJobOffer(offer);
        s.setLabel(clean);
        s.setCandidateLabel(clean);
        s.setPositionIndex(maxPos + 10);
        s.setSystemCode(null);
        s.setActive(true);
        return toMap(stages.save(s));
    }

    @Transactional
    public Map<String, Object> rename(User actor, Long offerId, Long stageId, String label) {
        OfferPipelineStage s = requireStage(actor, offerId, stageId);
        String clean = cleanLabel(label);
        s.setLabel(clean);
        if (s.getSystemCode() == null || s.getCandidateLabel() == null || s.getCandidateLabel().isBlank()) {
            s.setCandidateLabel(clean);
        }
        return toMap(stages.save(s));
    }

    @Transactional
    public List<Map<String, Object>> reorder(User actor, Long offerId, List<Long> orderedIds) {
        JobOffer offer = requireManageable(actor, offerId);
        ensureDefaults(offer);
        List<OfferPipelineStage> active = stages.findByJobOfferIdAndActiveTrueOrderByPositionIndexAsc(offerId);
        if (orderedIds == null || orderedIds.size() != active.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Liste d'étapes incomplète");
        }
        Set<Long> expected = new HashSet<>();
        active.forEach(s -> expected.add(s.getId()));
        if (!expected.equals(new HashSet<>(orderedIds))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identifiants d'étapes incohérents");
        }
        Map<Long, OfferPipelineStage> byId = new HashMap<>();
        active.forEach(s -> byId.put(s.getId(), s));
        int pos = 10;
        for (Long id : orderedIds) {
            OfferPipelineStage s = byId.get(id);
            s.setPositionIndex(pos);
            stages.save(s);
            pos += 10;
        }
        return stages.findByJobOfferIdAndActiveTrueOrderByPositionIndexAsc(offerId).stream()
                .map(this::toMap).toList();
    }

    /**
     * Suppression sécurisée : si des candidatures sont sur l'étape, {@code reassignTo} est obligatoire.
     */
    @Transactional
    public Map<String, Object> delete(User actor, Long offerId, Long stageId, Long reassignTo) {
        OfferPipelineStage s = requireStage(actor, offerId, stageId);
        if (s.getSystemCode() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Les étapes système ne peuvent pas être supprimées — renommez-les ou réorganisez-les.");
        }
        long count = applications.countByPipelineStageId(s.getId());
        if (count > 0) {
            if (reassignTo == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Cette étape contient " + count + " candidature(s). Indiquez reassignTo pour les déplacer.");
            }
            OfferPipelineStage target = requireStage(actor, offerId, reassignTo);
            if (target.getId().equals(s.getId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Étape de réaffectation identique");
            }
            for (Application app : applications.findByPipelineStageId(s.getId())) {
                app.setPipelineStage(target);
                if (target.getSystemCode() != null) {
                    try {
                        app.setStatus(ApplicationStatus.valueOf(target.getSystemCode()));
                    } catch (IllegalArgumentException ignored) { /* keep */ }
                }
                applications.save(app);
            }
        }
        s.setActive(false);
        stages.save(s);
        return Map.of("status", "DELETED", "id", stageId, "reassigned", count);
    }

    @Transactional(readOnly = true)
    public OfferPipelineStage findActive(Long stageId, Long offerId) {
        return stages.findByIdAndJobOfferIdAndActiveTrue(stageId, offerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Étape introuvable"));
    }

    @Transactional(readOnly = true)
    public Optional<OfferPipelineStage> findBySystemCode(Long offerId, String code) {
        return stages.findByJobOfferIdAndSystemCodeAndActiveTrue(offerId, code);
    }

    public Map<String, Object> toMap(OfferPipelineStage s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("offerId", s.getJobOffer().getId());
        m.put("label", s.getLabel());
        m.put("candidateLabel", publicLabel(s));
        m.put("position", s.getPositionIndex());
        m.put("systemCode", s.getSystemCode());
        m.put("custom", s.getSystemCode() == null);
        m.put("applicationCount", applications.countByPipelineStageId(s.getId()));
        return m;
    }

    public static String publicLabel(OfferPipelineStage s) {
        if (s == null) return null;
        if (s.getCandidateLabel() != null && !s.getCandidateLabel().isBlank()) return s.getCandidateLabel().trim();
        return s.getLabel();
    }

    /** Infère un statut ATS compatible pour une étape personnalisée selon sa place dans le pipeline. */
    public ApplicationStatus inferStatus(OfferPipelineStage stage, List<OfferPipelineStage> ordered) {
        if (stage.getSystemCode() != null) {
            try {
                return ApplicationStatus.valueOf(stage.getSystemCode());
            } catch (IllegalArgumentException e) {
                return ApplicationStatus.SCREENING;
            }
        }
        int interviewPos = ordered.stream()
                .filter(x -> "INTERVIEW".equals(x.getSystemCode()))
                .mapToInt(OfferPipelineStage::getPositionIndex)
                .findFirst().orElse(Integer.MAX_VALUE);
        int shortPos = ordered.stream()
                .filter(x -> "SHORTLISTED".equals(x.getSystemCode()))
                .mapToInt(OfferPipelineStage::getPositionIndex)
                .findFirst().orElse(Integer.MAX_VALUE / 2);
        int screeningPos = ordered.stream()
                .filter(x -> "SCREENING".equals(x.getSystemCode()))
                .mapToInt(OfferPipelineStage::getPositionIndex)
                .findFirst().orElse(0);
        int p = stage.getPositionIndex();
        if (p >= interviewPos) return ApplicationStatus.INTERVIEW;
        if (p >= shortPos) return ApplicationStatus.SHORTLISTED;
        if (p >= screeningPos) return ApplicationStatus.SCREENING;
        return ApplicationStatus.SUBMITTED;
    }

    private OfferPipelineStage requireStage(User actor, Long offerId, Long stageId) {
        requireManageable(actor, offerId);
        return stages.findByIdAndJobOfferIdAndActiveTrue(stageId, offerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Étape introuvable"));
    }

    private JobOffer requireManageable(User actor, Long offerId) {
        JobOffer offer = offers.findById(offerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offre introuvable"));
        if (!organizations.canManageOffer(actor, offer) && actor.getRole() != Role.ADMINISTRATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Accès refusé");
        }
        return offer;
    }

    private static String cleanLabel(String label) {
        if (label == null || label.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nom d'étape requis");
        }
        String t = label.trim();
        if (t.length() > 80) t = t.substring(0, 80);
        return t;
    }
}
