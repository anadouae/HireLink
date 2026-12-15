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

    private static final Set<String> TRAINER_STATUSES = Set.of("ACTIVE", "INACTIVE", "BUSY");
    private static final Set<String> CARD_KEYS = Set.of(
            "pan", "card", "cardnumber", "number", "cvc", "cvv", "cryptogramme");

    private static final Map<String, String> STATUS_FR = Map.of(
            "PENDING", "en attente",
            "CONFIRMED", "à planifier",
            "SCHEDULED", "planifiée",
            "IN_PROGRESS", "en cours",
            "COMPLETED", "terminée",
            "CANCELLED", "annulée"
    );

    private static final Map<String, String> PAYMENT_FR = Map.of(
            "UNPAID", "Non payé",
            "AUTHORIZED", "Montant bloqué",
            "PAID", "Payé",
            "RELEASED", "Libéré",
            "FAILED", "Échec"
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
    private ma.ensat.hirelink.repository.PaymentTransactionRepository paymentTransactions;
    @Autowired
    private PaymentProvider paymentProvider;
    @Autowired
    private ExpertCalendarService calendar;
    @Autowired
    private ma.ensat.hirelink.repository.ExpertSlotRepository expertSlots;
    @Autowired
    private PrepWaitlistService waitlist;
    @Autowired
    private PrepLifecycleService lifecycle;

    /** Temps laissé au candidat pour payer une fois le premier créneau retenu. */
    public static final int FIRST_SLOT_HOLD_MINUTES = 10;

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
        if (body.containsKey("leadTimeHours")) {
            String raw = body.get("leadTimeHours") == null ? "" : str(body.get("leadTimeHours")).trim();
            if (raw.isEmpty() || "null".equals(raw)) {
                p.setLeadTimeHours(null);
            } else {
                p.setLeadTimeHours(range(body.get("leadTimeHours"),
                        (int) ExpertCalendarService.LEAD_TIME.toHours(), ExpertCalendarService.MAX_LEAD_HOURS,
                        "Le préavis doit être compris entre 12 et 168 heures."));
            }
        }
        if (body.containsKey("directContact")) p.setDirectContact(bool(body.get("directContact")));
        if (body.containsKey("contactResponseHours")) {
            Object v = body.get("contactResponseHours");
            p.setContactResponseHours(v == null || str(v).isEmpty() ? null : range(v, 1, 168, "Délai de réponse : de 1 à 168 heures."));
        }
        if (body.containsKey("includedDocuments")) p.setIncludedDocuments(clip(joinItems(body.get("includedDocuments")), 2000));
        if (body.containsKey("contentSummary") && body.get("contentSummary") instanceof java.util.Collection<?>) {
            p.setContentSummary(clip(joinItems(body.get("contentSummary")), 2000));
        }
        if (body.containsKey("sessionPlan")) p.setSessionPlan(clip(planText(body.get("sessionPlan")), 3000));
        packs.save(p);
        audit.ok(id == null ? "PREP_PACK_CREATED" : "PREP_PACK_UPDATED", admin, "PREP_PACK", p.getId(), p.getCode());
        return packAdmin(p);
    }

    /* ---------------- trainers ---------------- */

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ExpertProofService proofService;

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listTrainers(boolean activeOnly) {
        List<Trainer> list = activeOnly ? trainers.findByActiveTrueOrderByFullNameAsc()
                : trainers.findAllByOrderByFullNameAsc();
        Map<Long, ExpertRatingService.Summary> notes = ratings.summaries(list.stream().map(Trainer::getId).toList());
        Map<Long, Long> proofCounts = proofService == null ? Map.of() : proofService.counts(list.stream().map(Trainer::getId).toList());
        return list.stream().map(t -> {
            Map<String, Object> m = trainerMap(t);
            ExpertRatingService.Summary s = notes.get(t.getId());
            m.put("ratingAverage", s == null ? null : s.average());
            m.put("ratingCount", s == null ? 0 : s.count());
            m.put("proofCount", proofCounts.getOrDefault(t.getId(), 0L));
            m.put("bio", t.getBio());
            m.put("headline", t.getHeadline());
            m.put("yearsExperience", t.getYearsExperience());
            m.put("profileUrl", t.getProfileUrl());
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
        if (body.get("published") != null) {
            boolean pub = bool(body.get("published"));
            // Publication réservée aux experts validés (verify) : un expert en attente ou refusé reste invisible.
            if (pub && !t.isVerified()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Validez d'abord le profil de cet expert avant de le publier.");
            }
            t.setPublished(pub);
        }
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
     * vérifié, publié, actif et proposer ce pack. La séance est confirmée au paiement, sans acceptation de l'expert.
     */
    @Transactional
    public Map<String, Object> reserve(User candidate, Long packId, String note, Long trainerId) {
        if (candidate.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        PrepPack pack = packs.findById(packId)
                .filter(PrepPack::isActive)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pack introuvable ou inactif"));
        // Un pack s'achète une fois : tant qu'il est réglé et en cours, un second achat ferait payer deux fois
        // le même accompagnement. Après la fin du pack (ou une annulation), le rachat redevient possible.
        if (reservations.countActivePaidPack(candidate.getId(), pack.getId()) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Vous avez déjà « " + pack.getLabel() + " » en cours. Terminez vos séances avant d'en réserver un nouveau.");
        }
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
                    .filter(Trainer::isVisibleToCandidates)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cet expert n'est pas disponible."));
            if (!trainerPacks.existsByTrainerIdAndPackId(t.getId(), pack.getId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cet expert ne propose pas ce pack.");
            }
            if (!experts.isPackApprovedFor(t, pack.getCode())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Cet expert n'est pas encore vérifié pour « " + pack.getLabel() + " ».");
            }
            r.setTrainer(t);
        }
        // Une seule demande en cours par pack et par expert : rouvrir le tunnel reprend la demande existante
        // au lieu d'en créer une seconde (qui retiendrait à nouveau le crédit du pack).
        Optional<PrepReservation> draft = reservations.findOpenDrafts(candidate.getId(), pack.getId()).stream()
                .filter(x -> java.util.Objects.equals(x.getTrainer() == null ? null : x.getTrainer().getId(), trainerId))
                .findFirst();
        if (draft.isPresent()) {
            PrepReservation existing = draft.get();
            boolean changed = false;
            if (!r.getCandidateNote().isBlank() && !r.getCandidateNote().equals(existing.getCandidateNote())) {
                existing.setCandidateNote(r.getCandidateNote());
                changed = true;
            }
            if (changed) reservations.save(existing);
            return reservationCandidate(existing);
        }
        if (r.getTrainer() != null && experts.isFullFor(r.getTrainer(), candidate.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cet expert a atteint son plafond de " + experts.effectiveMaxActivePacks(r.getTrainer())
                            + " candidats simultanés. Choisissez un autre expert ou laissez HireLink choisir.");
        }
        reservations.save(r);
        audit.ok("PREP_RESERVED", candidate, "PREP_RESERVATION", r.getId(), pack.getCode());
        return reservationCandidate(r);
    }

    /**
     * Créneaux proposés avant le paiement. Avec un expert choisi : tous ses créneaux libres pour la séance 1 du pack
     * sur l'horizon (28 jours). Sans expert : les 3 premiers de chaque expert validé du pack, plafonnés à 12.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> firstSlots(User candidate, Long packId, Long trainerId) {
        if (candidate == null || candidate.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        PrepPack pack = packs.findById(packId).filter(PrepPack::isActive)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pack introuvable ou inactif"));
        int minutes = pack.session(1).minutes();
        List<Trainer> pool = new ArrayList<>();
        if (trainerId != null) {
            Trainer t = trainers.findById(trainerId).filter(Trainer::isVisibleToCandidates)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cet expert n'est pas disponible."));
            if (!trainerPacks.existsByTrainerIdAndPackId(t.getId(), pack.getId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cet expert ne propose pas ce pack.");
            }
            if (!experts.isPackApprovedFor(t, pack.getCode())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Cet expert n'est pas encore vérifié pour « " + pack.getLabel() + " ».");
            }
            pool.add(t);
        } else {
            for (Map<String, Object> m : experts.publishedExperts(null, pack.getCode())) {
                if (Boolean.TRUE.equals(m.get("full"))) continue;
                if (m.get("id") instanceof Number n) trainers.findById(n.longValue()).ifPresent(pool::add);
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Trainer t : pool) {
            if (experts.isFullFor(t, candidate.getId())) continue;
            int remaining = trainerId != null ? 200 : 3;
            for (ExpertCalendarService.FreeSlot f : calendar.bookable(t.getId(), ExpertCalendarService.HORIZON_DAYS, minutes, pack.getId())) {
                if (remaining-- <= 0) break;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("slotId", f.slotId());
                m.put("startsAt", f.start());
                m.put("endsAt", f.start().plus(java.time.Duration.ofMinutes(minutes)));
                m.put("source", f.source());
                m.put("trainerId", t.getId());
                m.put("trainerName", t.getFullName());
                out.add(m);
            }
        }
        out.sort(Comparator.comparing(m -> (Instant) m.get("startsAt")));
        return trainerId != null || out.size() <= 12 ? out : new ArrayList<>(out.subList(0, 12));
    }

    /**
     * Retient le premier créneau de la séance 1 avant le paiement (10 minutes). Sans expert sur la demande,
     * le créneau choisi fixe l'expert de l'accompagnement. Le paiement rend ce créneau ferme.
     */
    @Transactional
    public Map<String, Object> holdFirstSlot(User candidate, Long id, Long slotId, String startsAt, Long trainerId) {
        if (candidate.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        PrepReservation r = reservations.findByIdAndCandidateId(id, candidate.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        if ("CANCELLED".equals(r.getStatus()) || "COMPLETED".equals(r.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette réservation est déjà clôturée.");
        }
        if ("AUTHORIZED".equals(r.getPaymentStatus()) || "PAID".equals(r.getPaymentStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Le paiement est déjà engagé : le créneau retenu ne peut plus être changé ici.");
        }
        Trainer t = r.getTrainer();
        if (t == null && trainerId != null) {
            t = trainers.findById(trainerId).filter(Trainer::isVisibleToCandidates)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cet expert n'est pas disponible."));
            if (!trainerPacks.existsByTrainerIdAndPackId(t.getId(), r.getPack().getId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cet expert ne propose pas ce pack.");
            }
            if (!experts.isPackApprovedFor(t, r.getPack().getCode())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Cet expert n'est pas encore vérifié pour « " + r.getPack().getLabel() + " ».");
            }
            if (experts.isFullFor(t, candidate.getId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Cet expert a atteint son plafond de " + experts.effectiveMaxActivePacks(t) + " candidats simultanés.");
            }
            r.setTrainer(t);
        }
        if (t == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Choisissez un expert ou un créneau avant de retenir une date.");
        }
        if (slotId == null && (startsAt == null || startsAt.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choisissez un créneau.");
        }
        Instant start = slotId == null ? PrepScheduleService.parse(startsAt) : null;
        if (start != null && !start.isAfter(Instant.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ce créneau est déjà passé.");
        }
        // Un seul créneau retenu à la fois : le précédent redevient libre.
        schedule.releaseFor(r);
        Instant heldUntil = Instant.now().plus(java.time.Duration.ofMinutes(FIRST_SLOT_HOLD_MINUTES));
        calendar.hold(t.getId(), r.getId(), 1, r.getPack().session(1).minutes(), slotId, start, heldUntil);
        reservations.save(r);
        audit.ok("PREP_SLOT_HELD", candidate, "PREP_RESERVATION", r.getId(),
                t.getFullName() + " · " + FIRST_SLOT_HOLD_MINUTES + " min");
        return reservationCandidate(r);
    }

    /* ---------------- liste d'attente « me prévenir » ---------------- */

    /**
     * Inscription à la liste d'attente d'un pack, éventuellement pour un expert précis. Refusée quand une place
     * est réellement disponible : l'alerte ne doit pas remplacer une réservation possible.
     */
    @Transactional
    public Map<String, Object> subscribeWaitlist(User candidate, Long packId, Long trainerId) {
        if (candidate.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        PrepPack pack = packs.findById(packId).filter(PrepPack::isActive)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pack introuvable ou inactif"));
        Trainer only = null;
        if (trainerId != null) {
            only = trainers.findById(trainerId).filter(Trainer::isVisibleToCandidates)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cet expert n'est pas disponible."));
            if (!trainerPacks.existsByTrainerIdAndPackId(only.getId(), pack.getId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cet expert ne propose pas ce pack.");
            }
            if (!experts.isPackApprovedFor(only, pack.getCode())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Cet expert n'est pas encore vérifié pour « " + pack.getLabel() + " ».");
            }
        }
        if (!saturated(candidate, pack, only)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Des créneaux sont disponibles : réservez directement, aucune alerte n'est nécessaire.");
        }
        PrepWaitlist w = waitlist.subscribe(candidate, pack, only);
        audit.ok("PREP_WAITLIST_JOINED", candidate, "PREP_WAITLIST", w.getId(),
                pack.getCode() + (only == null ? "" : " · " + only.getFullName()));
        return waitlistRow(w);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listWaitlist(User candidate) {
        if (candidate.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        return waitlist.mine(candidate.getId()).stream().map(this::waitlistRow).toList();
    }

    @Transactional
    public Map<String, Object> unsubscribeWaitlist(User candidate, Long id) {
        if (candidate.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        waitlist.unsubscribe(id, candidate.getId());
        audit.ok("PREP_WAITLIST_LEFT", candidate, "PREP_WAITLIST", id, "");
        return Map.of("deleted", true);
    }

    /** Aucune place réservable : l'expert visé est complet ou sans créneau, ou aucun expert du pack ne l'est. */
    private boolean saturated(User candidate, PrepPack pack, Trainer only) {
        int minutes = pack.session(1).minutes();
        if (only != null) {
            if (experts.isFullFor(only, candidate.getId())) return true;
            return calendar.bookable(only.getId(), ExpertCalendarService.HORIZON_DAYS, minutes, pack.getId()).isEmpty();
        }
        for (Map<String, Object> m : experts.publishedExperts(null, pack.getCode())) {
            if (!(m.get("id") instanceof Number n)) continue;
            Trainer t = trainers.findById(n.longValue()).orElse(null);
            if (t == null || experts.isFullFor(t, candidate.getId())) continue;
            if (!calendar.bookable(t.getId(), ExpertCalendarService.HORIZON_DAYS, minutes, pack.getId()).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private Map<String, Object> waitlistRow(PrepWaitlist w) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", w.getId());
        m.put("packId", w.getPack().getId());
        m.put("packLabel", w.getPack().getLabel());
        m.put("packCode", w.getPack().getCode());
        m.put("trainerId", w.getTrainer() == null ? null : w.getTrainer().getId());
        m.put("trainerName", w.getTrainer() == null ? null : w.getTrainer().getFullName());
        m.put("status", w.getStatus());
        boolean notified = PrepWaitlist.NOTIFIED.equals(w.getStatus());
        m.put("statusLabel", notified ? "Place libérée · à réserver" : "En attente d'une place");
        m.put("notifiedAt", w.getNotifiedAt());
        m.put("createdAt", w.getCreatedAt());
        m.put("position", notified ? null : waitlist.position(w));
        return m;
    }

    @Transactional
    public Map<String, Object> one(User user, Long id) {        if (user.getRole() == Role.CANDIDAT) {
            PrepReservation r = reservations.findByIdAndCandidateId(id, user.getId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
            return reservationCandidate(r);
        }
        if (user.getRole() == Role.FORMATEUR) {
            PrepReservation r = reservations.findById(id)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
            if (r.getTrainer() == null || r.getTrainer().getUser() == null
                    || !r.getTrainer().getUser().getId().equals(user.getId())) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable");
            }
            return reservationCandidate(r);
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Accès refusé");
    }

    @Transactional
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
        PaymentService.rejectCardData(body);
        CardReceipt receipt = CardReceipt.from(body);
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
        if ("PAID".equals(r.getPaymentStatus()) || "AUTHORIZED".equals(r.getPaymentStatus())) {
            return reservationCandidate(r);
        }
        if ("RELEASED".equals(r.getPaymentStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cette demande a été annulée et son montant libéré. Réservez à nouveau.");
        }
        if (r.getAmountTtc() <= 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cette demande ne porte pas de montant à régler. Annulez-la et réservez à nouveau le pack.");
        }
        String sc = str(scenario).toUpperCase(Locale.ROOT);
        if (!"SUCCESS".equals(sc) && !"FAILURE".equals(sc)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Scénario de paiement inconnu");
        }
        // Case d'engagement obligatoire : le serveur refuse aussi le paiement si elle n'est pas cochée.
        if ("SUCCESS".equals(sc) && !r.isCharterAccepted() && !bool(body == null ? null : body.get("charterAccepted"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Cochez la case : « " + PrepLifecycleService.CHARTER_TEXT + " » Aucun montant n'a été débité.");
        }
        // Toutes les dates doivent être retenues, et pas depuis plus de 10 minutes.
        if ("SUCCESS".equals(sc)) {
            String holdIssue = lifecycle.paymentHoldIssue(r);
            if (holdIssue != null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, holdIssue);
            }
        }
        String ref = "PREP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
        // Plafond de charge : vérifié avant tout débit. Un expert choisi au complet fait refuser la demande sans
        // paiement ; sans expert choisi, HireLink écarte les experts complets et cherche un autre.
        Trainer planned = r.getTrainer();
        if (planned == null) planned = experts.suggestTrainer(candidate, r.getPack().getCode());
        if (planned != null && !calendar.isBookable(planned)) {
            if (r.getTrainer() != null && "SUCCESS".equals(sc)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, planned.isSuspended()
                        ? "Cet expert est suspendu : aucun montant n'a été débité. Annulez cette demande et choisissez un autre expert."
                        : "Cet expert n'a pas encore assez d'heures ouvertes : aucun montant n'a été débité. Annulez cette demande et choisissez un autre expert.");
            }
            planned = null;
        }
        if (planned != null && experts.isFullFor(planned, candidate.getId())) {
            if (r.getTrainer() != null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Cet expert vient d'atteindre son plafond de " + experts.effectiveMaxActivePacks(planned)
                                + " candidats simultanés. Aucun montant n'a été débité : annulez cette demande et choisissez un autre expert, ou laissez HireLink choisir.");
            }
            planned = null;
        }
        // Sans expert disponible, un débit immédiat vendrait un accompagnement sans accompagnant : refus avant paiement.
        if ("SUCCESS".equals(sc) && planned == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Aucun expert n'est disponible pour ce pack en ce moment. Aucun montant n'a été débité : réessayez un peu plus tard ou choisissez un autre pack.");
        }
        r.setIdempotencyKey(clip(key, 80));
        if ("SUCCESS".equals(sc)) {
            r.setCharterAccepted(true);
            r.setCharterAcceptedAt(Instant.now());
            PaymentProvider.Outcome auth = paymentProvider.authorize(
                    String.valueOf(r.getAmountTtc()), r.getCurrency(),
                    "Pack « " + r.getPack().getLabel() + " » · réservation n° " + r.getId(), "SUCCESS");
            if (!auth.success()) {
                r.setPaymentStatus("FAILED");
                r.setPaymentRef(auth.reference());
                schedule.releaseFor(r);
                audit.ok("PREP_PAY_FAIL", candidate, "PREP_RESERVATION", r.getId(), auth.reference());
            } else {
                r.setPaymentStatus("AUTHORIZED");
                r.setPaymentRef(auth.reference());
                r.setAuthorizedAt(Instant.now());
                r.setCapturedAt(null);
                r.setReleasedAt(null);
                r.setReleaseReason(null);
                r.setCardLast4(receipt == null ? null : receipt.last4);
                r.setCardBrand(receipt == null ? null : receipt.brand);
                // Sans expert choisi, HireLink attribue le plus pertinent parmi les experts publiés et approuvés pour ce pack.
                boolean autoAssigned = false;
                if (r.getTrainer() == null) {
                    r.setTrainer(planned);
                    autoAssigned = true;
                }
                // Le paiement vaut confirmation : débit immédiat, facture émise, séance 1 fixée.
                try {
                    captureAuthorization(candidate, r);
                } catch (ResponseStatusException e) {
                    // Débit impossible : l'autorisation est libérée et le créneau rendu, aucun montant prélevé.
                    paymentProvider.voidAuthorization(auth.reference());
                    r.setPaymentStatus("FAILED");
                    r.setReleasedAt(Instant.now());
                    r.setReleaseReason("CAPTURE_FAILED");
                    schedule.releaseFor(r);
                    reservations.save(r);
                    audit.log("PREP_CAPTURE_FAILED", candidate, "PREP_RESERVATION", r.getId(), false,
                            String.valueOf(e.getReason()));
                    Map<String, Object> failed = reservationCandidate(r);
                    failed.put("paymentMode", "CARD");
                    failed.put("paymentDisclaimer", "Le débit a échoué : aucun montant n'a été prélevé. Vous pouvez réessayer.");
                    return failed;
                }
                // Les créneaux retenus avant le paiement deviennent fermes ; les séances et la fin du pack sont fixées.
                lifecycle.materializeAfterPayment(r);
                if ("PENDING".equals(r.getStatus())) r.setStatus("CONFIRMED");
                notifyCandidate(r, "Séance confirmée",
                        "Votre paiement de " + r.getAmountTtc() + " " + r.getCurrency()
                                + " a été débité et votre facture est disponible dans Mes factures de packs."
                                + (r.getScheduledAt() != null
                                    ? " Votre 1re séance est fixée au " + PrepScheduleService.format(r.getScheduledAt()) + "."
                                    : " Choisissez votre première séance dans votre espace."));
                if (r.getTrainer() != null && r.getTrainer().getUser() != null) {
                    notifications.push("prep", r.getTrainer().getUser().getId(), "Nouvelle séance confirmée",
                            candidate.getFullName() + " a réservé le pack « " + r.getPack().getLabel() + " »"
                                    + (autoAssigned ? " et HireLink vous l'a attribué" : " et vous a choisi")
                                    + ". Le paiement est réglé"
                                    + (r.getScheduledAt() != null
                                        ? " ; la 1re séance est fixée au " + PrepScheduleService.format(r.getScheduledAt()) + "."
                                        : " ; le candidat choisira la 1re séance dans son espace."),
                            "INFO");
                }
            }
        } else {
            r.setPaymentStatus("FAILED");
            r.setPaymentRef(ref);
            // Échec de paiement : le créneau retenu est rendu tout de suite aux autres candidats.
            schedule.releaseFor(r);
            audit.ok("PREP_PAY_FAIL", candidate, "PREP_RESERVATION", r.getId(), ref);
        }
        reservations.save(r);
        Map<String, Object> out = reservationCandidate(r);
        out.put("paymentMode", "CARD");
        out.put("paymentDisclaimer", "Le paiement débite le montant immédiatement : la séance est confirmée et la facture émise.");
        return out;
    }

    @Transactional
    public Map<String, Object> cancel(User candidate, Long id) {
        if (candidate.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        PrepReservation r = reservations.findByIdAndCandidateId(id, candidate.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        if ("CANCELLED".equals(r.getStatus()) || "COMPLETED".equals(r.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette réservation est déjà clôturée.");
        }
        boolean authorized = "AUTHORIZED".equals(r.getPaymentStatus());
        boolean nothingCaptured = authorized || "UNPAID".equals(r.getPaymentStatus()) || "FAILED".equals(r.getPaymentStatus());
        if (!nothingCaptured) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Le montant a déjà été débité : contactez le support pour un remboursement.");
        }
        if (authorized) releaseAuthorization(candidate, r, "CANCELLED");
        // Le premier créneau retenu est rendu, même si le paiement n'avait pas encore eu lieu.
        schedule.releaseFor(r);
        r.setStatus("CANCELLED");
        reservations.save(r);
        // La place occupée auprès de l'expert redevient libre : le premier inscrit de la liste d'attente est prévenu.
        if (authorized && r.getTrainer() != null) {
            waitlist.notifySeatFreed(r.getPack().getId(), r.getTrainer().getId());
        }
        if (authorized) {
            notifyCandidate(r, "Demande annulée",
                    "Le montant bloqué de " + r.getAmountTtc() + " " + r.getCurrency() + " a été libéré : aucun débit n'a eu lieu.");
        }
        audit.ok("PREP_CANCELLED", candidate, "PREP_RESERVATION", r.getId(), r.getPack().getCode());
        return reservationCandidate(r);
    }

    /* ---------------- espace expert ---------------- */

    @Transactional
    public List<Map<String, Object>> listTrainerReservations(User formateur, Long packId) {
        requireLinkedTrainer(formateur);
        return reservations.findPaidForTrainerUser(formateur.getId()).stream()
                .filter(r -> packId == null || r.getPack().getId().equals(packId))
                .map(this::reservationTrainer)
                .toList();
    }

    /** Débite l'autorisation et émet la facture du pack. Idempotent : un paiement déjà capturé n'est pas rejoué. */
    private void captureAuthorization(User actor, PrepReservation r) {
        if ("PAID".equals(r.getPaymentStatus())) return;
        if (!"AUTHORIZED".equals(r.getPaymentStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Aucun montant autorisé à capturer sur cette réservation.");
        }
        PaymentProvider.Outcome cap = paymentProvider.capture(r.getPaymentRef(), "SUCCESS");
        if (!cap.success()) {
            audit.log("PREP_CAPTURE_FAILED", actor, "PREP_RESERVATION", r.getId(), false, cap.reason());
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Le débit du montant autorisé a échoué. Réessayez ou contactez le support.");
        }
        String capturedRef = cap.reference();
        r.setPaymentStatus("PAID");
        r.setCapturedAt(Instant.now());
        r.setPaymentRef(capturedRef);
        var invoice = billing.issuePackInvoice(r.getCandidate(), r.getPack().getCode(), r.getPack().getLabel(),
                r.getAmountTtc(), capturedRef,
                "Pack ponctuel · réservation n° " + r.getId()
                        + (r.getTrainer() == null ? "" : " · expert " + r.getTrainer().getFullName()) + " · Prix TTC");
        CardReceipt receipt = new CardReceipt(r.getCardLast4(), r.getCardBrand());
        recordPackPayment(r.getCandidate(), invoice, r, r.getIdempotencyKey(), capturedRef, "SUCCESS", receipt);
        audit.ok("PREP_PAY_CAPTURED", actor, "PREP_RESERVATION", r.getId(),
                capturedRef + " · facture " + invoice.getNumber());
    }

    /** Libère une autorisation non capturée : aucun débit n'a lieu. */
    private void releaseAuthorization(User actor, PrepReservation r, String reason) {
        if (!"AUTHORIZED".equals(r.getPaymentStatus())) return;
        PaymentProvider.Outcome voided = paymentProvider.voidAuthorization(r.getPaymentRef());
        if (!voided.success()) {
            audit.log("PREP_RELEASE_FAILED", actor, "PREP_RESERVATION", r.getId(), false, voided.reason());
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La libération du montant a échoué. Réessayez.");
        }
        r.setPaymentStatus("RELEASED");
        r.setReleasedAt(Instant.now());
        r.setReleaseReason(reason);
        audit.ok("PREP_PAY_RELEASED", actor, "PREP_RESERVATION", r.getId(),
                reason + " · " + r.getAmountTtc() + " " + r.getCurrency());
    }

    /**
     * Rattrapage au démarrage : les demandes payées sous l'ancien flux (montant autorisé, en attente
     * d'acceptation) sont débitées, facturées et confirmées comme un paiement du flux actuel.
     * Idempotent : seules les autorisations encore ouvertes sont traitées.
     */
    @Transactional
    public int confirmLegacyAuthorizations() {
        int confirmed = 0;
        for (PrepReservation r : reservations.findLegacyAuthorized()) {
            if (r.getTrainer() == null) continue;
            try {
                // La trace de paiement exige une clé : les demandes forcées sans clé en reçoivent une stable.
                if (r.getIdempotencyKey() == null) r.setIdempotencyKey("legacy-" + r.getId());
                captureAuthorization(null, r);
                lifecycle.materializeAfterPayment(r);
                if ("PENDING".equals(r.getStatus())) r.setStatus("CONFIRMED");
                reservations.save(r);
                notifyCandidate(r, "Séance confirmée",
                        "Votre paiement de " + r.getAmountTtc() + " " + r.getCurrency()
                                + " pour « " + r.getPack().getLabel() + " » a été débité et votre facture est disponible"
                                + " dans Mes factures de packs."
                                + (r.getScheduledAt() != null
                                    ? " Votre 1re séance est fixée au " + PrepScheduleService.format(r.getScheduledAt()) + "."
                                    : " Choisissez votre première séance dans votre espace."));
                audit.ok("PREP_LEGACY_CONFIRMED", null, "PREP_RESERVATION", r.getId(),
                        r.getPaymentRef() + " · " + r.getAmountTtc() + " " + r.getCurrency());
                confirmed++;
            } catch (RuntimeException e) {
                audit.log("PREP_LEGACY_CONFIRM_FAILED", null, "PREP_RESERVATION", r.getId(), false,
                        String.valueOf(e.getMessage()));
            }
        }
        return confirmed;
    }

    /**
     * Job planifié : libère les créneaux retenus dont les 10 minutes de paiement sont écoulées, pour qu'ils
     * redeviennent visibles des autres candidats. Un créneau autorisé ou déjà tenu n'est jamais libéré ici.
     */
    @Transactional
    public int releaseExpiredHolds() {
        int released = 0;
        for (ExpertSlot s : expertSlots.findByHeldUntilBefore(Instant.now())) {
            PrepReservation r = s.getReservationId() == null ? null
                    : reservations.findById(s.getReservationId()).orElse(null);
            if (r != null && ("AUTHORIZED".equals(r.getPaymentStatus()) || "PAID".equals(r.getPaymentStatus()))) continue;
            int no = s.getSessionNo() == null ? 1 : s.getSessionNo();
            if (s.getReservationId() != null) expertSlots.releaseSession(s.getReservationId(), no);
            else { s.setHeldUntil(null); expertSlots.save(s); }
            // Le créneau redevient visible : le premier inscrit en attente de cet expert est prévenu.
            waitlist.notifyNewAvailability(s.getTrainerId(), s.getPackId());
            if (r != null) {
                notifyCandidate(r, "Créneau libéré",
                        "Le créneau retenu pour « " + r.getPack().getLabel() + " » a été libéré : "
                                + FIRST_SLOT_HOLD_MINUTES + " minutes pour payer ne suffisaient pas. "
                                + "Choisissez un nouveau créneau dans votre demande.");
                audit.ok("PREP_SLOT_HOLD_EXPIRED", null, "PREP_RESERVATION", r.getId(), s.getStartsAt().toString());
            }
            released++;
        }
        return released;
    }

    /**
     * L'expert indique que la séance en cours a eu lieu. Après la dernière séance, l'accompagnement est terminé,
     * son gain est calculé et le candidat peut donner son avis.
     */
    @Transactional
    public Map<String, Object> completeSession(User formateur, Long reservationId) {
        return completeSession(formateur, reservationId, null);
    }

    /**
     * L'expert indique que la séance n° {@code sessionNo} (ou la première commencée) a eu lieu.
     * La validation automatique a lieu 24 h après sans signalement ; le pack est libéré à la fin de toutes les séances.
     */
    @Transactional
    public Map<String, Object> completeSession(User formateur, Long reservationId, Integer sessionNo) {
        PrepReservation r = lifecycle.completeSession(formateur, reservationId, sessionNo);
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

    /* ---------------- validation et réglages ---------------- */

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
        // Coordonnées du candidat seulement quand le paiement est réglé (contact possible hors application).
        m.put("candidateEmail", c == null || !"PAID".equals(r.getPaymentStatus()) ? null : c.getEmail());
        m.put("expertSharePct", r.getPack().getExpertSharePct());
        m.put("expertAmount", "PAID".equals(r.getPaymentStatus())
                ? lifecycle.netExpertAmount(r)
                : PrepEarningService.expertShare(java.math.BigDecimal.valueOf(r.getAmountTtc()), r.getPack().getExpertSharePct()));
        return m;
    }

    private Trainer requireLinkedTrainer(User formateur) {
        return experts.requireTrainer(formateur);
    }

    private PrepReservation requirePaidAssigned(User formateur, Long reservationId) {
        requireLinkedTrainer(formateur);
        PrepReservation r = reservations.findById(reservationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        if (!"PAID".equals(r.getPaymentStatus()) && !"AUTHORIZED".equals(r.getPaymentStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Le paiement de cette réservation n'est pas engagé");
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
        m.put("expertSharePct", p.getExpertSharePct());
        m.put("kind", "ONE_SHOT_PACK");
        m.put("notSubscription", true);
        m.put("paymentMode", "CARD");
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
        m.put("leadTimeHours", ExpertCalendarService.effectiveLeadHours(p.getLeadTimeHours(), null));
        m.put("directContact", p.isDirectContact());
        m.put("contactResponseHours", p.getContactResponseHours());
        m.put("maxTargetOffers", p.getMaxTargetOffers());
        m.put("format", "Séances en visioconférence");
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
        m.put("maxPacks", experts.maxPacks());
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
        Map<String, Object> checks = new LinkedHashMap<>();
        checks.put("identity", t.isVerifyIdentity());
        checks.put("qualification", t.isVerifyQualification());
        checks.put("experience", t.isVerifyExperience());
        m.put("checks", checks);
        m.put("checklistAt", t.getVerifyChecklistAt());
        m.put("createdAt", t.getCreatedAt());
        m.put("packIds", experts.packIdsOf(t.getId()));
        m.put("commitmentAccepted", t.isCommitmentAccepted());
        m.put("commitmentAcceptedAt", t.getCommitmentAcceptedAt());
        m.put("penaltyStrikes", t.getPenaltyStrikes());
        m.put("suspended", t.isSuspended());
        m.put("suspendedAt", t.getSuspendedAt());
        m.put("reducedVisibility", t.isReducedVisibility());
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
        m.put("paymentStatusLabel", PAYMENT_FR.getOrDefault(r.getPaymentStatus(), r.getPaymentStatus()));
        m.put("paymentRef", r.getPaymentRef());
        m.put("authorizedAt", r.getAuthorizedAt());
        m.put("capturedAt", r.getCapturedAt());
        m.put("releasedAt", r.getReleasedAt());
        m.put("releaseReason", r.getReleaseReason());
        m.put("amountTtc", r.getAmountTtc());
        m.put("currency", r.getCurrency());
        m.put("reschedules", r.getReschedules());
        m.put("reportLimit", 1);
        m.put("reportWindowHours", PrepScheduleService.REPORT_WINDOW.toHours());
        m.put("rescheduleWindowHours", PrepLifecycleService.RESCHEDULE_WINDOW.toHours());
        m.put("charterText", PrepLifecycleService.CHARTER_TEXT);
        m.put("charterAccepted", r.isCharterAccepted());
        m.put("charterAcceptedAt", r.getCharterAcceptedAt());
        m.put("pricePerSession", lifecycle.sessionPricePaid(r));
        m.put("packEndsAt", r.getPackEndsAt());
        m.put("refundedTotal", r.getRefundedTotal());
        m.put("finalizedAt", r.getFinalizedAt());
        m.put("candidateNote", r.getCandidateNote());
        Trainer t = r.getTrainer();
        boolean paid = "PAID".equals(r.getPaymentStatus());
        m.put("trainerName", t == null ? null : t.getFullName());
        m.put("trainerId", t == null ? null : t.getId());
        m.put("trainerDelivery", t == null ? List.of() : ExpertService.labels(t.getDeliveryMethods(), ExpertService.DELIVERY));
        // E-mail de l'expert communiqué au candidat une fois le paiement réglé.
        m.put("trainerEmail", paid && t != null ? t.getEmail() : null);
        m.put("scheduledAt", r.getScheduledAt());
        // Premier créneau : retenu 10 min le temps de payer, puis ferme dès que le paiement est débité.
        ExpertSlot first = expertSlots.findByReservationIdOrderBySessionNoAsc(r.getId()).stream()
                .filter(x -> x.getSessionNo() != null && x.getSessionNo() == 1).findFirst().orElse(null);
        if (first != null) {
            Map<String, Object> fs = new LinkedHashMap<>();
            fs.put("startsAt", first.getStartsAt());
            fs.put("endsAt", first.getEndsAt());
            fs.put("holdsUntil", first.getHeldUntil());
            fs.put("trainerId", t == null ? null : t.getId());
            fs.put("trainerName", t == null ? null : t.getFullName());
            boolean held = first.getHeldUntil() != null;
            fs.put("state", held ? "HELD" : "BOOKED");
            m.put("firstSlot", fs);
            m.put("dateCertaine", !held);
        } else {
            m.put("firstSlot", null);
            m.put("dateCertaine", false);
        }
        m.put("firstSlotHoldMinutes", FIRST_SLOT_HOLD_MINUTES);
        m.put("sessionCount", r.getPack().getSessionCount());
        m.put("sessionsDone", r.getSessionsDone());
        m.put("progressLabel", "Séance " + Math.min(r.getPack().getSessionCount(), r.getSessionsDone() + ("COMPLETED".equals(r.getStatus()) ? 0 : 1))
                + "/" + r.getPack().getSessionCount());
        m.put("durationWeeks", r.getPack().getDurationWeeks());
        m.put("sessions", paid ? lifecycle.sessionsApi(r, true) : List.of());
        boolean draft = "UNPAID".equals(r.getPaymentStatus()) || "FAILED".equals(r.getPaymentStatus());
        m.put("heldSessions", draft ? lifecycle.heldSessions(r) : List.of());
        m.put("allSessionsHeld", draft && lifecycle.allSessionsHeld(r));
        m.put("holdExpiresAt", draft ? lifecycle.holdExpiresAt(r) : null);
        m.put("holdIssue", draft ? lifecycle.paymentHoldIssue(r) : null);
        m.put("directContact", r.getPack().isDirectContact());
        m.put("contactResponseHours", r.getPack().getContactResponseHours());
        m.put("includedDocuments", r.getPack().getIncludedDocuments());
        m.put("leadTimeHours", ExpertCalendarService.effectiveLeadHours(r.getPack().getLeadTimeHours(),
                r.getTrainer() == null ? null : r.getTrainer().getLeadTimeHours()));
        m.put("maxTargetOffers", r.getPack().getMaxTargetOffers());
        m.put("targets", targetsOf(r));
        m.put("statusLabel", STATUS_FR.getOrDefault(r.getStatus(), r.getStatus()));
        m.put("ratingStars", ratings.starsByReservation(List.of(r.getId())).get(r.getId()));
        m.put("canRate", "COMPLETED".equals(r.getStatus()) && t != null && m.get("ratingStars") == null);
        m.put("createdAt", r.getCreatedAt());
        m.put("updatedAt", r.getUpdatedAt());
        m.put("paymentMode", "CARD");
        m.put("kind", "ONE_SHOT_PACK");
        if (r.getPaymentRef() != null && !r.getPaymentRef().isBlank()) {
            paymentTransactions.findByReference(r.getPaymentRef()).ifPresent(tx -> {
                m.put("cardLast4", tx.getCardLast4() == null ? "" : tx.getCardLast4());
                m.put("cardBrand", tx.getCardBrand() == null ? "" : tx.getCardBrand());
                m.put("provider", CardReceipt.displayProvider(tx.getProvider()));
            });
        }
        // Avant la capture, la transaction n'existe pas encore : le reçu saisi à l'autorisation reste affichable.
        if (m.get("cardLast4") == null && r.getCardLast4() != null) {
            m.put("cardLast4", r.getCardLast4());
            m.put("cardBrand", r.getCardBrand() == null ? "" : r.getCardBrand());
            m.put("provider", CardReceipt.providerCode());
        }
        return m;
    }

    /* ---------------- cycle de vie des séances : délégation ---------------- */

    @Transactional(readOnly = true)
    public Map<String, Object> proposedDates(User candidate, Long reservationId) {
        return lifecycle.proposedDates(candidate, reservationId);
    }

    @Transactional
    public Map<String, Object> scheduleAll(User candidate, Long reservationId, Map<String, Object> body) {
        lifecycle.scheduleAll(candidate, reservationId, body);
        PrepReservation r = reservations.findById(reservationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        Map<String, Object> out = reservationCandidate(r);
        out.put("holdExpiresAt", lifecycle.holdExpiresAt(r));
        return out;
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public Map<String, Object> rescheduleSlots(User candidate, Long reservationId, Integer sessionNo) {
        return lifecycle.rescheduleSlots(candidate, reservationId, sessionNo);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public Map<String, Object> reschedule(User candidate, Long reservationId, Integer sessionNo, Map<String, Object> body) {
        PrepReservation r = lifecycle.reschedule(candidate, reservationId, sessionNo, body);
        return reservationCandidate(r);
    }

    @Transactional
    public Map<String, Object> reportProblem(User actor, Long reservationId, Integer sessionNo, Map<String, Object> body) {
        PrepReservation r = lifecycle.reportProblem(actor, reservationId, sessionNo, body);
        return actor != null && actor.getRole() == Role.FORMATEUR ? reservationTrainer(r) : reservationCandidate(r);
    }

    @Transactional
    public Map<String, Object> resolveExpertCancel(User candidate, Long reservationId, Integer sessionNo, Map<String, Object> body) {
        PrepReservation r = lifecycle.resolveExpertCancel(candidate, reservationId, sessionNo, body);
        return reservationCandidate(r);
    }

    @Transactional
    public Map<String, Object> expertCancel(User formateur, Long reservationId, Integer sessionNo, Map<String, Object> body) {
        PrepReservation r = lifecycle.expertCancel(formateur, reservationId, sessionNo, body);
        return reservationTrainer(r);
    }

    @Transactional
    public Map<String, Object> expertPacks(User formateur, String month) {
        return lifecycle.expertPacks(formateur, month);
    }

    @Transactional
    public Map<String, Object> acceptCommitment(User user) {
        lifecycle.acceptCommitment(user);
        return experts.me(user);
    }

    @Transactional
    public Map<String, Object> lifecycleSettings(User admin) {
        requireAdmin(admin);
        return lifecycle.settings(admin);
    }

    @Transactional
    public Map<String, Object> updateLifecycleSettings(User admin, Map<String, Object> body) {
        requireAdmin(admin);
        return lifecycle.updateSettings(admin, body);
    }

    @Transactional
    public Map<String, Object> runLifecycle(User admin) {
        requireAdmin(admin);
        return lifecycle.processAutomatic();
    }

    private void requireAdmin(User u) {
        if (u == null || u.getRole() != Role.ADMINISTRATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé à l'administration");
        }
    }

    private void recordPackPayment(User candidate, ma.ensat.hirelink.model.BillingInvoice invoice,
                                   PrepReservation r, String idempotencyKey, String ref,
                                   String scenario, CardReceipt receipt) {
        if (invoice == null) return;
        if (paymentTransactions.findByIdempotencyKey(idempotencyKey).isPresent()) return;
        ma.ensat.hirelink.model.PaymentTransaction tx = new ma.ensat.hirelink.model.PaymentTransaction();
        tx.setInvoice(invoice);
        tx.setActorUserId(candidate.getId());
        tx.setIdempotencyKey(idempotencyKey);
        tx.setProvider(CardReceipt.providerCode());
        tx.setReference(ref);
        tx.setAmountTtc(r.getAmountTtc());
        tx.setCurrency(r.getCurrency() == null ? "MAD" : r.getCurrency());
        tx.setScenario(scenario);
        tx.setCompletedAt(java.time.Instant.now());
        tx.setStatus("SUCCESS".equals(scenario)
                ? ma.ensat.hirelink.model.PaymentTransaction.Status.SUCCEEDED
                : ma.ensat.hirelink.model.PaymentTransaction.Status.FAILED);
        if (receipt != null) {
            tx.setCardLast4(receipt.last4);
            tx.setCardBrand(receipt.brand);
        }
        paymentTransactions.save(tx);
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
