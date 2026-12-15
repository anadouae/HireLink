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
    private final TimelineService timeline;

    public OfferPipelineService(OfferPipelineStageRepository stages,
                                JobOfferRepository offers,
                                ApplicationRepository applications,
                                OrganizationService organizations,
                                TimelineService timeline) {
        this.stages = stages;
        this.offers = offers;
        this.applications = applications;
        this.organizations = organizations;
        this.timeline = timeline;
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

    /** Étape préparée dans l'assistant de création (ordre de la liste = ordre du pipeline). */
    public record StageDraft(String label, String candidateLabel, String systemCode) {}

    private static final Set<ApplicationStatus> CLOSED = EnumSet.of(ApplicationStatus.REJECTED, ApplicationStatus.WITHDRAWN);

    public static boolean isClosed(Application a) {
        return a != null && a.getStatus() != null && CLOSED.contains(a.getStatus());
    }

    /**
     * Crée le pipeline d'une offre neuve à partir du brouillon de l'assistant (même transaction que l'offre).
     * Les 4 étapes système doivent être présentes une fois chacune ; les étapes sans code sont personnalisées.
     */
    @Transactional
    public List<OfferPipelineStage> createFromDraft(JobOffer offer, List<StageDraft> drafts) {
        if (drafts == null || drafts.isEmpty()) return ensureDefaults(offer);
        validateDraft(drafts);
        if (!stages.findByJobOfferIdAndActiveTrueOrderByPositionIndexAsc(offer.getId()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Le pipeline de cette offre existe déjà.");
        }
        List<OfferPipelineStage> created = new ArrayList<>();
        int pos = 10;
        for (StageDraft d : drafts) {
            String code = d.systemCode() == null || d.systemCode().isBlank() ? null : d.systemCode().trim().toUpperCase(Locale.ROOT);
            String label = cleanLabel(d.label());
            OfferPipelineStage s = new OfferPipelineStage();
            s.setJobOffer(offer);
            s.setLabel(label);
            s.setCandidateLabel(candidateLabelFor(code, label, d.candidateLabel()));
            s.setPositionIndex(pos);
            s.setSystemCode(code);
            s.setActive(true);
            created.add(stages.save(s));
            pos += 10;
        }
        return created;
    }

    /** Validation du brouillon (aussi appelée avant d'enregistrer l'offre, pour échouer tôt). */
    public void validateDraft(List<StageDraft> drafts) {
        if (drafts == null || drafts.isEmpty()) return;
        if (drafts.size() > 20) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "20 étapes au maximum par offre.");
        }
        Set<String> codes = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (StageDraft d : drafts) {
            if (d == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Étape invalide.");
            String code = d.systemCode() == null || d.systemCode().isBlank() ? null : d.systemCode().trim().toUpperCase(Locale.ROOT);
            if (code != null) {
                boolean known = DEFAULTS.stream().anyMatch(x -> x.code().equals(code));
                if (!known || !codes.add(code)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Étape système invalide ou en double : " + code);
                }
            }
            String label = cleanLabel(d.label());
            if (!names.add(normalize(label))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, duplicateMessage(label));
            }
        }
        if (codes.size() != DEFAULTS.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Les 4 étapes par défaut (Reçues, Présélection, Shortlist, Entretien) doivent rester dans le pipeline.");
        }
    }

    @Transactional
    public Map<String, Object> createCustom(User actor, Long offerId, String label) {
        return createCustom(actor, offerId, label, null, null);
    }

    /**
     * Ajoute une étape personnalisée.
     * @param afterStageId étape après laquelle insérer ; 0 = en tête ; null = en fin de pipeline.
     */
    @Transactional
    public Map<String, Object> createCustom(User actor, Long offerId, String label, String candidateLabel, Long afterStageId) {
        JobOffer offer = requireTreatable(actor, offerId);
        ensureDefaults(offer);
        String clean = cleanLabel(label);
        List<OfferPipelineStage> active = new ArrayList<>(stages.findByJobOfferIdAndActiveTrueOrderByPositionIndexAsc(offerId));
        assertUnique(active, clean, null);
        if (active.size() >= 20) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "20 étapes au maximum par offre.");
        }
        int insertAt = active.size();
        if (afterStageId != null) {
            if (afterStageId == 0L) {
                insertAt = 0;
            } else {
                int idx = -1;
                for (int i = 0; i < active.size(); i++) {
                    if (active.get(i).getId().equals(afterStageId)) { idx = i; break; }
                }
                if (idx < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Position d'insertion introuvable.");
                insertAt = idx + 1;
            }
        }
        OfferPipelineStage s = new OfferPipelineStage();
        s.setJobOffer(offer);
        s.setLabel(clean);
        s.setCandidateLabel(candidateLabelFor(null, clean, candidateLabel));
        s.setSystemCode(null);
        s.setActive(true);
        s.setPositionIndex(0);
        active.add(insertAt, s);
        int pos = 10;
        for (OfferPipelineStage x : active) {
            x.setPositionIndex(pos);
            pos += 10;
        }
        stages.saveAll(active);
        return toMap(s);
    }

    @Transactional
    public Map<String, Object> rename(User actor, Long offerId, Long stageId, String label) {
        return rename(actor, offerId, stageId, label, null);
    }

    @Transactional
    public Map<String, Object> rename(User actor, Long offerId, Long stageId, String label, String candidateLabel) {
        OfferPipelineStage s = requireStage(actor, offerId, stageId);
        String clean = cleanLabel(label);
        assertUnique(stages.findByJobOfferIdAndActiveTrueOrderByPositionIndexAsc(offerId), clean, s.getId());
        String previousLabel = s.getLabel();
        s.setLabel(clean);
        if (candidateLabel != null) {
            s.setCandidateLabel(candidateLabelFor(s.getSystemCode(), clean, candidateLabel));
        } else if (s.getSystemCode() == null
                && (s.getCandidateLabel() == null || s.getCandidateLabel().isBlank()
                    || s.getCandidateLabel().trim().equalsIgnoreCase(previousLabel))) {
            // Étape personnalisée dont l'intitulé candidat suivait le nom : il continue de le suivre.
            s.setCandidateLabel(clean);
        }
        return toMap(stages.save(s));
    }

    @Transactional
    public List<Map<String, Object>> reorder(User actor, Long offerId, List<Long> orderedIds) {
        JobOffer offer = requireTreatable(actor, offerId);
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
        List<OfferPipelineStage> ordered = new ArrayList<>();
        for (Long id : orderedIds) {
            OfferPipelineStage s = byId.get(id);
            s.setPositionIndex(pos);
            stages.save(s);
            ordered.add(s);
            pos += 10;
        }
        // Une étape personnalisée déplacée change de statut déduit : on aligne les dossiers en cours.
        for (OfferPipelineStage s : ordered) {
            if (s.getSystemCode() != null) continue;
            ApplicationStatus inferred = inferStatus(s, ordered);
            for (Application app : applications.findByPipelineStageId(s.getId())) {
                if (isClosed(app) || app.getStatus() == inferred) continue;
                ApplicationStatus before = app.getStatus();
                app.setStatus(inferred);
                applications.save(app);
                timeline.append(app.getId(), before.name(), inferred.name(), actor.getId(),
                        "{\"event\":\"STAGE_REORDER\",\"stageId\":" + s.getId()
                                + ",\"stageCode\":null,\"stageLabel\":\"" + esc(s.getLabel()) + "\"}");
            }
        }
        return stages.findByJobOfferIdAndActiveTrueOrderByPositionIndexAsc(offerId).stream()
                .map(this::toMap).toList();
    }

    /**
     * Suppression sécurisée : si des candidatures en cours sont sur l'étape, {@code reassignTo} est obligatoire.
     * Les dossiers clôturés (refusés, retirés) gardent l'étape où ils se sont arrêtés, même désactivée.
     */
    @Transactional
    public Map<String, Object> delete(User actor, Long offerId, Long stageId, Long reassignTo) {
        OfferPipelineStage s = requireStage(actor, offerId, stageId);
        if (s.getSystemCode() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Les étapes par défaut ne peuvent pas être supprimées — renommez-les ou déplacez-les.");
        }
        List<Application> open = applications.findByPipelineStageId(s.getId()).stream()
                .filter(a -> !isClosed(a)).toList();
        long count = open.size();
        if (count > 0) {
            if (reassignTo == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Cette étape contient " + count + " candidature(s). Indiquez reassignTo pour les déplacer.");
            }
            OfferPipelineStage target = requireStage(actor, offerId, reassignTo);
            if (target.getId().equals(s.getId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Étape de réaffectation identique");
            }
            List<OfferPipelineStage> ordered = stages.findByJobOfferIdAndActiveTrueOrderByPositionIndexAsc(offerId);
            ApplicationStatus targetStatus = inferStatus(target, ordered);
            for (Application app : open) {
                ApplicationStatus before = app.getStatus();
                app.setPipelineStage(target);
                app.setStatus(targetStatus);
                applications.save(app);
                timeline.append(app.getId(), before.name(), targetStatus.name(), actor.getId(),
                        "{\"event\":\"STAGE_DELETED_REASSIGN\",\"fromStageId\":" + s.getId()
                                + ",\"stageId\":" + target.getId()
                                + ",\"stageCode\":" + (target.getSystemCode() == null ? "null" : "\"" + target.getSystemCode() + "\"")
                                + ",\"stageLabel\":\"" + esc(target.getLabel()) + "\"}");
            }
        }
        s.setActive(false);
        stages.save(s);
        return Map.of("status", "DELETED", "id", stageId, "reassigned", count);
    }

    /** Étape courante d'un dossier ; repli sur l'étape système de son statut si le lien manque (anciens dossiers). */
    @Transactional(readOnly = true)
    public OfferPipelineStage resolveStage(Application app) {
        if (app == null) return null;
        if (app.getPipelineStage() != null) return app.getPipelineStage();
        if (app.getStatus() == null || isClosed(app) || app.getJobOffer() == null) return null;
        return stages.findByJobOfferIdAndSystemCodeAndActiveTrue(app.getJobOffer().getId(), app.getStatus().name()).orElse(null);
    }

    /**
     * Parcours vu par le candidat : les étapes réelles de l'offre, dans l'ordre, avec leur intitulé public.
     * Aucun nom interne, aucune note : seulement ce que le candidat peut voir.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> journeyFor(User viewer, Application app) {
        boolean owner = app.getCandidate() != null && app.getCandidate().getId().equals(viewer.getId());
        if (!owner && viewer.getRole() != Role.ADMINISTRATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Accès refusé");
        }
        Long offerId = app.getJobOffer().getId();
        List<OfferPipelineStage> all = stages.findByJobOfferIdOrderByPositionIndexAsc(offerId);
        OfferPipelineStage current = resolveStage(app);
        List<ApplicationStatusHistory> hist = timeline.forApplication(app.getId());
        if (current == null && isClosed(app)) current = stoppedAt(hist, all);
        List<OfferPipelineStage> shown = new ArrayList<>();
        for (OfferPipelineStage st : all) {
            if (st.isActive() || (current != null && st.getId().equals(current.getId()))) shown.add(st);
        }
        if (shown.isEmpty()) {
            // Offre sans pipeline enregistré : parcours par défaut, sans identifiant.
            for (DefaultDef d : DEFAULTS) {
                OfferPipelineStage v = new OfferPipelineStage();
                v.setLabel(d.label());
                v.setCandidateLabel(d.candidateLabel());
                v.setSystemCode(d.code());
                v.setPositionIndex(d.position());
                shown.add(v);
            }
        }
        int currentIdx = -1;
        for (int i = 0; i < shown.size(); i++) {
            OfferPipelineStage st = shown.get(i);
            if (current != null && st.getId() != null && st.getId().equals(current.getId())) { currentIdx = i; break; }
        }
        if (currentIdx < 0 && !isClosed(app) && app.getStatus() != null) {
            for (int i = 0; i < shown.size(); i++) {
                if (app.getStatus().name().equals(shown.get(i).getSystemCode())) { currentIdx = i; break; }
            }
        }
        boolean closed = isClosed(app);
        // Date d'arrivée sur chaque étape, d'après l'historique (stageId du payload, sinon code de statut).
        Map<Long, java.time.Instant> reachedAt = new HashMap<>();
        java.util.regex.Pattern stageIdRx = java.util.regex.Pattern.compile("\"stageId\":(\\d+)");
        for (ApplicationStatusHistory h : hist) {
            Long sid = null;
            if (h.getPayloadJson() != null) {
                java.util.regex.Matcher mt = stageIdRx.matcher(h.getPayloadJson());
                if (mt.find()) sid = Long.valueOf(mt.group(1));
            }
            if (sid == null && h.getToStatus() != null) {
                for (OfferPipelineStage st : shown) {
                    if (st.getId() != null && h.getToStatus().equals(st.getSystemCode())) { sid = st.getId(); break; }
                }
            }
            if (sid != null) reachedAt.put(sid, h.getCreatedAt());
        }
        List<Map<String, Object>> steps = new ArrayList<>();
        for (int i = 0; i < shown.size(); i++) {
            OfferPipelineStage st = shown.get(i);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", st.getId());
            m.put("label", publicLabel(st));
            m.put("custom", st.getSystemCode() == null);
            String state;
            if (closed) {
                state = currentIdx >= 0 && i <= currentIdx ? "done" : (currentIdx < 0 && i == 0 ? "done" : "todo");
            } else {
                state = i < currentIdx ? "done" : i == currentIdx ? "now" : "todo";
            }
            m.put("state", state);
            java.time.Instant at = st.getId() == null ? null : reachedAt.get(st.getId());
            m.put("at", "todo".equals(state) || at == null ? null : at.toString());
            steps.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("applicationId", app.getId());
        out.put("status", app.getStatus() == null ? null : app.getStatus().name());
        out.put("closed", closed);
        out.put("currentStageId", current == null ? null : current.getId());
        out.put("currentLabel", closed ? null : (current == null ? null : publicLabel(current)));
        out.put("stoppedAtLabel", closed && current != null ? publicLabel(current) : null);
        out.put("steps", steps);
        return out;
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
        m.put("applicationCount", applications.findByPipelineStageId(s.getId()).stream().filter(a -> !isClosed(a)).count());
        m.put("candidateLabelRaw", s.getCandidateLabel());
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

    /** Étape où un dossier refusé / retiré s'est arrêté, d'après son historique. */
    private static OfferPipelineStage stoppedAt(List<ApplicationStatusHistory> hist, List<OfferPipelineStage> all) {
        java.util.regex.Pattern rx = java.util.regex.Pattern.compile("\"(stoppedAtStageId|fromStageId)\":(\\d+)");
        for (int i = hist.size() - 1; i >= 0; i--) {
            ApplicationStatusHistory h = hist.get(i);
            String to = h.getToStatus();
            if (!"REJECTED".equals(to) && !"WITHDRAWN".equals(to)) continue;
            Long sid = null;
            if (h.getPayloadJson() != null) {
                java.util.regex.Matcher m = rx.matcher(h.getPayloadJson());
                while (m.find()) {
                    if (sid == null || "stoppedAtStageId".equals(m.group(1))) sid = Long.valueOf(m.group(2));
                }
            }
            if (sid != null) {
                for (OfferPipelineStage st : all) if (sid.equals(st.getId())) return st;
            }
            String from = h.getFromStatus();
            if (from != null) {
                for (OfferPipelineStage st : all) if (st.isActive() && from.equals(st.getSystemCode())) return st;
                for (OfferPipelineStage st : all) if (st.isActive() && from.equalsIgnoreCase(st.getLabel())) return st;
            }
            return null;
        }
        return null;
    }

    private OfferPipelineStage requireStage(User actor, Long offerId, Long stageId) {
        requireTreatable(actor, offerId);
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

    /** Modifier les étapes : mêmes règles que le traitement de l'offre. */
    private JobOffer requireTreatable(User actor, Long offerId) {
        JobOffer offer = requireManageable(actor, offerId);
        organizations.assertCanTreatOffer(actor, offer);
        return offer;
    }

    private static String cleanLabel(String label) {
        if (label == null || label.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Donnez un nom à cette étape.");
        }
        String t = label.trim().replaceAll("\\s+", " ");
        if (t.length() > 80) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "80 caractères au maximum pour le nom d'une étape.");
        }
        return t;
    }

    /** Comparaison des noms : espaces réduits, sans tenir compte des majuscules. */
    public static String normalize(String label) {
        return label == null ? "" : label.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String duplicateMessage(String label) {
        return "Une étape « " + label + " » existe déjà.";
    }

    /** Nom unique parmi les étapes actives de l'offre (étapes par défaut comprises). */
    private static void assertUnique(List<OfferPipelineStage> active, String label, Long exceptId) {
        String key = normalize(label);
        for (OfferPipelineStage x : active) {
            if (exceptId != null && exceptId.equals(x.getId())) continue;
            if (normalize(x.getLabel()).equals(key)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, duplicateMessage(label));
            }
        }
    }

    /** Intitulé public : saisi, sinon celui par défaut de l'étape système, sinon le nom de l'étape. */
    private static String candidateLabelFor(String systemCode, String label, String candidateLabel) {
        if (candidateLabel != null && !candidateLabel.isBlank()) {
            String t = candidateLabel.trim().replaceAll("\\s+", " ");
            if (t.length() > 80) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "80 caractères au maximum pour l'intitulé candidat.");
            }
            return t;
        }
        if (systemCode != null) {
            for (DefaultDef d : DEFAULTS) if (d.code().equals(systemCode)) return d.candidateLabel();
        }
        return label;
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
