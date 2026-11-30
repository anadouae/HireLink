package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.*;
import ma.ensat.hirelink.repository.PrepPackRepository;
import ma.ensat.hirelink.repository.PrepReservationRepository;
import ma.ensat.hirelink.repository.TrainerPackRepository;
import ma.ensat.hirelink.repository.TrainerRepository;
import ma.ensat.hirelink.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

/**
 * T10/T11 : experts partenaires + packs ponctuels (hors abonnements) + paiement.
 * Les documents CV ne sont jamais attachés à la réservation : le formateur travaille hors flux binaire.
 */
@Service
public class PrepService {

    private static final Set<String> STATUSES = Set.of(
            "PENDING", "CONFIRMED", "SCHEDULED", "IN_PROGRESS", "COMPLETED", "CANCELLED");
    private static final Set<String> TRAINER_STATUSES = Set.of("ACTIVE", "INACTIVE", "BUSY");
    private static final Set<String> CARD_KEYS = Set.of(
            "pan", "card", "cardnumber", "number", "cvc", "cvv", "cryptogramme");
    private static final Set<String> PAID_ONLY_STATUSES = Set.of("SCHEDULED", "IN_PROGRESS", "COMPLETED");

    private static final Map<String, String> STATUS_FR = Map.of(
            "PENDING", "en attente",
            "CONFIRMED", "à planifier",
            "SCHEDULED", "planifiée",
            "IN_PROGRESS", "en cours",
            "COMPLETED", "terminée",
            "CANCELLED", "annulée"
    );

    private final TrainerRepository trainers;
    private final PrepPackRepository packs;
    private final PrepReservationRepository reservations;
    private final AuditService audit;
    private final NotificationService notifications;

    @Autowired
    private UserRepository users;
    @Autowired
    private TrainerPackRepository trainerPacks;
    @Autowired
    private ExpertService experts;
    @Autowired
    private PrepScheduleService schedule;
    @Autowired
    private PrepEarningService earnings;
    @Autowired
    private ExpertRatingService ratings;
    @Autowired
    private BillingCatalogService billing;
    @Autowired
    private ma.ensat.hirelink.repository.PrepTargetOfferRepository targets;
    @Autowired
    private ma.ensat.hirelink.repository.JobOfferRepository jobOffers;
    @Autowired
    private PlanPackCreditService planCredits;

    public PrepService(TrainerRepository trainers, PrepPackRepository packs,
                       PrepReservationRepository reservations, AuditService audit,
                       NotificationService notifications) {
        this.trainers = trainers;
        this.packs = packs;
        this.reservations = reservations;
        this.audit = audit;
        this.notifications = notifications;
    }

