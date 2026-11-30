package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.*;
import ma.ensat.hirelink.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

/**
 * Signalements d'experts et d'offres : une seule table, une seule file d'administration.
 * L'expert ou le recruteur signalé n'apprend jamais qui a signalé.
 */
@Service
public class ContentReportService {

    public static final Map<String, String> EXPERT_REASONS = linked(
            "COMPORTEMENT", "Comportement inapproprié",
            "ABSENCE", "Absence ou retard",
            "CONTENU", "Contenu non conforme au pack",
            "PAIEMENT_HORS", "Demande de paiement hors plateforme",
            "AUTRE", "Autre");
    public static final Map<String, String> OFFER_REASONS = linked(
            "TROMPEUSE", "Offre trompeuse",
            "ABUSIF", "Contenu abusif ou discriminatoire",
            "PAIEMENT", "Demande de paiement",
            "EXPIREE", "Offre expirée ou inexistante",
            "AUTRE", "Autre");
    public static final Map<String, String> STATUSES = linked(
            "NOUVEAU", "Nouveau", "EN_COURS", "En cours", "TRAITE", "Traité", "REJETE", "Rejeté");
    private static final Set<String> OPEN = Set.of("NOUVEAU", "EN_COURS");
    private static final Set<String> REPORTABLE_PAYMENT = Set.of("PAID");

    private final ContentReportRepository reports;
    private final PrepReservationRepository reservations;
    private final TrainerRepository trainers;
    private final JobOfferRepository offers;
    private final ExternalJobOfferRepository externalOffers;
    private final JobOfferService jobOfferService;
    private final CatalogListingIndexer catalogIndexer;
    private final NotificationService notifications;
    private final AuditService audit;

    public ContentReportService(ContentReportRepository reports, PrepReservationRepository reservations,
                                TrainerRepository trainers, JobOfferRepository offers,
                                ExternalJobOfferRepository externalOffers, JobOfferService jobOfferService,
                                CatalogListingIndexer catalogIndexer, NotificationService notifications,
                                AuditService audit) {
        this.reports = reports;
        this.reservations = reservations;
        this.trainers = trainers;
        this.offers = offers;
        this.externalOffers = externalOffers;
        this.jobOfferService = jobOfferService;
        this.catalogIndexer = catalogIndexer;
        this.notifications = notifications;
        this.audit = audit;
    }

    /* ---------------- candidat ---------------- */

    /** Réservation payée du candidat avec cet expert, sans signalement ouvert : id, sinon null. */
    @Transactional(readOnly = true)
    public Long reportableReservation(User candidate, Long trainerId) {
        if (candidate == null || candidate.getRole() != Role.CANDIDAT) return null;
        return reservations.findByCandidateIdOrderByCreatedAtDesc(candidate.getId()).stream()
                .filter(r -> r.getTrainer() != null && r.getTrainer().getId().equals(trainerId))
                .filter(r -> REPORTABLE_PAYMENT.contains(r.getPaymentStatus()))
                .filter(r -> !reports.existsByReservationIdAndStatusIn(r.getId(), OPEN))
                .map(PrepReservation::getId).findFirst().orElse(null);
    }