    /* ---------------- packs (public candidat / admin) ---------------- */

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listActivePacks() {
        return packs.findByActiveTrueOrderBySortOrderAsc().stream().map(this::packPublic).toList();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listAllPacksAdmin() {
        return packs.findAllByOrderBySortOrderAsc().stream().map(this::packAdmin).toList();
    }

    @Transactional
    public Map<String, Object> upsertPack(User admin, Long id, Map<String, Object> body) {
        requireAdmin(admin);
        PrepPack p = id == null ? new PrepPack() : packs.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pack introuvable"));
        String code = str(body.get("code"));
        String label = str(body.get("label"));
        if (label.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Libellé requis");
        if (id == null) {
            if (code.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Code requis");
            if (packs.existsByCodeIgnoreCase(code)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Code pack déjà utilisé");
            }
            p.setCode(code.trim().toUpperCase(Locale.ROOT));
        }
        p.setLabel(clip(label, 120));
        if (body.containsKey("description")) p.setDescription(clip(str(body.get("description")), 2000));
        if (body.containsKey("contentSummary")) p.setContentSummary(clip(str(body.get("contentSummary")), 2000));
        if (body.get("priceTtcMad") != null) {
            int price = num(body.get("priceTtcMad"));
            if (price < 0 || price > 100_000) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tarif TTC invalide");
            }
            p.setPriceTtcMad(price);
        } else if (id == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tarif TTC requis");
        }
        if (body.get("expertSharePct") != null) {
            int pct = num(body.get("expertSharePct"));
            if (pct < 0 || pct > 100) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La part de l'expert doit être comprise entre 0 et 100 %.");
            }
            p.setExpertSharePct(pct);
        }
        if (body.get("sortOrder") != null) p.setSortOrder(num(body.get("sortOrder")));
        if (body.get("active") != null) p.setActive(bool(body.get("active")));
        if (body.get("sessionCount") != null) p.setSessionCount(range(body.get("sessionCount"), 1, 10, "Nombre de séances : de 1 à 10."));
        if (body.get("sessionMinutes") != null) p.setSessionMinutes(range(body.get("sessionMinutes"), 15, 240, "Durée d'une séance : de 15 à 240 minutes."));
        if (body.get("durationWeeks") != null) p.setDurationWeeks(range(body.get("durationWeeks"), 1, 12, "Durée de l'accompagnement : de 1 à 12 semaines."));
        if (body.get("maxTargetOffers") != null) p.setMaxTargetOffers(range(body.get("maxTargetOffers"), 1, 5, "Offres visées : de 1 à 5."));
        if (body.containsKey("directContact")) p.setDirectContact(bool(body.get("directContact")));
        if (body.containsKey("contactResponseHours")) {
            Object v = body.get("contactResponseHours");
            p.setContactResponseHours(v == null || str(v).isEmpty() ? null : range(v, 1, 168, "Délai de réponse : de 1 à 168 heures."));
        }
        if (body.containsKey("includedDocuments")) p.setIncludedDocuments(clip(joinItems(body.get("includedDocuments")), 2000));
        if (body.containsKey("contentSummary") && body.get("contentSummary") instanceof java.util.Collection<?>) {
            p.setContentSummary(clip(joinItems(body.get("contentSummary")), 2000));
        }
        if (body.containsKey("includedPlan")) {
            String plan = str(body.get("includedPlan")).toUpperCase(Locale.ROOT);
            if (plan.isEmpty() || "NONE".equals(plan)) p.setIncludedPlan(null);
            else if (!"PERFORMANCE".equals(plan)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Seule la formule Performance peut inclure un pack.");
            else p.setIncludedPlan(plan);
        }
        if (body.containsKey("includedRule")) {
            String rule = str(body.get("includedRule")).toUpperCase(Locale.ROOT);
            if (!PlanPackCreditService.YEARLY.equals(rule) && !PlanPackCreditService.AFTER_3_MONTHS.equals(rule)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Règle d'inclusion inconnue.");
            }
            p.setIncludedRule(rule);
        }
        if (body.containsKey("sessionPlan")) p.setSessionPlan(clip(planText(body.get("sessionPlan")), 3000));
        packs.save(p);
        audit.ok(id == null ? "PREP_PACK_CREATED" : "PREP_PACK_UPDATED", admin, "PREP_PACK", p.getId(), p.getCode());
        return packAdmin(p);
    }

    /* ---------------- trainers ---------------- */

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listTrainers(boolean activeOnly) {
        List<Trainer> list = activeOnly ? trainers.findByActiveTrueOrderByFullNameAsc()
                : trainers.findAllByOrderByFullNameAsc();
        Map<Long, ExpertRatingService.Summary> notes = ratings.summaries(list.stream().map(Trainer::getId).toList());
        return list.stream().map(t -> {
            Map<String, Object> m = trainerMap(t);
            ExpertRatingService.Summary s = notes.get(t.getId());
            m.put("ratingAverage", s == null ? null : s.average());
            m.put("ratingCount", s == null ? 0 : s.count());
            return m;
        }).toList();
    }

    @Transactional
    public Map<String, Object> upsertTrainer(User admin, Long id, Map<String, Object> body) {
        requireAdmin(admin);
        Trainer t = id == null ? new Trainer() : trainers.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Formateur introuvable"));
        String name = str(body.get("fullName"));
        if (name.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nom requis");
        t.setFullName(clip(name, 120));
        if (body.containsKey("specialties")) t.setSpecialties(clip(str(body.get("specialties")), 400));
        if (body.containsKey("availabilityNote")) t.setAvailabilityNote(clip(str(body.get("availabilityNote")), 500));
        if (body.containsKey("email")) t.setEmail(clip(str(body.get("email")).toLowerCase(Locale.ROOT), 180));
        if (body.containsKey("phone")) t.setPhone(clip(str(body.get("phone")), 40));
        if (body.containsKey("bio")) t.setBio(clip(str(body.get("bio")), 1500));
        if (body.containsKey("profileUrl")) t.setProfileUrl(ExpertService.url(str(body.get("profileUrl"))));
        if (body.containsKey("domains")) {
            t.setDomains(ExpertService.codes(ExpertService.list(body.get("domains")), ExpertService.DOMAINS,
                    "Choisissez au moins un type d'accompagnement (CV, entretien ou complet)."));
        }
        if (body.containsKey("deliveryMethods")) {
            t.setDeliveryMethods(ExpertService.codes(ExpertService.list(body.get("deliveryMethods")), ExpertService.DELIVERY,
                    "Choisissez au moins une façon d'accompagner les candidats."));
        }
        if (body.get("published") != null) t.setPublished(bool(body.get("published")));
        if (body.get("status") != null) {
            String st = str(body.get("status")).toUpperCase(Locale.ROOT);
            if (!TRAINER_STATUSES.contains(st)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Statut formateur invalide");
            }
            t.setStatus(st);
        }
        if (body.get("active") != null) t.setActive(bool(body.get("active")));
        if (body.containsKey("userEmail") || body.containsKey("userId")) {
            t.setUser(resolveTrainerUser(admin, t, body, name));
        }
        trainers.save(t);
        if (body.containsKey("domains") && id != null) {
            // Domaines réduits : les packs hors domaine sont retirés.
            Set<String> domains = ExpertService.split(t.getDomains());
            experts.replacePacks(t, experts.packIdsOf(t.getId()).stream()
                    .filter(pid -> packs.findById(pid).map(p -> domains.contains(p.getCode())).orElse(false)).toList());
        }
        audit.ok(id == null ? "TRAINER_CREATED" : "TRAINER_UPDATED", admin, "TRAINER", t.getId(), t.getFullName());
        return trainerMap(t);
    }

    /* ---------------- reservations candidat ---------------- */

    @Transactional
    public Map<String, Object> reserve(User candidate, Long packId, String note) {
        return reserve(candidate, packId, note, null);
    }

    /**
     * Réservation d'un pack au prix fixé par l'administration. Le candidat peut choisir l'expert : il doit être
     * vérifié, publié, actif et proposer ce pack ; l'expert accepte ensuite la demande une fois le paiement fait.
     */
    @Transactional
    public Map<String, Object> reserve(User candidate, Long packId, String note, Long trainerId) {
        if (candidate.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        PrepPack pack = packs.findById(packId)
                .filter(PrepPack::isActive)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pack introuvable ou inactif"));
        PrepReservation r = new PrepReservation();
        r.setCandidate(candidate);
        r.setPack(pack);
        r.setStatus("PENDING");
        r.setPaymentStatus("UNPAID");
        r.setAmountTtc(pack.getPriceTtcMad());
        r.setCurrency(pack.getCurrency());
        r.setCandidateNote(clip(note, 1000));
        if (trainerId != null) {
            Trainer t = trainers.findById(trainerId)
                    .filter(x -> x.isActive() && x.isPublished() && x.isVerified())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cet expert n'est pas disponible."));
            if (!trainerPacks.existsByTrainerIdAndPackId(t.getId(), pack.getId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cet expert ne propose pas ce pack.");
            }
            r.setTrainer(t);
        }
        Optional<PlanPackCredit> credit = planCredits.available(candidate, pack);
        if (credit.isPresent()) {
            r.setAmountTtc(0);
        }
        reservations.save(r);
        credit.ifPresent(c -> {
            planCredits.attach(c, r.getId());
            r.setPlanCreditId(c.getId());
            reservations.save(r);
        });
        audit.ok("PREP_RESERVED", candidate, "PREP_RESERVATION", r.getId(), pack.getCode() + (credit.isPresent() ? " · inclus" : ""));
        return reservationCandidate(r);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> mine(User candidate) {
        if (candidate.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        return reservations.findByCandidateIdOrderByCreatedAtDesc(candidate.getId()).stream()
                .map(this::reservationCandidate).toList();
    }

    @Transactional
    public Map<String, Object> pay(User candidate, Long id, String scenario, String idempotencyKey, Map<String, Object> body) {
        if (candidate.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        rejectCardData(body);
        String key = str(idempotencyKey);
        if (key.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Clé d'idempotence requise");
        }
        Optional<PrepReservation> byKey = reservations.findByIdempotencyKey(key);
        if (byKey.isPresent()) {
            PrepReservation existing = byKey.get();
            if (!existing.getCandidate().getId().equals(candidate.getId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Clé d'idempotence déjà utilisée");
            }
            return reservationCandidate(existing);
        }
        PrepReservation r = reservations.findByIdAndCandidateId(id, candidate.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        if ("CANCELLED".equals(r.getStatus()) || "COMPLETED".equals(r.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Réservation clôturée");
        }
        if ("PAID".equals(r.getPaymentStatus())) {
            return reservationCandidate(r);
        }
        String sc = str(scenario).toUpperCase(Locale.ROOT);
        if (!"SUCCESS".equals(sc) && !"FAILURE".equals(sc)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Scénario de paiement inconnu");
        }
        String ref = "PREP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
        r.setIdempotencyKey(clip(key, 80));
        if ("SUCCESS".equals(sc)) {
            r.setPaymentStatus("PAID");
            r.setPaymentRef(ref);
            if ("PENDING".equals(r.getStatus())) r.setStatus("CONFIRMED");
            audit.ok("PREP_PAY_OK", candidate, "PREP_RESERVATION", r.getId(), ref);
            billing.issuePackInvoice(candidate, r.getPack().getCode(), r.getPack().getLabel(), r.getAmountTtc(), ref,
                    (r.getPlanCreditId() != null ? "Inclus dans votre abonnement " + planLabel(r.getPack().getIncludedPlan())
                            + " (valeur " + r.getPack().getPriceTtcMad() + " MAD TTC) · " : "Pack ponctuel · ")
                            + "réservation n° " + r.getId()
                            + (r.getTrainer() == null ? "" : " · expert " + r.getTrainer().getFullName()) + " · Prix TTC");
            if (r.getTrainer() != null && r.getTrainer().getUser() != null && r.getTrainerAcceptedAt() == null) {
                notifications.push("prep", r.getTrainer().getUser().getId(), "Nouvelle demande",
                        candidate.getFullName() + " vous a choisi pour le pack « " + r.getPack().getLabel()
                                + " ». Acceptez ou refusez la demande dans votre espace.", "INFO");
            }
        } else {
            r.setPaymentStatus("FAILED");
            r.setPaymentRef(ref);
            audit.ok("PREP_PAY_FAIL", candidate, "PREP_RESERVATION", r.getId(), ref);
        }
        reservations.save(r);
        Map<String, Object> out = reservationCandidate(r);
        out.put("paymentMode", "SIMULATED");
        out.put("paymentDisclaimer", "Prestation ponctuelle, distincte des abonnements HireLink.");
        return out;
    }

    @Transactional
    public Map<String, Object> cancel(User candidate, Long id) {
        if (candidate.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        PrepReservation r = reservations.findByIdAndCandidateId(id, candidate.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        if (!"PENDING".equals(r.getStatus()) || !"UNPAID".equals(r.getPaymentStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Seule une demande en attente et non payée peut être annulée.");
        }
        r.setStatus("CANCELLED");
        reservations.save(r);
        if (r.getPlanCreditId() != null) planCredits.release(r.getId());
        audit.ok("PREP_CANCELLED", candidate, "PREP_RESERVATION", r.getId(), r.getPack().getCode());
        return reservationCandidate(r);
    }

    /* ---------------- admin reservations ---------------- */

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listReservationsAdmin(User admin, String status) {
        requireAdmin(admin);
        List<PrepReservation> list = (status == null || status.isBlank())
                ? reservations.findAllFetched()
                : reservations.findByStatusFetched(status.trim().toUpperCase(Locale.ROOT));
        return list.stream().map(this::reservationAdmin).toList();
    }

    @Transactional
    public Map<String, Object> assignTrainer(User admin, Long reservationId, Long trainerId) {
        requireAdmin(admin);
        PrepReservation r = reservations.findById(reservationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        Trainer t = trainers.findById(trainerId)
                .filter(Trainer::isActive)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expert indisponible"));
        if (!t.isVerified()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vérifiez d'abord le profil de cet expert.");
        }
        if (!trainerPacks.existsByTrainerIdAndPackId(t.getId(), r.getPack().getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Cet expert n'est pas habilité pour « " + r.getPack().getLabel() + " ».");
        }
        if ("CANCELLED".equals(r.getStatus()) || "COMPLETED".equals(r.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Réservation clôturée");
        }
        Long previousId = r.getTrainer() == null ? null : r.getTrainer().getId();
        boolean changed = previousId == null || !previousId.equals(t.getId());
        r.setTrainer(t);
        if (changed) {
            // Nouvel expert : il doit accepter, et l'éventuel créneau de l'ancien expert est libéré.
            r.setTrainerAcceptedAt(null);
            schedule.releaseFor(r);
            if ("SCHEDULED".equals(r.getStatus()) || "IN_PROGRESS".equals(r.getStatus())) r.setStatus("CONFIRMED");
        }
        if ("PAID".equals(r.getPaymentStatus()) && "PENDING".equals(r.getStatus())) {
            r.setStatus("CONFIRMED");
        }
        reservations.save(r);
        audit.ok("PREP_TRAINER_ASSIGNED", admin, "PREP_RESERVATION", r.getId(), t.getFullName());
        if (changed) {
            notifyCandidate(r, "Expert attribué",
                    "L'expert « " + t.getFullName() + " » a été proposé pour votre pack « "
                            + r.getPack().getLabel() + " ». Vous serez prévenu dès qu'il aura accepté.");
            if (t.getUser() != null) {
                notifications.push("prep", t.getUser().getId(), "Nouvelle demande",
                        "Une demande « " + r.getPack().getLabel() + " » vous est proposée. Acceptez-la ou refusez-la depuis votre espace.", "INFO");
            }
        }
        return reservationAdmin(r);
    }

    @Transactional
    public Map<String, Object> setReservationStatus(User admin, Long reservationId, String status, String adminNote) {
        requireAdmin(admin);
        PrepReservation r = reservations.findById(reservationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        String st = str(status).toUpperCase(Locale.ROOT);
        if (!STATUSES.contains(st)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Statut invalide");
        }
        if (!"PAID".equals(r.getPaymentStatus()) && PAID_ONLY_STATUSES.contains(st)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Impossible de passer une demande non payée en cours ou terminée.");
        }
        if ("COMPLETED".equals(st) && r.getTrainer() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Attribuez un expert avant de clôturer la séance.");
        }
        if ("COMPLETED".equals(r.getStatus()) && !"COMPLETED".equals(st)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Une séance terminée ne peut plus changer de statut.");
        }
        String previous = r.getStatus();
        r.setStatus(st);
        if ("CANCELLED".equals(st)) schedule.releaseFor(r);
        if (adminNote != null) r.setAdminNote(clip(adminNote, 1000));
        reservations.save(r);
        if ("COMPLETED".equals(st)) earnings.recordFor(r);
        audit.ok("PREP_STATUS", admin, "PREP_RESERVATION", r.getId(), st);
        if (!st.equals(previous)) {
            String label = STATUS_FR.getOrDefault(st, st.toLowerCase(Locale.ROOT));
            notifyCandidate(r, "Votre préparation avance",
                    "Votre demande pour « " + r.getPack().getLabel() + " » est désormais " + label + ".");
        }
        return reservationAdmin(r);
    }

    /* ---------------- espace expert ---------------- */

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listTrainerReservations(User formateur, Long packId) {
        requireLinkedTrainer(formateur);
        return reservations.findPaidForTrainerUser(formateur.getId()).stream()
                .filter(r -> packId == null || r.getPack().getId().equals(packId))
                .map(this::reservationTrainer)
                .toList();
    }

    /** L'expert accepte la demande (messagerie et planning s'ouvrent) ou la refuse (retour à l'affectation). */
    @Transactional
    public Map<String, Object> trainerDecision(User formateur, Long reservationId, boolean accept) {
        PrepReservation r = requirePaidAssigned(formateur, reservationId);
        if (r.getTrainerAcceptedAt() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Vous avez déjà accepté cette demande.");
        }
        if ("CANCELLED".equals(r.getStatus()) || "COMPLETED".equals(r.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Réservation clôturée");
        }
        Trainer t = r.getTrainer();
        if (accept) {
            r.setTrainerAcceptedAt(Instant.now());
            reservations.save(r);
            audit.ok("PREP_TRAINER_ACCEPTED", formateur, "PREP_RESERVATION", r.getId(), t.getFullName());
            notifyCandidate(r, "Votre expert a accepté",
                    t.getFullName() + " accompagne votre pack « " + r.getPack().getLabel()
                            + " ». Indiquez vos disponibilités et réservez votre séance.");
            return reservationTrainer(r);
        }
        r.setTrainer(null);
        r.setTrainerAcceptedAt(null);
        reservations.save(r);
        audit.ok("PREP_TRAINER_DECLINED", formateur, "PREP_RESERVATION", r.getId(), t.getFullName());
        // La réservation réapparaît sans expert dans la liste d'affectation de l'administration.
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", r.getId());
        out.put("declined", true);
        return out;
    }

    /**
     * L'expert indique que la séance en cours a eu lieu. Après la dernière séance, l'accompagnement est terminé,
     * son gain est calculé et le candidat peut donner son avis.
     */
    @Transactional
    public Map<String, Object> completeSession(User formateur, Long reservationId) {
        PrepReservation r = requirePaidAssigned(formateur, reservationId);
        if (!"SCHEDULED".equals(r.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Seule une séance réservée peut être indiquée comme terminée.");
        }
        if (r.getScheduledAt() == null || r.getScheduledAt().isAfter(Instant.now())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La séance n'a pas encore commencé.");
        }
        int count = r.getPack().getSessionCount();
        r.setSessionsDone(Math.min(count, r.getSessionsDone() + 1));
        String label = "Séance " + r.getSessionsDone() + "/" + count;
        if (r.getSessionsDone() >= count) {
            r.setStatus("COMPLETED");
            r.setScheduledAt(null);
            reservations.save(r);
            earnings.recordFor(r);
            audit.ok("PREP_SESSION_COMPLETED", formateur, "PREP_RESERVATION", r.getId(), r.getPack().getCode());
            notifyCandidate(r, "Accompagnement terminé",
                    "Votre accompagnement « " + r.getPack().getLabel() + " » est terminé (" + label
                            + "). Vous pouvez donner votre avis sur votre expert.");
        } else {
            schedule.refreshSchedule(r);
            reservations.save(r);
            audit.ok("PREP_SESSION_DONE", formateur, "PREP_RESERVATION", r.getId(), label);
            notifyCandidate(r, label + " terminée",
                    "La " + label.toLowerCase(Locale.ROOT) + " de « " + r.getPack().getLabel()
                            + " » est terminée. Réservez la séance suivante dans votre espace.");
        }
        return reservationTrainer(r);
    }

    /* ---------------- offres visées ---------------- */

    @Transactional
    public Map<String, Object> addTarget(User candidate, Long reservationId, Map<String, Object> body) {
        PrepReservation r = reservations.findByIdAndCandidateId(reservationId, candidate.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        if ("CANCELLED".equals(r.getStatus()) || "COMPLETED".equals(r.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Réservation clôturée");
        }
        int max = r.getPack().getMaxTargetOffers();
        if (targets.countByReservationId(r.getId()) >= max) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, max == 1
                    ? "Ce pack prépare une offre visée : retirez-la pour en choisir une autre."
                    : "Ce pack prépare jusqu'à " + max + " offres visées.");
        }
        PrepTargetOffer t = new PrepTargetOffer();
        t.setReservationId(r.getId());
        Object offerId = body == null ? null : body.get("jobOfferId");
        if (offerId != null && !str(offerId).isEmpty()) {
            JobOffer o = jobOffers.findById(Long.parseLong(str(offerId)))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offre introuvable"));
            t.setJobOfferId(o.getId());
            t.setTitle(clip(o.getTitle(), 200));
            t.setCompany(o.getOrganization() == null ? null : clip(o.getOrganization().getName(), 160));
        } else {
            String title = str(body == null ? null : body.get("title"));
            String url = str(body == null ? null : body.get("url"));
            String details = str(body == null ? null : body.get("details"));
            if (title.isEmpty() && url.isEmpty() && details.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Indiquez l'intitulé, le lien ou le texte de l'offre visée.");
            }
            if (!url.isEmpty() && !url.matches("(?i)^https?://[^\\s<>\"']+$")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le lien doit commencer par http:// ou https://");
            }
            t.setTitle(clip(title.isEmpty() ? "Offre visée" : title, 200));
            t.setCompany(clip(str(body.get("company")), 160));
            t.setUrl(clip(url, 500));
            t.setDetails(clip(details, 4000));
            t.setCatalogRef(clip(str(body.get("catalogRef")), 120));
        }
        targets.save(t);
        return reservationCandidate(r);
    }

    @Transactional
    public Map<String, Object> removeTarget(User candidate, Long reservationId, Long targetId) {
        PrepReservation r = reservations.findByIdAndCandidateId(reservationId, candidate.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        PrepTargetOffer t = targets.findById(targetId).filter(x -> x.getReservationId().equals(r.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offre visée introuvable"));
        targets.delete(t);
        return reservationCandidate(r);
    }

    private List<Map<String, Object>> targetsOf(PrepReservation r) {
        return targets.findByReservationIdOrderByIdAsc(r.getId()).stream().map(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.getId());
            m.put("jobOfferId", t.getJobOfferId());
            m.put("title", t.getTitle());
            m.put("company", t.getCompany());
            m.put("url", t.getUrl());
            m.put("details", t.getDetails());
            return m;
        }).toList();
    }

    /* ---------------- gestion des packs (administration) ---------------- */

    /** Ventes par pack, pack le plus choisi, chiffre d'affaires et répartition expert / plateforme ; acheteurs filtrables. */
    @Transactional(readOnly = true)
    public Map<String, Object> packDashboard(User admin, Long packId) {
        requireAdmin(admin);
        List<PrepReservation> paid = reservations.findAllFetched().stream()
                .filter(r -> "PAID".equals(r.getPaymentStatus()) && !"CANCELLED".equals(r.getStatus())).toList();
        List<Map<String, Object>> perPack = new ArrayList<>();
        java.math.BigDecimal revenue = java.math.BigDecimal.ZERO, expert = java.math.BigDecimal.ZERO;
        String top = null;
        long topCount = -1;
        for (PrepPack p : packs.findAllByOrderBySortOrderAsc()) {
            List<PrepReservation> rows = paid.stream().filter(r -> r.getPack().getId().equals(p.getId())).toList();
            java.math.BigDecimal gross = java.math.BigDecimal.ZERO, share = java.math.BigDecimal.ZERO;
            for (PrepReservation r : rows) {
                java.math.BigDecimal g = java.math.BigDecimal.valueOf(r.getAmountTtc());
                gross = gross.add(g);
                java.math.BigDecimal base = r.getPlanCreditId() != null ? java.math.BigDecimal.valueOf(p.getPriceTtcMad()) : g;
                share = share.add(PrepEarningService.expertShare(base, p.getExpertSharePct()));
            }
            Map<String, Object> m = packAdmin(p);
            m.put("sales", rows.size());
            m.put("revenueMad", gross);
            m.put("expertMad", share);
            m.put("platformMad", gross.subtract(share));
            perPack.add(m);
            revenue = revenue.add(gross);
            expert = expert.add(share);
            if (rows.size() > topCount) { topCount = rows.size(); top = p.getLabel(); }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("packs", perPack);
        out.put("totalSales", paid.size());
        out.put("revenueMad", revenue);
        out.put("expertMad", expert);
        out.put("platformMad", revenue.subtract(expert));
        out.put("mostChosen", topCount > 0 ? top : null);
        out.put("buyers", paid.stream().filter(r -> packId == null || r.getPack().getId().equals(packId)).map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("reservationId", r.getId());
            m.put("candidateName", r.getCandidate().getFullName());
            m.put("candidateEmail", r.getCandidate().getEmail());
            m.put("packId", r.getPack().getId());
            m.put("packLabel", r.getPack().getLabel());
            m.put("amountTtc", r.getAmountTtc());
            m.put("trainerName", r.getTrainer() == null ? null : r.getTrainer().getFullName());
            m.put("status", r.getStatus());
            m.put("statusLabel", STATUS_FR.getOrDefault(r.getStatus(), r.getStatus()));
            m.put("progressLabel", "Séance " + r.getSessionsDone() + "/" + r.getPack().getSessionCount());
            m.put("paidAt", r.getUpdatedAt());
            return m;
        }).toList());
        return out;
    }

    private static int range(Object v, int min, int max, String msg) {
        int n;
        try { n = num(v); } catch (RuntimeException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg); }
        if (n < min || n > max) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
        return n;
    }

    /** Liste d'éléments (tableau ou texte, un par ligne ou séparés par « · ») vers le format stocké « a · b ». */
    static String joinItems(Object raw) {
        List<String> items = new ArrayList<>();
        if (raw instanceof java.util.Collection<?> c) {
            for (Object o : c) items.add(str(o));
        } else {
            items.addAll(Arrays.asList(str(raw).split("\\r?\\n|·")));
        }
        return items.stream().map(String::trim).filter(s -> !s.isEmpty()).collect(java.util.stream.Collectors.joining(" · "));
    }

    /** Programme des séances : tableau [{minutes, title}] ou texte « minutes|contenu » par ligne. */
    static String planText(Object raw) {
        if (raw instanceof java.util.Collection<?> c) {
            List<String> lines = new ArrayList<>();
            for (Object o : c) {
                if (o instanceof Map<?, ?> m) {
                    String min = str(m.get("minutes"));
                    String title = str(m.get("title")).replace("|", "/").replaceAll("[\\r\\n]+", " ");
                    lines.add((min.isEmpty() ? "" : min + "|") + title);
                } else {
                    lines.add(str(o));
                }
            }
            return String.join("\n", lines);
        }
        return str(raw);
    }

    private Map<String, Object> reservationTrainer(PrepReservation r) {
        Map<String, Object> m = reservationCandidate(r);
        User c = r.getCandidate();
        m.put("candidateName", c == null ? null : c.getFullName());
        // Coordonnées du candidat seulement après acceptation (contact possible hors application).
        m.put("candidateEmail", c == null || r.getTrainerAcceptedAt() == null ? null : c.getEmail());
        m.put("expertSharePct", r.getPack().getExpertSharePct());
        m.put("expertAmount", PrepEarningService.expertShare(java.math.BigDecimal.valueOf(r.getAmountTtc()), r.getPack().getExpertSharePct()));
        return m;
    }

    private Trainer requireLinkedTrainer(User formateur) {
        return experts.requireTrainer(formateur);
    }

    private PrepReservation requirePaidAssigned(User formateur, Long reservationId) {
        requireLinkedTrainer(formateur);
        PrepReservation r = reservations.findById(reservationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        if (!"PAID".equals(r.getPaymentStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservation non payée");
        }
        if (r.getTrainer() == null || r.getTrainer().getUser() == null
                || !r.getTrainer().getUser().getId().equals(formateur.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cette réservation ne vous est pas attribuée");
        }
        return r;
    }

    private User resolveTrainerUser(User admin, Trainer current, Map<String, Object> body, String fallbackName) {
        Long userId = body.get("userId") instanceof Number n ? n.longValue() : null;
        if (userId == null && body.get("userId") != null && !str(body.get("userId")).isBlank()) {
            try { userId = Long.parseLong(str(body.get("userId"))); } catch (NumberFormatException ignored) { }
        }
        String email = str(body.get("userEmail")).trim().toLowerCase(Locale.ROOT);
        if (userId == null && email.isBlank()) {
            return null;
        }
        User u;
        if (userId != null) {
            u = users.findById(userId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Compte introuvable"));
        } else {
            u = users.findByEmailIgnoreCase(email).orElse(null);
        }
        if (u == null) {
            if (email.isBlank() || !email.contains("@")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Adresse e-mail du formateur requise");
            }
            u = new User();
            u.setEmail(email);
            u.setFullName(fallbackName == null || fallbackName.isBlank() ? email : fallbackName);
            u.setRole(Role.FORMATEUR);
            u.setPasswordHash(null);
            u.setMustSetPassword(true);
            u.setEmailVerified(true);
            u.setProfileComplete(true);
            u.setPlanTier(PlanTier.GRATUIT);
            u = users.save(u);
        } else if (u.getRole() != Role.FORMATEUR) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cette adresse appartient déjà à un autre type de compte");
        }
        final Long uid = u.getId();
        final Long currentId = current.getId();
        trainers.findByUser_Id(uid).ifPresent(other -> {
            if (currentId == null || !other.getId().equals(currentId)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Ce compte formateur est déjà lié à une autre fiche");
            }
        });
        return u;
    }

    /* ---------------- mapping / guards ---------------- */

    private void notifyCandidate(PrepReservation r, String title, String body) {
        User c = r.getCandidate();
        if (c == null || c.getId() == null) return;
        notifications.push("prep", c.getId(), title, body, "INFO");
    }

    private Map<String, Object> packPublic(PrepPack p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("code", p.getCode());
        m.put("label", p.getLabel());
        m.put("description", p.getDescription());
        m.put("contentSummary", p.getContentSummary());
        m.put("priceTtcMad", p.getPriceTtcMad());
        m.put("currency", p.getCurrency());
        m.put("kind", "ONE_SHOT_PACK");
        m.put("notSubscription", true);
        m.put("paymentMode", "SIMULATED");
        m.put("sessionCount", p.getSessionCount());
        m.put("sessionMinutes", p.getSessionMinutes());
        m.put("durationWeeks", p.getDurationWeeks());
        m.put("sessions", p.sessions().stream().map(s -> {
            Map<String, Object> sm = new LinkedHashMap<>();
            sm.put("no", s.no());
            sm.put("minutes", s.minutes());
            sm.put("title", s.title());
            return sm;
        }).toList());
        m.put("totalMinutes", p.sessions().stream().mapToInt(PrepPack.Session::minutes).sum());
        m.put("includedDocuments", p.getIncludedDocuments());
        m.put("directContact", p.isDirectContact());
        m.put("contactResponseHours", p.getContactResponseHours());
        m.put("maxTargetOffers", p.getMaxTargetOffers());
        m.put("format", "Séances en visioconférence");
        m.put("includedPlan", p.getIncludedPlan());
        m.put("includedPlanLabel", p.getIncludedPlan() == null ? null : planLabel(p.getIncludedPlan()));
        m.put("includedRule", p.getIncludedRule());
        m.put("includedRuleLabel", p.getIncludedPlan() == null ? null : PlanPackCreditService.ruleLabel(p.getIncludedRule()));
        return m;
    }

    private static String planLabel(String code) {
        try { return PlanTier.valueOf(code).displayLabel(); } catch (RuntimeException e) { return code; }
    }

    /** Le candidat a-t-il un pack inclus dans son abonnement pour ce pack ? (affichage avant réservation) */
    @Transactional
    public Map<String, Object> inclusion(User candidate, Long packId) {
        PrepPack p = packs.findById(packId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pack introuvable"));
        boolean ok = planCredits.available(candidate, p).isPresent();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("included", ok);
        m.put("amountToPay", ok ? 0 : p.getPriceTtcMad());
        m.put("label", ok ? "Inclus dans votre abonnement " + planLabel(p.getIncludedPlan()) : null);
        return m;
    }

    private Map<String, Object> packAdmin(PrepPack p) {
        Map<String, Object> m = packPublic(p);
        m.put("expertSharePct", p.getExpertSharePct());
        m.put("platformSharePct", 100 - p.getExpertSharePct());
        m.put("active", p.isActive());
        m.put("sortOrder", p.getSortOrder());
        return m;
    }

    private Map<String, Object> trainerMap(Trainer t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.getId());
        m.put("fullName", t.getFullName());
        m.put("specialties", t.getSpecialties());
        m.put("availabilityNote", t.getAvailabilityNote());
        m.put("status", t.getStatus());
        m.put("active", t.isActive());
        User linked = t.getUser();
        m.put("userId", linked == null ? null : linked.getId());
        m.put("userEmail", linked == null ? null : linked.getEmail());
        m.put("email", t.getEmail());
        m.put("phone", t.getPhone());
        m.put("bio", t.getBio());
        m.put("profileUrl", t.getProfileUrl());
        m.put("domainCodes", List.copyOf(ExpertService.split(t.getDomains())));
        m.put("domains", ExpertService.labels(t.getDomains(), ExpertService.DOMAINS));
        m.put("deliveryCodes", List.copyOf(ExpertService.split(t.getDeliveryMethods())));
        m.put("deliveryMethods", ExpertService.labels(t.getDeliveryMethods(), ExpertService.DELIVERY));
        m.put("published", t.isPublished());
        m.put("headline", t.getHeadline());
        m.put("mainSector", t.getMainSector());
        m.put("mainSectorLabel", t.getMainSector() == null ? null : ExpertService.SECTORS.get(t.getMainSector()));
        m.put("secondarySectors", List.copyOf(ExpertService.split(t.getSecondarySectors())));
        m.put("secondarySectorLabels", ExpertService.labels(t.getSecondarySectors(), ExpertService.SECTORS));
        m.put("yearsExperience", t.getYearsExperience());
        m.put("verificationStatus", t.getVerificationStatus());
        m.put("verificationNote", t.getVerificationNote());
        m.put("verifiedAt", t.getVerifiedAt());
        m.put("createdAt", t.getCreatedAt());
        m.put("packIds", experts.packIdsOf(t.getId()));
        return m;
    }

    private Map<String, Object> reservationCandidate(PrepReservation r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getId());
        m.put("packId", r.getPack().getId());
        m.put("packCode", r.getPack().getCode());
        m.put("packLabel", r.getPack().getLabel());
        m.put("status", r.getStatus());
        m.put("paymentStatus", r.getPaymentStatus());
        m.put("paymentRef", r.getPaymentRef());
        m.put("amountTtc", r.getAmountTtc());
        m.put("currency", r.getCurrency());
        m.put("candidateNote", r.getCandidateNote());
        Trainer t = r.getTrainer();
        boolean accepted = t != null && r.getTrainerAcceptedAt() != null;
        m.put("trainerName", t == null ? null : t.getFullName());
        m.put("trainerId", t == null ? null : t.getId());
        m.put("trainerAccepted", accepted);
        m.put("trainerDelivery", t == null ? List.of() : ExpertService.labels(t.getDeliveryMethods(), ExpertService.DELIVERY));
        // E-mail de l'expert communiqué au candidat seulement après acceptation.
        m.put("trainerEmail", accepted ? t.getEmail() : null);
        m.put("scheduledAt", r.getScheduledAt());
        m.put("sessionCount", r.getPack().getSessionCount());
        m.put("sessionsDone", r.getSessionsDone());
        m.put("progressLabel", "Séance " + Math.min(r.getPack().getSessionCount(), r.getSessionsDone() + ("COMPLETED".equals(r.getStatus()) ? 0 : 1))
                + "/" + r.getPack().getSessionCount());
        m.put("durationWeeks", r.getPack().getDurationWeeks());
        m.put("sessions", "PAID".equals(r.getPaymentStatus()) ? schedule.sessionsOf(r, true) : List.of());
        m.put("directContact", r.getPack().isDirectContact());
        m.put("contactResponseHours", r.getPack().getContactResponseHours());
        m.put("includedDocuments", r.getPack().getIncludedDocuments());
        m.put("maxTargetOffers", r.getPack().getMaxTargetOffers());
        m.put("targets", targetsOf(r));
        m.put("includedInPlan", r.getPlanCreditId() != null);
        m.put("includedLabel", r.getPlanCreditId() == null ? null : "Inclus dans votre abonnement " + planLabel(r.getPack().getIncludedPlan()));
        m.put("statusLabel", STATUS_FR.getOrDefault(r.getStatus(), r.getStatus()));
        m.put("ratingStars", ratings.starsByReservation(List.of(r.getId())).get(r.getId()));
        m.put("canRate", "COMPLETED".equals(r.getStatus()) && t != null && m.get("ratingStars") == null);
        m.put("createdAt", r.getCreatedAt());
        m.put("updatedAt", r.getUpdatedAt());
        m.put("paymentMode", "SIMULATED");
        m.put("kind", "ONE_SHOT_PACK");
        return m;
    }

    /** Vue admin : pas de CV ni téléphone ; e-mail pour contact organisationnel uniquement. */
    private Map<String, Object> reservationAdmin(PrepReservation r) {
        Map<String, Object> m = reservationCandidate(r);
        User c = r.getCandidate();
        m.put("candidateId", c.getId());
        m.put("candidateName", c.getFullName());
        m.put("candidateEmail", c.getEmail());
        m.put("trainerId", r.getTrainer() == null ? null : r.getTrainer().getId());
        m.put("adminNote", r.getAdminNote());
        m.put("sessions", "PAID".equals(r.getPaymentStatus()) ? schedule.sessionsOf(r, false) : List.of());
        m.put("piiNote", "Aucun document CV n'est exposé ici. Contact e-mail réservé à l'administration.");
        return m;
    }

    private void requireAdmin(User u) {
        if (u == null || u.getRole() != Role.ADMINISTRATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé à l'administration");
        }
    }

    static void rejectCardData(Map<String, Object> body) {
        if (body == null) return;
        for (String k : body.keySet()) {
            if (k != null && CARD_KEYS.contains(k.toLowerCase(Locale.ROOT))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Données bancaires interdites : le paiement est traité côté serveur.");
            }
        }
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o).trim(); }
    private static int num(Object o) {
        if (o instanceof Number n) return n.intValue();
        return Integer.parseInt(String.valueOf(o).trim());
    }
    private static boolean bool(Object o) {
        if (o instanceof Boolean b) return b;
        return Boolean.parseBoolean(String.valueOf(o));
    }
    private static String clip(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max);
    }
}