    @Transactional
    public Map<String, Object> reportExpert(User candidate, Long reservationId, Map<String, Object> body) {
        requireCandidate(candidate);
        PrepReservation r = reservations.findByIdAndCandidateId(reservationId, candidate.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        if (!REPORTABLE_PAYMENT.contains(r.getPaymentStatus()) || r.getTrainer() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Seule une réservation payée avec un expert peut être signalée.");
        }
        if (reports.existsByReservationIdAndStatusIn(r.getId(), OPEN)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Un signalement est déjà en cours pour cette réservation.");
        }
        ContentReport c = base(candidate, "EXPERT", String.valueOf(r.getTrainer().getId()), r.getTrainer().getFullName(),
                body, EXPERT_REASONS);
        c.setReservationId(r.getId());
        reports.save(c);
        audit.ok("REPORT_EXPERT", candidate, "CONTENT_REPORT", c.getId(), c.getReason());
        return confirmation(c);
    }

    @Transactional
    public Map<String, Object> reportOffer(User candidate, String offerKey, Map<String, Object> body) {
        requireCandidate(candidate);
        String key = offerKey == null ? "" : offerKey.trim();
        String label;
        if (key.matches("\\d+")) {
            JobOffer o = offers.findById(Long.parseLong(key))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offre introuvable"));
            label = o.getTitle() + (o.getOrganization() == null ? "" : " · " + o.getOrganization().getName());
        } else if (key.matches("ext-\\d+")) {
            ExternalJobOffer o = externalOffers.findById(Long.parseLong(key.substring(4)))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offre introuvable"));
            label = o.getTitle() + (o.getCompany() == null ? "" : " · " + o.getCompany());
        } else if (key.matches("web-[0-9a-f]{1,16}")) {
            label = clip(str(body == null ? null : body.get("offerTitle")), 180);
            if (label.isEmpty()) label = "Offre du web";
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Offre inconnue");
        }
        if (reports.existsByTargetTypeAndTargetKeyAndReporterIdAndStatusIn("OFFRE", key, candidate.getId(), OPEN)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Vous avez déjà un signalement en cours pour cette offre.");
        }
        ContentReport c = base(candidate, "OFFRE", key, clip(label, 200), body, OFFER_REASONS);
        reports.save(c);
        audit.ok("REPORT_OFFER", candidate, "CONTENT_REPORT", c.getId(), key);
        return confirmation(c);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> mine(User candidate) {
        return reports.findByReporterIdOrderByCreatedAtDesc(candidate.getId()).stream().map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.getId());
            m.put("targetType", c.getTargetType());
            m.put("targetLabel", c.getTargetLabel());
            m.put("reservationId", c.getReservationId());
            m.put("reasonLabel", reasonLabel(c));
            m.put("status", c.getStatus());
            m.put("statusLabel", STATUSES.get(c.getStatus()));
            m.put("createdAt", c.getCreatedAt());
            return m;
        }).toList();
    }

    public Map<String, Object> reasons() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("EXPERT", EXPERT_REASONS);
        m.put("OFFRE", OFFER_REASONS);
        m.put("statuses", STATUSES);
        return m;
    }

    /* ---------------- administration ---------------- */

    @Transactional(readOnly = true)
    public List<Map<String, Object>> adminList(User admin, String type, String status) {
        requireAdmin(admin);
        return reports.findAllFetched().stream()
                .filter(c -> type == null || type.isBlank() || type.equalsIgnoreCase(c.getTargetType()))
                .filter(c -> status == null || status.isBlank() || status.equalsIgnoreCase(c.getStatus()))
                .map(this::adminView).toList();
    }

    /** Statut, note, et action éventuelle : SUSPEND_EXPERT, REACTIVATE_EXPERT, HIDE_OFFER. */
    @Transactional
    public Map<String, Object> adminUpdate(User admin, Long id, Map<String, Object> body) {
        requireAdmin(admin);
        ContentReport c = reports.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Signalement introuvable"));
        String before = c.getStatus();
        if (body.containsKey("adminNote")) c.setAdminNote(clip(str(body.get("adminNote")), 2000));
        String action = str(body.get("action")).toUpperCase(Locale.ROOT);
        if (!action.isEmpty()) {
            c.setActionTaken(apply(admin, c, action));
            if ("NOUVEAU".equals(c.getStatus())) c.setStatus("EN_COURS");
        }
        if (body.get("status") != null) {
            String st = str(body.get("status")).toUpperCase(Locale.ROOT).replace("É", "E");
            if (!STATUSES.containsKey(st)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Statut inconnu");
            c.setStatus(st);
        }
        c.setUpdatedAt(Instant.now());
        boolean resolvedNow = !OPEN.contains(c.getStatus()) && OPEN.contains(before);
        if (resolvedNow) {
            c.setResolvedAt(Instant.now());
            notifications.push("reports", c.getReporter().getId(), "Votre signalement a été examiné",
                    "Votre signalement concernant « " + c.getTargetLabel() + " » est "
                            + ("TRAITE".equals(c.getStatus()) ? "traité. Merci, les mesures nécessaires ont été prises."
                            : "clôturé sans suite après examen.") + " Pour toute question : support@hirelink.ma.", "INFO");
        }
        reports.save(c);
        audit.ok("REPORT_UPDATED", admin, "CONTENT_REPORT", c.getId(), c.getStatus() + (action.isEmpty() ? "" : " " + action));
        return adminView(c);
    }

    private String apply(User admin, ContentReport c, String action) {
        switch (action) {
            case "SUSPEND_EXPERT", "REACTIVATE_EXPERT" -> {
                if (!"EXPERT".equals(c.getTargetType())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Action réservée aux experts");
                Trainer t = trainers.findById(Long.parseLong(c.getTargetKey()))
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Expert introuvable"));
                boolean suspend = "SUSPEND_EXPERT".equals(action);
                t.setActive(!suspend);
                t.setPublished(!suspend && "APPROVED".equals(t.getVerificationStatus()));
                t.setStatus(suspend ? "SUSPENDED" : "ACTIVE");
                trainers.save(t);
                if (t.getUser() != null) {
                    notifications.push("prep", t.getUser().getId(), suspend ? "Profil expert suspendu" : "Profil expert rétabli",
                            suspend ? "Votre profil expert est suspendu après examen par l'équipe. Contact : support@hirelink.ma."
                                    : "Votre profil expert est de nouveau actif.", suspend ? "WARN" : "INFO");
                }
                return suspend ? "Expert suspendu" : "Expert rétabli";
            }
            case "HIDE_OFFER" -> {
                if (!"OFFRE".equals(c.getTargetType())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Action réservée aux offres");
                String key = c.getTargetKey();
                if (key.matches("\\d+")) {
                    jobOfferService.adminSuspend(admin, Long.parseLong(key), "Offre signalée et examinée par la modération");
                    return "Offre suspendue (recruteur notifié)";
                }
                if (key.startsWith("ext-")) {
                    ExternalJobOffer o = externalOffers.findById(Long.parseLong(key.substring(4)))
                            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offre introuvable"));
                    o.setHiddenByAdmin(true);
                    o.setAvailable(false);
                    externalOffers.save(o);
                    catalogIndexer.syncExternal(o);
                    return "Offre masquée du catalogue";
                }
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette offre du web n'est pas stockée : elle ne peut pas être masquée.");
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Action inconnue");
        }
    }

    private Map<String, Object> adminView(ContentReport c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("targetType", c.getTargetType());
        m.put("targetKey", c.getTargetKey());
        m.put("targetLabel", c.getTargetLabel());
        m.put("reservationId", c.getReservationId());
        m.put("reporterName", c.getReporter().getFullName());
        m.put("reporterEmail", c.getReporter().getEmail());
        m.put("reason", c.getReason());
        m.put("reasonLabel", reasonLabel(c));
        m.put("description", c.getDescription());
        m.put("status", c.getStatus());
        m.put("statusLabel", STATUSES.get(c.getStatus()));
        m.put("adminNote", c.getAdminNote());
        m.put("actionTaken", c.getActionTaken());
        m.put("createdAt", c.getCreatedAt());
        m.put("resolvedAt", c.getResolvedAt());
        if ("EXPERT".equals(c.getTargetType())) {
            trainers.findById(Long.parseLong(c.getTargetKey())).ifPresent(t -> {
                m.put("expertActive", t.isActive());
                m.put("expertStatus", t.getStatus());
            });
        }
        return m;
    }

    private ContentReport base(User reporter, String type, String key, String label, Map<String, Object> body,
                               Map<String, String> allowed) {
        String reason = str(body == null ? null : body.get("reason")).toUpperCase(Locale.ROOT);
        if (!allowed.containsKey(reason)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choisissez un motif.");
        String description = str(body.get("description"));
        if (description.length() < 5) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Décrivez la situation.");
        if (description.length() > 1000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Description : 1000 caractères au maximum.");
        ContentReport c = new ContentReport();
        c.setReporter(reporter);
        c.setTargetType(type);
        c.setTargetKey(key);
        c.setTargetLabel(label);
        c.setReason(reason);
        c.setDescription(description);
        return c;
    }

    private Map<String, Object> confirmation(ContentReport c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("status", c.getStatus());
        m.put("message", "Merci, votre signalement a été transmis à l'équipe HireLink. Vous serez notifié de sa résolution.");
        return m;
    }

    private static String reasonLabel(ContentReport c) {
        return ("EXPERT".equals(c.getTargetType()) ? EXPERT_REASONS : OFFER_REASONS).getOrDefault(c.getReason(), c.getReason());
    }

    private static void requireCandidate(User u) {
        if (u == null || u.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats connectés.");
        }
    }

    private static void requireAdmin(User u) {
        if (u == null || u.getRole() != Role.ADMINISTRATEUR) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé à l'administration.");
    }

    private static Map<String, String> linked(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return Collections.unmodifiableMap(m);
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o).trim(); }

    private static String clip(String s, int n) { return s == null ? "" : s.length() > n ? s.substring(0, n) : s; }
}
