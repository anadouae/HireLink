package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.*;
import ma.ensat.hirelink.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * Cycle de vie d'un pack payé : dates fixes choisies avant paiement, séquestre libéré une seule fois à la fin du pack,
 * report par séance (une seule fois, 48 h avant), signalements, annulations expert, pénalités, remboursements,
 * expiration du pack et espace « Mes packs » de l'expert.
 */
@Service
public class PrepLifecycleService {

    /** Case obligatoire avant paiement : texte exact affiché au candidat et exigé par le serveur. */
    public static final String CHARTER_TEXT =
            "J'ai compris que ces dates sont fixes, que je ne peux pas changer d'expert et qu'il n'y a pas de remboursement, sauf si l'expert annule.";

    public static final Duration RESCHEDULE_WINDOW = PrepScheduleService.REPORT_WINDOW;
    public static final Duration AUTO_VALIDATE_AFTER = Duration.ofHours(24);
    public static final int DEFAULT_MIN_WEEKLY_MINUTES = 360;
    public static final int MAX_RESCHEDULE_OPTIONS = 80;

    private static final ZoneId ZONE = PrepScheduleService.ZONE;
    private static final Map<String, String> SESSION_STATUS_FR = Map.of(
            PrepSession.PLANNED, "À venir",
            PrepSession.REPORTED, "Reportée",
            PrepSession.DONE, "Réalisée",
            PrepSession.LOST_CANDIDATE, "Perdue par le candidat",
            PrepSession.CANCELLED_EXPERT, "Annulée par l'expert",
            PrepSession.REFUNDED, "Remboursée"
    );

    private final PrepReservationRepository reservations;
    private final PrepSessionRepository sessions;
    private final PrepRefundRepository refunds;
    private final PrepSettingsRepository settingsRepo;
    private final ExpertSlotRepository slots;
    private final TrainerRepository trainers;
    private final ExpertCalendarService calendar;
    private final NotificationService notifications;
    private final PaymentProvider paymentProvider;
    private final PrepEarningService earnings;
    private final ExpertService experts;
    private final PrepWaitlistService waitlist;
    @Autowired
    private AuditService audit;

    public PrepLifecycleService(PrepReservationRepository reservations, PrepSessionRepository sessions,
                                PrepRefundRepository refunds,
                                PrepSettingsRepository settingsRepo, ExpertSlotRepository slots,
                                TrainerRepository trainers, ExpertCalendarService calendar,
                                NotificationService notifications, PaymentProvider paymentProvider,
                                PrepEarningService earnings, ExpertService experts, PrepWaitlistService waitlist) {
        this.reservations = reservations;
        this.sessions = sessions;
        this.refunds = refunds;
        this.settingsRepo = settingsRepo;
        this.slots = slots;
        this.trainers = trainers;
        this.calendar = calendar;
        this.notifications = notifications;
        this.paymentProvider = paymentProvider;
        this.earnings = earnings;
        this.experts = experts;
        this.waitlist = waitlist;
    }

    /* ---------------- argent ---------------- */

    public BigDecimal defaultGross(PrepReservation r) {
        return PrepEarningService.defaultGross(r);
    }

    /** Prix d'une séance payé par le candidat : montant réellement payé ÷ nombre de séances (arrondi au centime). */
    public BigDecimal sessionPricePaid(PrepReservation r) {
        int count = Math.max(1, r.getPack().getSessionCount());
        return BigDecimal.valueOf(Math.max(0, r.getAmountTtc())).setScale(2, RoundingMode.HALF_UP)
                .divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
    }

    /** Montant remboursable en espèces pour une séance. */
    public BigDecimal cashRefundForSession(PrepReservation r) {
        BigDecimal paid = BigDecimal.valueOf(Math.max(0, r.getAmountTtc())).setScale(2, RoundingMode.HALF_UP);
        BigDecimal remaining = paid.subtract(r.getRefundedTotal());
        if (remaining.compareTo(BigDecimal.ZERO) <= 0) return BigDecimal.ZERO;
        return sessionPricePaid(r).min(remaining).setScale(2, RoundingMode.HALF_UP);
    }

    /** Brut conservé par le séquestre : prix de référence du pack moins la part de chaque séance remboursée. */
    public BigDecimal retainedGross(PrepReservation r, List<PrepSession> list) {
        BigDecimal base = defaultGross(r);
        long refunded = list == null ? 0 : list.stream().filter(s -> PrepSession.REFUNDED.equals(s.getStatus())).count();
        int count = Math.max(1, r.getPack().getSessionCount());
        BigDecimal unit = base.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
        BigDecimal retained = base.subtract(unit.multiply(BigDecimal.valueOf(refunded)));
        return retained.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : retained.setScale(2, RoundingMode.HALF_UP);
    }

    /** Net de l'expert (85 % par défaut) recalculé sur le brut réellement conservé pour ce pack. */
    public BigDecimal netExpertAmount(PrepReservation r) {
        List<PrepSession> list = sessions.findByReservationIdOrderBySessionNoAsc(r.getId());
        BigDecimal retained = list.isEmpty() ? defaultGross(r) : retainedGross(r, list);
        int pct = r.getPack() == null ? PrepEarningService.EXPERT_SHARE_PCT : r.getPack().getExpertSharePct();
        return PrepEarningService.expertShare(retained, pct);
    }

    /* ---------------- séances : matérialisation ---------------- */

    /**
     * Crée les lignes de séances manquantes d'une réservation (idempotent). Compatible avec les anciennes
     * réservations : les séances déjà tenues (sessionsDone) sont marquées réalisées.
     */
    @Transactional
    public List<PrepSession> ensureSessions(PrepReservation r) {
        List<PrepSession> existing = sessions.findByReservationIdOrderBySessionNoAsc(r.getId());
        Map<Integer, PrepSession> byNo = new HashMap<>();
        existing.forEach(s -> byNo.put(s.getSessionNo(), s));
        Map<Integer, ExpertSlot> slotByNo = new HashMap<>();
        slots.findByReservationIdOrderBySessionNoAsc(r.getId()).forEach(s -> {
            if (s.getSessionNo() != null) slotByNo.put(s.getSessionNo(), s);
        });
        boolean changed = false;
        List<PrepSession> out = new ArrayList<>();
        for (PrepPack.Session def : r.getPack().sessions()) {
            PrepSession ps = byNo.get(def.no());
            if (ps == null) {
                ps = new PrepSession();
                ps.setReservationId(r.getId());
                ps.setSessionNo(def.no());
                ps.setMinutes(def.minutes());
                ps.setTitle(def.title());
                ExpertSlot sl = slotByNo.get(def.no());
                if (sl != null) {
                    ps.setStartsAt(sl.getStartsAt());
                    ps.setEndsAt(sl.getStartsAt().plus(Duration.ofMinutes(def.minutes())));
                }
                if (def.no() <= r.getSessionsDone()) {
                    ps.setStatus(PrepSession.DONE);
                    ps.setCompletedAt(r.getUpdatedAt() == null ? Instant.now() : r.getUpdatedAt());
                    ps.setAutoValidated(true);
                } else {
                    ps.setStatus(PrepSession.PLANNED);
                }
                ps = sessions.save(ps);
                changed = true;
            }
            out.add(ps);
        }
        if (changed) out = sessions.findByReservationIdOrderBySessionNoAsc(r.getId());
        return out;
    }

    /** Au débit : les créneaux retenus deviennent fermes, les séances et la fin du pack sont fixées. */
    @Transactional
    public PrepReservation materializeAfterPayment(PrepReservation r) {
        slots.markHeldFirm(r.getId());
        Map<Integer, ExpertSlot> slotByNo = new HashMap<>();
        for (ExpertSlot s : slots.findByReservationIdOrderBySessionNoAsc(r.getId())) {
            s.setHeldUntil(null);
            if (s.getSessionNo() != null) slotByNo.put(s.getSessionNo(), s);
        }
        List<PrepSession> list = ensureSessions(r);
        for (PrepSession ps : list) {
            ExpertSlot slot = slotByNo.get(ps.getSessionNo());
            if (slot == null) continue;
            if (slot.getMeetingUrl() == null || slot.getMeetingUrl().isBlank()) ensureMeetingUrl(r, slot);
            ps.setStartsAt(slot.getStartsAt());
            ps.setEndsAt(slot.getStartsAt().plus(Duration.ofMinutes(ps.getMinutes())));
            sessions.save(ps);
        }
        Instant first = list.stream().map(PrepSession::getStartsAt).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElse(null);
        Instant base = first != null ? first
                : (r.getCapturedAt() != null ? r.getCapturedAt() : Instant.now());
        r.setPackEndsAt(base.plus(Duration.ofDays(7L * r.getPack().getDurationWeeks())));
        r.setReminderSentAt(null);
        reservations.save(r);
        updateProgress(r);
        return r;
    }

    private void ensureMeetingUrl(PrepReservation r, ExpertSlot slot) {
        String personal = r.getTrainer() == null ? null : r.getTrainer().getVisioLink();
        String url = personal != null && !personal.isBlank() ? personal
                : PrepScheduleService.MEETING_BASE + "HireLink-" + PrepScheduleService.roomToken();
        slots.setMeetingUrl(slot.getId(), url);
        slot.setMeetingUrl(url);
    }

    /* ---------------- séances : vues ---------------- */

    public static String sessionStatusLabel(String status) {
        return SESSION_STATUS_FR.getOrDefault(status, status);
    }

    @Transactional
    public List<Map<String, Object>> sessionsApi(PrepReservation r, boolean participant) {
        List<PrepSession> list = ensureSessions(r);
        Map<Integer, ExpertSlot> slotByNo = new HashMap<>();
        slots.findByReservationIdOrderBySessionNoAsc(r.getId()).forEach(s -> {
            if (s.getSessionNo() != null) slotByNo.put(s.getSessionNo(), s);
        });
        Instant now = Instant.now();
        boolean finalized = r.getFinalizedAt() != null;
        List<Map<String, Object>> out = new ArrayList<>();
        for (PrepSession ps : list) {
            ExpertSlot slot = slotByNo.get(ps.getSessionNo());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", ps.getId());
            m.put("no", ps.getSessionNo());
            m.put("sessionNo", ps.getSessionNo());
            m.put("minutes", ps.getMinutes());
            m.put("title", ps.getTitle());
            m.put("done", PrepSession.DONE.equals(ps.getStatus()));
            m.put("startsAt", ps.getStartsAt());
            m.put("endsAt", ps.getEndsAt());
            m.put("status", ps.getStatus());
            m.put("statusLabel", sessionStatusLabel(ps.getStatus()));
            boolean open = participant && ps.getStartsAt() != null
                    && !now.isBefore(ps.getStartsAt().minus(PrepScheduleService.MEETING_OPENS))
                    && now.isBefore(ps.getStartsAt().plus(Duration.ofMinutes(ps.getMinutes() + 60)));
            m.put("meetingOpen", open);
            m.put("meetingUrl", open && slot != null ? slot.getMeetingUrl() : null);
            m.put("rescheduleUsed", ps.isRescheduleUsed());
            m.put("rescheduleLimit", 1);
            m.put("rescheduleWindowHours", RESCHEDULE_WINDOW.toHours());
            m.put("rescheduleDeadline", ps.getStartsAt() == null ? null : ps.getStartsAt().minus(RESCHEDULE_WINDOW));
            boolean reschedulable = !finalized
                    && (PrepSession.PLANNED.equals(ps.getStatus()) || PrepSession.REPORTED.equals(ps.getStatus()))
                    && !ps.isRescheduleUsed()
                    && (ps.getStartsAt() == null || Duration.between(now, ps.getStartsAt()).compareTo(RESCHEDULE_WINDOW) >= 0);
            m.put("canReschedule", reschedulable);
            m.put("autoValidated", ps.isAutoValidated());
            m.put("completedAt", ps.getCompletedAt());
            m.put("incidentType", ps.getIncidentType());
            m.put("incidentNote", ps.getIncidentNote());
            m.put("cancelledByExpert", ps.isCancelledByExpert());
            m.put("refundedAmount", ps.getRefundedAmount());
            m.put("refundedAt", ps.getRefundedAt());
            m.put("canChooseAfterExpertCancel",
                    participant && !finalized && PrepSession.CANCELLED_EXPERT.equals(ps.getStatus()));
            m.put("canReportProblem", participant && !finalized && !PrepSession.REFUNDED.equals(ps.getStatus()));
            m.put("canExpertComplete", !participant && !finalized
                    && (PrepSession.PLANNED.equals(ps.getStatus()) || PrepSession.REPORTED.equals(ps.getStatus()))
                    && ps.getStartsAt() != null && !ps.getStartsAt().isAfter(now));
            out.add(m);
        }
        return out;
    }

    /** Créneaux actuellement retenus ou fermes d'une réservation (une ligne par séance planifiée). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> heldSessions(PrepReservation r) {
        Instant now = Instant.now();
        List<Map<String, Object>> out = new ArrayList<>();
        for (ExpertSlot s : slots.findByReservationIdOrderBySessionNoAsc(r.getId())) {
            if (s.getSessionNo() == null) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("no", s.getSessionNo());
            m.put("startsAt", s.getStartsAt());
            m.put("endsAt", s.getEndsAt());
            m.put("heldUntil", s.getHeldUntil());
            m.put("expired", s.getHeldUntil() != null && !s.getHeldUntil().isAfter(now));
            m.put("state", s.getHeldUntil() == null ? "BOOKED" : "HELD");
            out.add(m);
        }
        return out;
    }

    @Transactional(readOnly = true)
    public boolean allSessionsHeld(PrepReservation r) {
        Instant now = Instant.now();
        List<ExpertSlot> list = slots.findByReservationIdOrderBySessionNoAsc(r.getId());
        for (int no = 1; no <= r.getPack().getSessionCount(); no++) {
            final int n = no;
            boolean ok = list.stream().anyMatch(s -> s.getSessionNo() != null && s.getSessionNo() == n
                    && s.getHeldUntil() != null && s.getHeldUntil().isAfter(now));
            if (!ok) return false;
        }
        return true;
    }

    @Transactional(readOnly = true)
    public Instant holdExpiresAt(PrepReservation r) {
        return slots.findByReservationIdOrderBySessionNoAsc(r.getId()).stream()
                .map(ExpertSlot::getHeldUntil).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElse(null);
    }

    /** Message bloquant le paiement si toutes les dates ne sont pas retenues ou si le délai de 10 min est écoulé. */
    @Transactional(readOnly = true)
    public String paymentHoldIssue(PrepReservation r) {
        Instant now = Instant.now();
        List<ExpertSlot> list = slots.findByReservationIdOrderBySessionNoAsc(r.getId());
        boolean complete = true;
        for (int no = 1; no <= r.getPack().getSessionCount(); no++) {
            final int n = no;
            if (list.stream().noneMatch(s -> s.getSessionNo() != null && s.getSessionNo() == n && s.getHeldUntil() != null)) {
                complete = false;
                break;
            }
        }
        if (!complete) {
            return "Choisissez et retenez les dates de toutes les séances du pack (" + r.getPack().getSessionCount()
                    + " dates) avant de payer. Aucun montant n'a été débité.";
        }
        boolean expired = list.stream().anyMatch(s -> s.getSessionNo() != null && s.getHeldUntil() != null && !s.getHeldUntil().isAfter(now));
        if (expired) {
            return "Les créneaux retenus ont expiré après " + PrepService.FIRST_SLOT_HOLD_MINUTES
                    + " minutes. Choisissez à nouveau vos dates, puis réglez le paiement. Aucun montant n'a été débité.";
        }
        return null;
    }

    /* ---------------- avant paiement : dates proposées + choix de toutes les dates ---------------- */

    @Transactional(readOnly = true)
    public Map<String, Object> proposedDates(User candidate, Long reservationId) {
        PrepReservation r = candidateReservation(candidate, reservationId);
        if (isClosed(r)) throw conflict("Cette réservation est déjà clôturée.");
        if (!isDraft(r)) throw conflict("Le paiement est déjà engagé : les dates sont fermes.");
        PrepPack pack = r.getPack();
        Trainer t = r.getTrainer();
        if (t == null) throw conflict("Choisissez d'abord un expert : ses disponibilités s'afficheront ensuite.");
        int count = pack.getSessionCount();
        boolean bookable = calendar.isBookable(t);
        Map<Integer, List<ExpertCalendarService.FreeSlot>> freeByNo = new LinkedHashMap<>();
        for (int no = 1; no <= count; no++) {
            int minutes = pack.session(no).minutes();
            freeByNo.put(no, bookable
                    ? calendar.bookable(t.getId(), ExpertCalendarService.HORIZON_DAYS, minutes, pack.getId())
                    : List.of());
        }
        List<Map<String, Object>> proposals = new ArrayList<>();
        if (bookable) {
            int maxProposals = 12;
            for (ExpertCalendarService.FreeSlot f1 : freeByNo.get(1)) {
                if (proposals.size() >= maxProposals) break;
                Instant windowEnd = f1.start().plus(Duration.ofDays(7L * pack.getDurationWeeks()));
                List<ExpertCalendarService.FreeSlot> chosen = new ArrayList<>();
                chosen.add(f1);
                Instant prevEnd = f1.start().plus(Duration.ofMinutes(pack.session(1).minutes()));
                boolean ok = true;
                for (int no = 2; no <= count; no++) {
                    int minutes = pack.session(no).minutes();
                    Instant desired = f1.start().plus(Duration.ofDays(7L * (no - 1)));
                    ExpertCalendarService.FreeSlot best = null;
                    for (ExpertCalendarService.FreeSlot f : freeByNo.get(no)) {
                        if (f.start().isBefore(prevEnd)) continue;
                        if (f.start().plus(Duration.ofMinutes(minutes)).isAfter(windowEnd)) continue;
                        if (f.start().equals(desired)) { best = f; break; }
                        if (best == null) best = f;
                    }
                    if (best == null) { ok = false; break; }
                    chosen.add(best);
                    prevEnd = best.start().plus(Duration.ofMinutes(minutes));
                }
                if (!ok) continue;
                Map<String, Object> pm = new LinkedHashMap<>();
                pm.put("key", "R" + proposals.size());
                pm.put("sameWeekday", true);
                List<Map<String, Object>> list = new ArrayList<>();
                for (int i = 0; i < chosen.size(); i++) {
                    list.add(choiceMap(pack.session(i + 1), chosen.get(i), t));
                }
                pm.put("sessions", list);
                pm.put("packEndsAt", windowEnd);
                proposals.add(pm);
            }
        }
        List<Map<String, Object>> sessionOptions = new ArrayList<>();
        for (int no = 1; no <= count; no++) {
            PrepPack.Session def = pack.session(no);
            Map<String, Object> sm = new LinkedHashMap<>();
            sm.put("no", no);
            sm.put("minutes", def.minutes());
            sm.put("title", def.title());
            List<Map<String, Object>> opts = new ArrayList<>();
            for (ExpertCalendarService.FreeSlot f : freeByNo.get(no)) {
                if (opts.size() >= MAX_RESCHEDULE_OPTIONS) break;
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("slotId", f.slotId());
                o.put("startsAt", f.start());
                o.put("endsAt", f.start().plus(Duration.ofMinutes(def.minutes())));
                o.put("source", f.source());
                o.put("trainerId", t.getId());
                o.put("trainerName", t.getFullName());
                opts.add(o);
            }
            sm.put("slots", opts);
            sessionOptions.add(sm);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reservationId", r.getId());
        out.put("packId", pack.getId());
        out.put("packCode", pack.getCode());
        out.put("packLabel", pack.getLabel());
        out.put("sessionCount", count);
        out.put("durationWeeks", pack.getDurationWeeks());
        out.put("durationDays", 7 * pack.getDurationWeeks());
        out.put("trainerId", t.getId());
        out.put("trainerName", t.getFullName());
        out.put("amountTtc", r.getAmountTtc());
        out.put("currency", r.getCurrency());
        out.put("pricePerSession", sessionPricePaid(r));
        out.put("charterText", CHARTER_TEXT);
        out.put("holdMinutes", PrepService.FIRST_SLOT_HOLD_MINUTES);
        out.put("bookable", bookable);
        out.put("proposals", proposals);
        out.put("sessionOptions", sessionOptions);
        if (!bookable) {
            out.put("unavailableReason", t.isSuspended()
                    ? "Cet expert est suspendu : choisissez un autre expert."
                    : "Cet expert n'a pas encore assez d'heures ouvertes (minimum "
                            + hoursLabel(calendar.minWeeklyMinutes()) + " par semaine). Choisissez un autre expert ou activez une alerte.");
        }
        return out;
    }

    /** Retient toutes les dates choisies (une par séance) pendant 10 minutes, avant paiement. */
    @Transactional
    public Instant scheduleAll(User candidate, Long reservationId, Map<String, Object> body) {
        PrepReservation r = candidateReservation(candidate, reservationId);
        if (isClosed(r)) throw conflict("Cette réservation est déjà clôturée.");
        if (!isDraft(r)) throw conflict("Le paiement est déjà engagé : les dates choisies ne peuvent plus être modifiées ici.");
        PrepPack pack = r.getPack();
        int count = pack.getSessionCount();
        Trainer t = r.getTrainer();
        Long requestedTrainerId = longOrNull(body == null ? null : body.get("trainerId"));
        if (requestedTrainerId != null && (t == null || !t.getId().equals(requestedTrainerId))) {
            Trainer nt = trainers.findById(requestedTrainerId).filter(Trainer::isVisibleToCandidates)
                    .orElseThrow(() -> bad("Cet expert n'est pas disponible."));
            if (!experts.packIdsOf(nt.getId()).contains(pack.getId())) throw bad("Cet expert ne propose pas ce pack.");
            if (!experts.isPackApprovedFor(nt, pack.getCode())) {
                throw bad("Cet expert n'est pas encore vérifié pour « " + pack.getLabel() + " ».");
            }
            if (experts.isFullFor(nt, candidate.getId())) {
                throw conflict("Cet expert a atteint son plafond de " + experts.effectiveMaxActivePacks(nt) + " candidats simultanés.");
            }
            if (!calendar.isBookable(nt)) throw conflict(unavailableExpertMessage(nt));
            t = nt;
        }
        if (t == null) throw bad("Choisissez d'abord un expert avant de choisir vos dates.");
        if (!calendar.isBookable(t)) throw conflict(unavailableExpertMessage(t));

        Map<Integer, Selection> picked = new LinkedHashMap<>();
        Object rawSessions = body == null ? null : body.get("sessions");
        Object rawDates = body == null ? null : body.get("dates");
        if (rawSessions instanceof Collection<?> col && !col.isEmpty()) {
            for (Object o : col) {
                if (!(o instanceof Map<?, ?> m)) throw bad("Format des dates invalide.");
                Integer no = intOrNull(m.get("sessionNo") != null ? m.get("sessionNo") : m.get("no"));
                if (no == null || no < 1 || no > count) throw bad("Séance invalide.");
                if (picked.containsKey(no)) throw bad("Deux dates pour la séance " + no + " : choisissez une seule date par séance.");
                Long slotId = longOrNull(m.get("slotId"));
                Instant startsAt = parseOrNull(m.get("startsAt"));
                if (slotId == null && startsAt == null) throw bad("Choisissez une date pour la séance " + no + ".");
                picked.put(no, new Selection(slotId, startsAt));
            }
        } else if (rawDates instanceof Collection<?> col && !col.isEmpty()) {
            int i = 0;
            for (Object o : col) {
                i++;
                if (i > count) throw bad("Trop de dates : le pack comporte " + count + " séances.");
                Instant s = parseOrNull(o);
                if (s == null) throw bad("Date invalide pour la séance " + i + ".");
                picked.put(i, new Selection(null, s));
            }
        }
        if (picked.size() != count) {
            throw bad("Choisissez une date pour chacune des " + count + " séances du pack : le paiement n'est possible qu'avec toutes les dates.");
        }
        // Les anciens créneaux retenus de cette demande redeviennent libres (rollback automatique en cas d'échec).
        slots.releaseFrom(r.getId(), 1);
        Instant heldUntil = Instant.now().plus(Duration.ofMinutes(PrepService.FIRST_SLOT_HOLD_MINUTES));
        Instant firstStart = null;
        Instant prevEnd = null;
        for (int no = 1; no <= count; no++) {
            Selection sel = picked.get(no);
            PrepPack.Session def = pack.session(no);
            int minutes = def.minutes();
            List<ExpertCalendarService.FreeSlot> free = calendar.bookable(t.getId(), ExpertCalendarService.HORIZON_DAYS, minutes, pack.getId());
            ExpertCalendarService.FreeSlot match = null;
            for (ExpertCalendarService.FreeSlot f : free) {
                if (sel.slotId != null) {
                    if (sel.slotId.equals(f.slotId())) { match = f; break; }
                } else if (sel.startsAt != null && f.start().equals(sel.startsAt)) {
                    match = f;
                    break;
                }
            }
            if (match == null) {
                throw conflict("La date choisie pour la séance " + no + " n'est plus libre. Choisissez une autre date.");
            }
            Instant st = match.start();
            Instant en = st.plus(Duration.ofMinutes(minutes));
            if (firstStart == null) firstStart = st;
            if (prevEnd != null && st.isBefore(prevEnd)) {
                throw bad("Les séances doivent se suivre dans l'ordre : la séance " + no
                        + " doit commencer après la fin de la séance " + (no - 1) + ".");
            }
            if (en.isAfter(firstStart.plus(Duration.ofDays(7L * pack.getDurationWeeks())))) {
                throw bad("Toutes les séances doivent tenir dans la durée du pack (" + pack.getDurationWeeks() + " semaines).");
            }
            prevEnd = en;
            calendar.hold(t.getId(), r.getId(), no, minutes, match.slotId(), match.slotId() == null ? st : null, heldUntil);
        }
        r.setTrainer(t);
        r.setCharterAccepted(false);
        r.setCharterAcceptedAt(null);
        r.setPackEndsAt(null);
        r.setScheduledAt(null);
        r.setReminderSentAt(null);
        reservations.save(r);
        audit.ok("PREP_SLOTS_HELD", candidate, "PREP_RESERVATION", r.getId(),
                count + " séance(s) · " + PrepService.FIRST_SLOT_HOLD_MINUTES + " min");
        return heldUntil;
    }

    private String unavailableExpertMessage(Trainer t) {
        if (t.isSuspended()) return "Cet expert est suspendu : choisissez un autre expert.";
        return "Cet expert n'a pas encore assez d'heures ouvertes (minimum " + hoursLabel(calendar.minWeeklyMinutes())
                + " par semaine) : choisissez un autre expert ou activez une alerte.";
    }

    private Map<String, Object> choiceMap(PrepPack.Session def, ExpertCalendarService.FreeSlot f, Trainer t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("no", def.no());
        m.put("title", def.title());
        m.put("minutes", def.minutes());
        m.put("slotId", f.slotId());
        m.put("startsAt", f.start());
        m.put("endsAt", f.start().plus(Duration.ofMinutes(def.minutes())));
        m.put("source", f.source());
        m.put("trainerId", t.getId());
        m.put("trainerName", t.getFullName());
        return m;
    }

    /* ---------------- report d'une séance (candidat) ---------------- */

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public Map<String, Object> rescheduleSlots(User candidate, Long reservationId, Integer sessionNo) {
        PrepReservation r = candidateReservation(candidate, reservationId);
        requirePaidPack(r);
        if (r.getFinalizedAt() != null) throw conflict("Le pack est clôturé : cette séance ne peut plus être reportée.");
        PrepSession s = sessionOf(r, sessionNo);
        boolean afterCancel = PrepSession.CANCELLED_EXPERT.equals(s.getStatus());
        if (!afterCancel) {
            if (s.isRescheduleUsed()) {
                throw conflict("Cette séance a déjà été reportée une fois : elle ne peut plus être changée.");
            }
            if (!PrepSession.PLANNED.equals(s.getStatus()) && !PrepSession.REPORTED.equals(s.getStatus())) {
                throw conflict("Cette séance n'est plus reportable (" + sessionStatusLabel(s.getStatus()).toLowerCase(Locale.ROOT) + ").");
            }
            if (s.getStartsAt() != null && Duration.between(Instant.now(), s.getStartsAt()).compareTo(RESCHEDULE_WINDOW) < 0) {
                warnRescheduleTooLate(r, s);
                throw conflict("La séance a lieu dans moins de " + RESCHEDULE_WINDOW.toHours()
                        + " heures : elle ne peut plus être reportée. Une absence compte comme séance perdue, sans remboursement.");
            }
        }
        List<ExpertCalendarService.FreeSlot> free = afterCancel
                ? calendar.freeForExisting(r.getTrainer() == null ? null : r.getTrainer().getId(),
                        ExpertCalendarService.HORIZON_DAYS, s.getMinutes(), r.getPack().getId())
                : freeForReschedule(r, s);
        if (!afterCancel && free.isEmpty()) {
            blockReschedule(r, s, "Aucun créneau libre avant la fin du pack : la séance garde sa date.");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reservationId", r.getId());
        out.put("sessionNo", s.getSessionNo());
        out.put("title", s.getTitle());
        out.put("minutes", s.getMinutes());
        out.put("currentStartsAt", s.getStartsAt());
        out.put("packEndsAt", r.getPackEndsAt());
        out.put("rescheduleWindowHours", RESCHEDULE_WINDOW.toHours());
        out.put("mode", afterCancel ? "REBOOK" : "RESCHEDULE");
        List<Map<String, Object>> options = new ArrayList<>();
        for (ExpertCalendarService.FreeSlot f : free) {
            if (options.size() >= MAX_RESCHEDULE_OPTIONS) break;
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("slotId", f.slotId());
            o.put("startsAt", f.start());
            o.put("endsAt", f.start().plus(Duration.ofMinutes(s.getMinutes())));
            o.put("source", f.source());
            options.add(o);
        }
        out.put("slots", options);
        return out;
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public PrepReservation reschedule(User candidate, Long reservationId, Integer sessionNo, Map<String, Object> body) {
        PrepReservation r = candidateReservation(candidate, reservationId);
        requirePaidPack(r);
        if (r.getFinalizedAt() != null) throw conflict("Le pack est clôturé : cette séance ne peut plus être reportée.");
        PrepSession s = sessionOf(r, sessionNo);
        if (s.isRescheduleUsed()) {
            throw conflict("Cette séance a déjà été reportée une fois : elle ne peut plus être changée.");
        }
        if (!PrepSession.PLANNED.equals(s.getStatus()) && !PrepSession.REPORTED.equals(s.getStatus())) {
            throw conflict("Cette séance n'est plus reportable (" + sessionStatusLabel(s.getStatus()).toLowerCase(Locale.ROOT) + ").");
        }
        boolean pickingFromScratch = s.getStartsAt() == null;
        if (!pickingFromScratch && Duration.between(Instant.now(), s.getStartsAt()).compareTo(RESCHEDULE_WINDOW) < 0) {
            warnRescheduleTooLate(r, s);
            throw conflict("La séance a lieu dans moins de " + RESCHEDULE_WINDOW.toHours()
                    + " heures : elle ne peut plus être reportée. Une absence compte comme séance perdue, sans remboursement.");
        }
        Long slotId = longOrNull(body == null ? null : body.get("slotId"));
        Instant wanted = parseOrNull(body == null ? null : body.get("startsAt"));
        if (slotId == null && wanted == null) throw bad("Choisissez une nouvelle date pour cette séance.");
        List<ExpertCalendarService.FreeSlot> free = freeForReschedule(r, s);
        if (free.isEmpty()) {
            blockReschedule(r, s, "Aucun créneau libre avant la fin du pack : la séance garde sa date.");
            throw conflict("Aucun créneau libre avant la fin du pack : la séance garde sa date.");
        }
        ExpertCalendarService.FreeSlot match = null;
        for (ExpertCalendarService.FreeSlot f : free) {
            if (slotId != null && slotId.equals(f.slotId())) { match = f; break; }
            if (slotId == null && wanted != null && f.start().equals(wanted)) { match = f; break; }
        }
        if (match == null) throw conflict("Choisissez un créneau libre dans les dates proposées.");
        if (!pickingFromScratch && match.start().equals(s.getStartsAt())) {
            throw bad("Choisissez une autre date que la date actuelle de la séance.");
        }
        Instant oldStart = s.getStartsAt();
        slots.releaseSession(r.getId(), s.getSessionNo());
        ExpertSlot locked = calendar.lock(r.getTrainer().getId(), r.getId(), s.getSessionNo(), s.getMinutes(),
                match.slotId(), match.slotId() == null ? match.start() : null);
        ensureMeetingUrl(r, locked);
        Instant newStart = locked.getStartsAt();
        Instant newEnd = newStart.plus(Duration.ofMinutes(s.getMinutes()));
        s.setStartsAt(newStart);
        s.setEndsAt(newEnd);
        s.setStatus(PrepSession.REPORTED);
        s.setRescheduleUsed(true);
        s.setReminderSentAt(null);
        s.setLimitWarnedAt(null);
        sessions.save(s);
        r.setReschedules(r.getReschedules() + 1);
        updateProgress(r);
        String when = PrepScheduleService.format(newStart);
        notifyCandidate(r, "Séance reportée",
                "Votre séance " + s.getSessionNo() + "/" + r.getPack().getSessionCount() + " « " + s.getTitle()
                        + " » est reportée au " + when + ". C'est confirmé immédiatement, sans validation de l'expert."
                        + " Cette séance ne pourra plus être reportée une seconde fois.", "PREP_SESSION");
        notifyExpert(r, "Séance reportée",
                r.getCandidate().getFullName() + " a reporté la séance " + s.getSessionNo() + " de « "
                        + r.getPack().getLabel() + " »"
                        + (oldStart == null ? "" : " du " + PrepScheduleService.format(oldStart))
                        + " au " + when + ".");
        audit.ok("PREP_SESSION_RESCHEDULED", candidate, "PREP_RESERVATION", r.getId(),
                "séance " + s.getSessionNo() + " · " + (oldStart == null ? "sans date" : PrepScheduleService.format(oldStart))
                        + " → " + PrepScheduleService.format(newStart));
        return r;
    }

    private List<ExpertCalendarService.FreeSlot> freeForReschedule(PrepReservation r, PrepSession s) {
        List<ExpertCalendarService.FreeSlot> free = calendar.freeForExisting(r.getTrainer().getId(),
                ExpertCalendarService.HORIZON_DAYS, s.getMinutes(), r.getPack().getId());
        Instant limit = r.getPackEndsAt();
        List<ExpertCalendarService.FreeSlot> out = new ArrayList<>();
        for (ExpertCalendarService.FreeSlot f : free) {
            Instant end = f.start().plus(Duration.ofMinutes(s.getMinutes()));
            if (s.getStartsAt() != null && f.start().equals(s.getStartsAt())) continue;
            if (limit != null && end.isAfter(limit)) continue;
            out.add(f);
        }
        return out;
    }

    private void warnRescheduleTooLate(PrepReservation r, PrepSession s) {
        if (s.getLimitWarnedAt() != null) return;
        s.setLimitWarnedAt(Instant.now());
        sessions.save(s);
        notifyCandidate(r, "Report impossible : moins de 48 heures",
                "La séance " + s.getSessionNo() + " du " + PrepScheduleService.format(s.getStartsAt())
                        + " a lieu dans moins de 48 heures : elle ne peut plus être reportée. En cas d'absence, elle compte comme perdue, sans remboursement.", "PREP_ALERT");
        audit.ok("PREP_RESCHEDULE_TOO_LATE", null, "PREP_RESERVATION", r.getId(), "séance " + s.getSessionNo());
    }

    private void blockReschedule(PrepReservation r, PrepSession s, String message) {
        notifyCandidate(r, "Report impossible : aucun créneau libre",
                message + " Vous pouvez conserver cette date ou demander le remboursement de cette séance si l'expert annule.", "PREP_ALERT");
    }

    /* ---------------- séances : fin, signalements, annulation expert ---------------- */

    /**
     * L'expert marque une séance comme réalisée (séance n° sessionNo, ou la première séance commencée).
     * Sans sessionNo, comportement historique : la première séance non clôturée déjà commencée.
     */
    @Transactional
    public PrepReservation completeSession(User formateur, Long reservationId, Integer sessionNo) {
        Trainer t = experts.requireTrainer(formateur);
        PrepReservation r = trainerPaidReservation(t, reservationId);
        if (r.getFinalizedAt() != null) throw conflict("Ce pack est déjà terminé.");
        List<PrepSession> list = ensureSessions(r);
        Instant now = Instant.now();
        PrepSession target;
        if (sessionNo != null) {
            target = list.stream().filter(s -> s.getSessionNo() == sessionNo).findFirst()
                    .orElseThrow(() -> notFound("Séance introuvable"));
            if (target.isTerminal() || PrepSession.CANCELLED_EXPERT.equals(target.getStatus())) {
                throw conflict("Cette séance est déjà clôturée.");
            }
            if (target.getStartsAt() == null || target.getStartsAt().isAfter(now)) {
                throw conflict("La séance n'a pas encore commencé.");
            }
        } else {
            target = list.stream()
                    .filter(s -> (PrepSession.PLANNED.equals(s.getStatus()) || PrepSession.REPORTED.equals(s.getStatus()))
                            && s.getStartsAt() != null && !s.getStartsAt().isAfter(now))
                    .min(Comparator.comparing(PrepSession::getStartsAt)).orElse(null);
            if (target == null) throw conflict("Aucune séance commencée à marquer comme terminée.");
        }
        target.setStatus(PrepSession.DONE);
        target.setCompletedAt(now);
        sessions.save(target);
        List<PrepSession> updated = sessions.findByReservationIdOrderBySessionNoAsc(r.getId());
        updateProgress(r);
        int count = r.getPack().getSessionCount();
        audit.ok("PREP_SESSION_COMPLETED", formateur, "PREP_RESERVATION", r.getId(),
                "séance " + target.getSessionNo() + "/" + count + (sessionNo == null ? "" : " · explicite"));
        notifyCandidate(r, "Séance " + target.getSessionNo() + "/" + count + " terminée",
                "La séance « " + target.getTitle() + " » de votre pack « " + r.getPack().getLabel()
                        + " » est validée comme réalisée.", "PREP_SESSION");
        if (updated.stream().allMatch(PrepSession::isTerminal)) finalizePack(r, updated);
        return r;
    }

    /**
     * Signalement depuis la page d'une séance (candidat ou expert) :
     * CANDIDATE_ABSENT (expert), EXPERT_ABSENT / EXPERT_NO_SHOW / EXPERT_CANCEL (candidat).
     */
    @Transactional
    public PrepReservation reportProblem(User actor, Long reservationId, Integer sessionNo, Map<String, Object> body) {
        if (actor == null) throw forbidden("Accès refusé");
        boolean candidateSide = actor.getRole() == Role.CANDIDAT;
        PrepReservation r;
        if (candidateSide) {
            r = reservations.findByIdAndCandidateId(reservationId, actor.getId())
                    .orElseThrow(() -> notFound("Réservation introuvable"));
        } else if (actor.getRole() == Role.FORMATEUR) {
            Trainer t = experts.requireTrainer(actor);
            r = reservations.findById(reservationId).orElseThrow(() -> notFound("Réservation introuvable"));
            if (r.getTrainer() == null || !r.getTrainer().getId().equals(t.getId())) {
                throw forbidden("Cette réservation ne vous est pas attribuée");
            }
        } else {
            throw forbidden("Accès refusé");
        }
        requirePaidPack(r);
        if (r.getFinalizedAt() != null) throw conflict("Ce pack est clôturé.");
        PrepSession s = sessionOf(r, sessionNo);
        String type = str(body == null ? null : body.get("type")).toUpperCase(Locale.ROOT);
        String note = str(body == null ? null : body.get("note"));
        Instant now = Instant.now();
        switch (type) {
            case "CANDIDATE_ABSENT" -> {
                if (candidateSide) throw forbidden("Seul l'expert peut signaler l'absence du candidat.");
                if (!PrepSession.PLANNED.equals(s.getStatus()) && !PrepSession.REPORTED.equals(s.getStatus())) {
                    throw conflict("Cette séance est déjà clôturée.");
                }
                if (s.getStartsAt() == null || s.getStartsAt().isAfter(now)) {
                    throw conflict("La séance n'a pas encore commencé : l'absence ne peut pas encore être constatée.");
                }
                s.setStatus(PrepSession.LOST_CANDIDATE);
                s.setIncidentType("CANDIDATE_ABSENT");
                s.setIncidentNote(clip(note, 1000));
                s.setIncidentAt(now);
                s.setCompletedAt(now);
                sessions.save(s);
                slots.releaseSession(r.getId(), s.getSessionNo());
                updateProgress(r);
                notifyCandidate(r, "Séance perdue : absence constatée",
                        "Votre absence à la séance " + s.getSessionNo() + "/" + r.getPack().getSessionCount()
                                + " « " + s.getTitle() + " » est enregistrée par l'expert. La séance est perdue, sans remboursement, et sera réglée à l'expert.", "PREP_ALERT");
                audit.ok("PREP_SESSION_LOST", actor, "PREP_RESERVATION", r.getId(),
                        "séance " + s.getSessionNo() + " · CANDIDATE_ABSENT");
                List<PrepSession> updated = sessions.findByReservationIdOrderBySessionNoAsc(r.getId());
                if (updated.stream().allMatch(PrepSession::isTerminal)) finalizePack(r, updated);
                return r;
            }
            case "EXPERT_ABSENT", "EXPERT_NO_SHOW", "EXPERT_CANCEL" -> {
                if (!candidateSide) throw forbidden("Seul le candidat peut signaler l'absence de l'expert.");
                if (!PrepSession.PLANNED.equals(s.getStatus()) && !PrepSession.REPORTED.equals(s.getStatus())) {
                    throw conflict("Cette séance est déjà clôturée.");
                }
                if (s.getStartsAt() == null || s.getStartsAt().isAfter(now)) {
                    throw conflict("La séance n'a pas encore commencé : l'absence de l'expert ne peut pas encore être signalée.");
                }
                applyExpertFault(r, s, type, note, actor);
                return r;
            }
            default -> throw bad("Type de signalement invalide.");
        }
    }

    /** L'expert annule une séance réservée : pénalité + candidat jamais pénalisé (nouvelle date ou remboursement). */
    @Transactional
    public PrepReservation expertCancel(User formateur, Long reservationId, Integer sessionNo, Map<String, Object> body) {
        Trainer t = experts.requireTrainer(formateur);
        PrepReservation r = trainerPaidReservation(t, reservationId);
        if (r.getFinalizedAt() != null) throw conflict("Ce pack est déjà terminé.");
        PrepSession s = sessionOf(r, sessionNo);
        if (!PrepSession.PLANNED.equals(s.getStatus()) && !PrepSession.REPORTED.equals(s.getStatus())) {
            throw conflict("Cette séance n'est plus annulable (" + sessionStatusLabel(s.getStatus()).toLowerCase(Locale.ROOT) + ").");
        }
        applyExpertFault(r, s, "EXPERT_CANCEL", str(body == null ? null : body.get("note")), formateur);
        return r;
    }

    private void applyExpertFault(PrepReservation r, PrepSession s, String type, String note, User actor) {
        if (s.isTerminal() || PrepSession.CANCELLED_EXPERT.equals(s.getStatus())) {
            throw conflict("Cette séance est déjà clôturée.");
        }
        Instant originalStart = s.getStartsAt();
        s.setStatus(PrepSession.CANCELLED_EXPERT);
        s.setCancelledByExpert(true);
        s.setIncidentType(type == null ? "EXPERT_CANCEL" : type);
        s.setIncidentNote(clip(note, 1000));
        s.setIncidentAt(Instant.now());
        sessions.save(s);
        slots.releaseSession(r.getId(), s.getSessionNo());
        updateProgress(r);
        Trainer t = r.getTrainer();
        int strike = t == null ? 0 : strikeTrainer(t, r, s, type);
        if (t == null || !t.isSuspended()) {
            String when = originalStart == null ? "" : " du " + PrepScheduleService.format(originalStart);
            BigDecimal price = sessionPricePaid(r);
            notifyCandidate(r, "Séance annulée par l'expert",
                    "La séance " + s.getSessionNo() + "/" + r.getPack().getSessionCount() + " « " + s.getTitle() + " »"
                            + when + " a été annulée par l'expert. Vous n'êtes pas pénalisé : choisissez une nouvelle date avec le même expert"
                            + " (la fin du pack est reportée d'autant) ou demandez le remboursement de cette séance ("
                            + price.stripTrailingZeros().toPlainString() + " " + r.getCurrency()
                            + ", commission incluse ; l'expert n'est pas payé pour cette séance).", "PREP_ALERT");
        }
        audit.ok("PREP_EXPERT_FAULT", actor, "PREP_RESERVATION", r.getId(),
                "séance " + s.getSessionNo() + " · " + (type == null ? "EXPERT_CANCEL" : type) + " · pénalité " + strike);
    }

    private int strikeTrainer(Trainer t, PrepReservation r, PrepSession s, String cause) {
        int n = t.getPenaltyStrikes() + 1;
        t.setPenaltyStrikes(n);
        trainers.save(t);
        audit.ok("PREP_TRAINER_STRIKE", null, "TRAINER", t.getId(),
                "pénalité " + n + " · " + cause + " · pack « " + r.getPack().getLabel() + " »"
                        + (s == null ? "" : " séance " + s.getSessionNo()));
        if (t.getUser() != null) {
            if (n == 1) {
                notifications.push("prep", t.getUser().getId(), "Avertissement — séance annulée ou absence",
                        "1er avertissement : une séance réservée annulée ou une absence constatée pénalise le candidat. "
                                + "Au 2e avertissement, votre visibilité est réduite ; au 3e, votre compte est suspendu et les séances non terminées sont remboursées.",
                        "WARNING");
            } else if (n == 2) {
                notifications.push("prep", t.getUser().getId(), "Avertissement — visibilité réduite",
                        "2e avertissement : votre visibilité est réduite dans la liste des experts. "
                                + "Au 3e avertissement, votre compte est suspendu et toutes les séances non terminées sont remboursées.",
                        "WARNING");
            }
        }
        if (n == 1) {
            notifications.notifyAdmins("admin", "Expert — 1er avertissement",
                    t.getFullName() + " a annulé ou manqué une séance (" + r.getPack().getLabel()
                            + "). 1er avertissement enregistré.", "PREP_ALERT");
        } else if (n == 2) {
            notifications.notifyAdmins("admin", "Expert — 2e avertissement : visibilité réduite",
                    t.getFullName() + " a de nouveau annulé ou manqué une séance. Visibilité réduite appliquée.", "PREP_ALERT");
        } else if (n >= 3) {
            suspendTrainer(t, r);
        }
        return n;
    }

    /** 3e avertissement : suspension, toutes les séances non terminées remboursées, candidats libérés pour un autre expert. */
    @Transactional
    public void suspendTrainer(Trainer t, PrepReservation origin) {
        if (!t.isSuspended()) {
            t.setSuspended(true);
            t.setSuspendedAt(Instant.now());
            trainers.save(t);
        }
        if (t.getUser() != null) {
            notifications.push("prep", t.getUser().getId(), "Compte suspendu",
                    "3e avertissement : votre compte expert est suspendu. Toutes les séances non terminées de vos candidats sont remboursées.",
                    "PREP_ALERT");
        }
        notifications.notifyAdmins("admin", "Expert suspendu — remboursements",
                t.getFullName() + " est suspendu après 3 avertissements. Toutes les séances non terminées de ses candidats sont remboursées.",
                "PREP_ALERT");
        audit.ok("PREP_TRAINER_SUSPENDED", null, "TRAINER", t.getId(), "pénalités " + t.getPenaltyStrikes());
        Instant now = Instant.now();
        for (PrepReservation rr : reservations.findAllFetched()) {
            if (!"PAID".equals(rr.getPaymentStatus()) || "CANCELLED".equals(rr.getStatus())) continue;
            if (rr.getFinalizedAt() != null) continue;
            if (rr.getTrainer() == null || !rr.getTrainer().getId().equals(t.getId())) continue;
            List<PrepSession> list = ensureSessions(rr);
            BigDecimal cashTotal = BigDecimal.ZERO;
            boolean touched = false;
            for (PrepSession ps : list) {
                if (ps.isTerminal()) continue;
                cashTotal = cashTotal.add(refundSessionInternal(rr, ps, "EXPERT_SUSPENDED"));
                touched = true;
            }
            List<PrepSession> updated = sessions.findByReservationIdOrderBySessionNoAsc(rr.getId());
            if (rr.getFinalizedAt() == null) updateProgress(rr);
            if (updated.stream().allMatch(PrepSession::isTerminal)) finalizePack(rr, updated);
            if (touched) {
                notifyCandidate(rr, "Expert suspendu — séances remboursées",
                        "Votre expert « " + t.getFullName() + " » est suspendu. Les séances non terminées de votre pack « "
                                + rr.getPack().getLabel() + " » sont remboursées"
                                + (cashTotal.compareTo(BigDecimal.ZERO) > 0
                                    ? " (total " + cashTotal.stripTrailingZeros().toPlainString() + " " + rr.getCurrency() + ")"
                                    : "")
                                + ". Votre pack est clôturé : vous pouvez réserver à nouveau avec un autre expert.", "PREP_ALERT");
            }
        }
    }

    /** Le candidat choisit, après une annulation de l'expert : une nouvelle date (même expert) ou le remboursement de la séance. */
    @Transactional
    public PrepReservation resolveExpertCancel(User candidate, Long reservationId, Integer sessionNo, Map<String, Object> body) {
        PrepReservation r = candidateReservation(candidate, reservationId);
        requirePaidPack(r);
        if (r.getFinalizedAt() != null) throw conflict("Le pack est clôturé.");
        PrepSession s = sessionOf(r, sessionNo);
        if (PrepSession.REFUNDED.equals(s.getStatus())) throw conflict("Cette séance est déjà remboursée.");
        if (!PrepSession.CANCELLED_EXPERT.equals(s.getStatus()) && !s.isCancelledByExpert()) {
            throw conflict("Aucune annulation de l'expert à traiter pour cette séance.");
        }
        String choice = str(body == null ? null : body.get("choice")).toUpperCase(Locale.ROOT);
        if ("REFUND".equals(choice) || "REMBOURSEMENT".equals(choice)) {
            BigDecimal cash = refundSessionInternal(r, s, "EXPERT_CANCEL");
            clearIncident(s);
            sessions.save(s);
            List<PrepSession> updated = sessions.findByReservationIdOrderBySessionNoAsc(r.getId());
            updateProgress(r);
            if (r.getFinalizedAt() == null && updated.stream().allMatch(PrepSession::isTerminal)) finalizePack(r, updated);
            notifyCandidate(r, "Séance remboursée",
                    "Le remboursement de " + cash.stripTrailingZeros().toPlainString() + " " + r.getCurrency()
                            + " pour la séance " + s.getSessionNo() + " annulée par l'expert est enregistré (prix du pack ÷ "
                            + r.getPack().getSessionCount() + ", commission incluse). L'expert n'est pas payé pour cette séance.", "PREP_REFUND");
            audit.ok("PREP_EXPERT_CANCEL_REFUND", candidate, "PREP_RESERVATION", r.getId(),
                    "séance " + s.getSessionNo() + " · " + cash + " " + r.getCurrency());
            return r;
        }
        if (!"REBOOK".equals(choice) && !"REPORT".equals(choice) && !"NEW_DATE".equals(choice)) {
            throw bad("Choisissez : nouvelle date (REBOOK) ou remboursement (REFUND).");
        }
        Trainer t = r.getTrainer();
        if (t == null) throw conflict("Aucun expert sur cette réservation.");
        if (t.isSuspended()) throw conflict("Cet expert est suspendu : demandez le remboursement de la séance.");
        Long slotId = longOrNull(body == null ? null : body.get("slotId"));
        Instant wanted = parseOrNull(body == null ? null : body.get("startsAt"));
        if (slotId == null && wanted == null) throw bad("Choisissez une nouvelle date pour cette séance.");
        List<ExpertCalendarService.FreeSlot> free = calendar.freeForExisting(t.getId(),
                ExpertCalendarService.HORIZON_DAYS, s.getMinutes(), r.getPack().getId());
        if (free.isEmpty()) {
            notifyCandidate(r, "Aucun créneau libre pour la nouvelle date",
                    "Aucun créneau libre n'est disponible pour remplacer la séance " + s.getSessionNo()
                            + ". Vous pouvez demander le remboursement de cette séance.", "PREP_ALERT");
            throw conflict("Aucun créneau libre pour une nouvelle date : choisissez le remboursement de la séance.");
        }
        ExpertCalendarService.FreeSlot match = null;
        for (ExpertCalendarService.FreeSlot f : free) {
            if (slotId != null && slotId.equals(f.slotId())) { match = f; break; }
            if (slotId == null && wanted != null && f.start().equals(wanted)) { match = f; break; }
        }
        if (match == null) throw conflict("Choisissez un créneau libre dans les dates proposées.");
        Instant oldStart = s.getStartsAt();
        ExpertSlot locked = calendar.lock(t.getId(), r.getId(), s.getSessionNo(), s.getMinutes(),
                match.slotId(), match.slotId() == null ? match.start() : null);
        ensureMeetingUrl(r, locked);
        Instant newStart = locked.getStartsAt();
        s.setStartsAt(newStart);
        s.setEndsAt(newStart.plus(Duration.ofMinutes(s.getMinutes())));
        s.setStatus(PrepSession.PLANNED);
        s.setCancelledByExpert(false);
        clearIncident(s);
        s.setCompletedAt(null);
        s.setReminderSentAt(null);
        s.setLimitWarnedAt(null);
        sessions.save(s);
        if (oldStart != null && r.getPackEndsAt() != null && newStart.isAfter(oldStart)) {
            r.setPackEndsAt(r.getPackEndsAt().plus(Duration.between(oldStart, newStart)));
        }
        updateProgress(r);
        String when = PrepScheduleService.format(newStart);
        notifyCandidate(r, "Nouvelle date confirmée",
                "La séance " + s.getSessionNo() + "/" + r.getPack().getSessionCount() + " « " + s.getTitle()
                        + " » est fixée au " + when + ". La fin de votre pack est reportée d'autant"
                        + (r.getPackEndsAt() == null ? "" : " (nouvelle fin : " + PrepScheduleService.format(r.getPackEndsAt()) + ")") + ".",
                "PREP_SESSION");
        notifyExpert(r, "Séance replanifiée",
                r.getCandidate().getFullName() + " a choisi une nouvelle date pour la séance " + s.getSessionNo()
                        + " de « " + r.getPack().getLabel() + " » : " + when + ".");
        audit.ok("PREP_EXPERT_CANCEL_REBOOKED", candidate, "PREP_RESERVATION", r.getId(),
                "séance " + s.getSessionNo() + " → " + when);
        return r;
    }

    /** Rembourse une séance (prix du pack ÷ nombre de séances, commission incluse) depuis le séquestre. */
    @Transactional
    public BigDecimal refundSessionInternal(PrepReservation r, PrepSession s, String reason) {
        if (PrepSession.REFUNDED.equals(s.getStatus())) return BigDecimal.ZERO;
        BigDecimal cash = cashRefundForSession(r);
        String providerRef = null;
        if (cash.compareTo(BigDecimal.ZERO) > 0) {
            if (r.getPaymentRef() == null || r.getPaymentRef().isBlank()) {
                throw conflict("Le paiement d'origine est introuvable : remboursement impossible.");
            }
            PaymentProvider.Outcome out = paymentProvider.refund(r.getPaymentRef(), cash.toPlainString(), r.getCurrency(), reason);
            if (!out.success()) {
                throw conflict("Le remboursement a échoué. Réessayez ou contactez le support.");
            }
            providerRef = out.reference();
            r.setRefundedTotal(r.getRefundedTotal().add(cash));
        }
        s.setStatus(PrepSession.REFUNDED);
        s.setRefundedAmount(cash);
        s.setRefundedAt(Instant.now());
        sessions.save(s);
        slots.releaseSession(r.getId(), s.getSessionNo());
        PrepRefund row = new PrepRefund();
        row.setReservationId(r.getId());
        row.setSessionId(s.getId());
        row.setSessionNo(s.getSessionNo());
        row.setTrainerId(r.getTrainer() == null ? null : r.getTrainer().getId());
        row.setAmount(cash);
        row.setReason(reason);
        row.setProviderRef(providerRef);
        refunds.save(row);
        reservations.save(r);
        if (r.getFinalizedAt() != null) {
            Optional<PrepEarning> earning = earnings.findByReservation(r.getId());
            if (earning.isEmpty() || !"PAID".equals(earning.get().getStatus())) {
                List<PrepSession> list = sessions.findByReservationIdOrderBySessionNoAsc(r.getId());
                earnings.recalculateIfExists(r, retainedGross(r, list));
            }
        }
        audit.ok("PREP_REFUND", null, "PREP_RESERVATION", r.getId(),
                "séance " + s.getSessionNo() + " · " + cash + " " + r.getCurrency() + " · " + reason);
        return cash;
    }

    /* ---------------- fin de pack, progression, expiration automatique ---------------- */

    @Transactional
    public void updateProgress(PrepReservation r) {
        List<PrepSession> list = sessions.findByReservationIdOrderBySessionNoAsc(r.getId());
        int done = (int) list.stream()
                .filter(s -> PrepSession.DONE.equals(s.getStatus()) || PrepSession.LOST_CANDIDATE.equals(s.getStatus()))
                .count();
        r.setSessionsDone(done);
        if (r.getFinalizedAt() == null && !"CANCELLED".equals(r.getStatus())) {
            Instant next = list.stream()
                    .filter(s -> !s.isTerminal() && !PrepSession.CANCELLED_EXPERT.equals(s.getStatus()) && s.getStartsAt() != null)
                    .map(PrepSession::getStartsAt).min(Comparator.naturalOrder()).orElse(null);
            r.setScheduledAt(next);
            if ("PAID".equals(r.getPaymentStatus())) {
                r.setStatus(next != null ? "SCHEDULED" : (done > 0 ? "IN_PROGRESS" : "CONFIRMED"));
            }
        }
        reservations.save(r);
    }

    /**
     * Fin du pack : le séquestre est libéré une seule fois, sur le brut réellement conservé (séances remboursées déduites).
     * L'expert n'est jamais payé avant cette clôture ; l'administration verse ensuite comme aujourd'hui.
     */
    @Transactional
    public void finalizePack(PrepReservation r, List<PrepSession> list) {
        if (r.getFinalizedAt() != null) return;
        List<PrepSession> all = list == null ? sessions.findByReservationIdOrderBySessionNoAsc(r.getId()) : list;
        BigDecimal retained = retainedGross(r, all);
        if (earnings.findByReservation(r.getId()).isPresent()) {
            earnings.recalculateIfExists(r, retained);
        } else {
            earnings.recordForGross(r, retained);
        }
        Instant now = Instant.now();
        r.setFinalizedAt(now);
        r.setScheduledAt(null);
        r.setStatus("COMPLETED");
        r.setSessionsDone((int) all.stream()
                .filter(s -> PrepSession.DONE.equals(s.getStatus()) || PrepSession.LOST_CANDIDATE.equals(s.getStatus())).count());
        reservations.save(r);
        audit.ok("PREP_PACK_FINALIZED", null, "PREP_RESERVATION", r.getId(),
                "brut " + retained + " " + r.getCurrency() + " · net expert " + netExpertAmount(r));
        notifyCandidate(r, "Accompagnement terminé",
                "Votre accompagnement « " + r.getPack().getLabel()
                        + " » est terminé. Vous pouvez donner votre avis sur votre expert.", "PREP_SESSION");
        Trainer t = r.getTrainer();
        if (t != null && t.getUser() != null) {
            BigDecimal net = PrepEarningService.expertShare(retained, r.getPack().getExpertSharePct());
            notifications.push("prep", t.getUser().getId(), "Pack terminé — paiement en préparation",
                    "Le pack « " + r.getPack().getLabel() + " » de " + r.getCandidate().getFullName()
                            + " est terminé. Votre gain net de " + net.stripTrailingZeros().toPlainString() + " "
                            + r.getCurrency() + " est en attente de versement par l'administration.", "INFO");
        }
    }

    /**
     * Job automatique : validation des séances 24 h après leur tenue (si aucun signalement), puis expiration des packs
     * à leur fin de durée (candidat fautif : séances restantes perdues, expert payé ; expert fautif : remboursées).
     */
    @Transactional
    public Map<String, Object> processAutomatic() {
        Instant now = Instant.now();
        int autoValidated = 0;
        int expiredPacks = 0;
        int finalizedPacks = 0;
        int refundedSessions = 0;
        // 1) validation automatique 24 h après la séance, sauf signalement
        for (PrepSession s : sessions.findToAutoValidate(now.minus(AUTO_VALIDATE_AFTER))) {
            if (s.getIncidentType() != null) continue;
            if (!PrepSession.PLANNED.equals(s.getStatus()) && !PrepSession.REPORTED.equals(s.getStatus())) continue;
            PrepReservation r = reservations.findById(s.getReservationId()).orElse(null);
            if (r == null || !"PAID".equals(r.getPaymentStatus()) || r.getFinalizedAt() != null
                    || "CANCELLED".equals(r.getStatus())) continue;
            s.setStatus(PrepSession.DONE);
            s.setCompletedAt(now);
            s.setAutoValidated(true);
            sessions.save(s);
            autoValidated++;
            updateProgress(r);
            audit.ok("PREP_SESSION_AUTO_VALIDATED", null, "PREP_RESERVATION", r.getId(),
                    "séance " + s.getSessionNo() + " · 24 h sans signalement");
            List<PrepSession> updated = sessions.findByReservationIdOrderBySessionNoAsc(r.getId());
            if (updated.stream().allMatch(PrepSession::isTerminal)) {
                finalizePack(r, updated);
                finalizedPacks++;
            }
        }
        // 2) expiration ferme à la fin de la durée du pack
        for (PrepReservation r : reservations.findAllFetched()) {
            if (!"PAID".equals(r.getPaymentStatus()) || r.getFinalizedAt() != null || "CANCELLED".equals(r.getStatus())) continue;
            if (r.getPackEndsAt() == null || r.getPackEndsAt().isAfter(now)) continue;
            if (r.getTrainer() == null) continue;
            ensureSessions(r);
            List<PrepSession> list = sessions.findByReservationIdOrderBySessionNoAsc(r.getId());
            boolean anyExpertFault = r.getTrainer().isSuspended();
            for (PrepSession s : list) {
                if (s.isTerminal()) continue;
                boolean expertFault = anyExpertFault || s.isCancelledByExpert() || PrepSession.CANCELLED_EXPERT.equals(s.getStatus())
                        || (s.getIncidentType() != null && s.getIncidentType().startsWith("EXPERT"));
                if (!expertFault && (PrepSession.PLANNED.equals(s.getStatus()) || PrepSession.REPORTED.equals(s.getStatus()))
                        && s.getStartsAt() != null && s.getIncidentType() == null
                        && s.getStartsAt().plus(Duration.ofMinutes(s.getMinutes())).isBefore(now)) {
                    // séance déjà tenue juste avant la fin du pack : validée réalisée, pas perdue
                    s.setStatus(PrepSession.DONE);
                    s.setCompletedAt(now);
                    s.setAutoValidated(true);
                    sessions.save(s);
                    autoValidated++;
                    continue;
                }
                if (expertFault) {
                    refundSessionInternal(r, s, "PACK_EXPIRED_EXPERT_FAULT");
                    clearIncident(s);
                    sessions.save(s);
                    refundedSessions++;
                } else {
                    s.setStatus(PrepSession.LOST_CANDIDATE);
                    s.setCompletedAt(now);
                    if (s.getIncidentType() == null) s.setIncidentType("PACK_EXPIRED_CANDIDATE_FAULT");
                    sessions.save(s);
                    slots.releaseSession(r.getId(), s.getSessionNo());
                }
            }
            List<PrepSession> updated = sessions.findByReservationIdOrderBySessionNoAsc(r.getId());
            if (updated.stream().allMatch(PrepSession::isTerminal)) {
                boolean hadExpertFault = anyExpertFault || updated.stream()
                        .anyMatch(x -> PrepSession.REFUNDED.equals(x.getStatus())
                                && ("PACK_EXPIRED_EXPERT_FAULT".equals(x.getIncidentType())
                                    || (x.getIncidentType() != null && x.getIncidentType().startsWith("EXPERT"))));
                updateProgress(r);
                finalizePack(r, updated);
                finalizedPacks++;
                expiredPacks++;
                boolean refundedSome = updated.stream().anyMatch(x -> PrepSession.REFUNDED.equals(x.getStatus()));
                notifyCandidate(r, "Pack expiré",
                        "Votre pack « " + r.getPack().getLabel() + " » a atteint sa fin de durée ("
                                + PrepScheduleService.format(r.getPackEndsAt()) + "). "
                                + (refundedSome
                                    ? "Les séances non assurées par l'expert sont remboursées ; les séances restantes de votre fait sont perdues, sans remboursement."
                                    : "Les séances non tenues sont perdues, sans remboursement, et réglées à l'expert.")
                                + (hadExpertFault ? "" : ""), "PREP_ALERT");
            } else {
                updateProgress(r);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("autoValidated", autoValidated);
        out.put("expiredPacks", expiredPacks);
        out.put("finalizedPacks", finalizedPacks);
        out.put("refundedSessions", refundedSessions);
        out.put("at", now);
        return out;
    }

    /* ---------------- espace expert : « Mes packs » ---------------- */

    @Transactional
    public Map<String, Object> expertPacks(User formateur, String month) {
        Trainer t = experts.requireTrainer(formateur);
        String wantedMonth = null;
        if (month != null && !month.isBlank()) {
            try {
                YearMonth ym = YearMonth.parse(month.trim());
                wantedMonth = ym.toString();
            } catch (DateTimeParseException e) {
                throw bad("Mois invalide : utilisez le format AAAA-MM.");
            }
        }
        Instant now = Instant.now();
        List<PrepReservation> paid = reservations.findPaidForTrainerUser(formateur.getId()).stream()
                .filter(r -> "PAID".equals(r.getPaymentStatus()) && r.getTrainer() != null
                        && r.getTrainer().getId().equals(t.getId()))
                .toList();
        List<Map<String, Object>> items = new ArrayList<>();
        BigDecimal enCours = BigDecimal.ZERO, enAttente = BigDecimal.ZERO, dejaRecu = BigDecimal.ZERO;
        for (PrepReservation r : paid) {
            ensureSessions(r);
            List<PrepSession> list = sessions.findByReservationIdOrderBySessionNoAsc(r.getId());
            Optional<PrepEarning> earningOpt = earnings.findByReservation(r.getId());
            boolean paidOut = earningOpt.isPresent() && "PAID".equals(earningOpt.get().getStatus());
            boolean allTerminal = !list.isEmpty() && list.stream().allMatch(PrepSession::isTerminal);
            boolean expired = r.getPackEndsAt() != null && !r.getPackEndsAt().isAfter(now);
            String status;
            String statusLabel;
            if (paidOut) {
                status = "PAYE";
                statusLabel = "Payé";
            } else if (r.getFinalizedAt() != null || allTerminal || expired) {
                status = "TERMINE_PAIEMENT_EN_ATTENTE";
                statusLabel = "Terminé — paiement en attente";
            } else {
                status = "EN_COURS";
                statusLabel = "En cours";
            }
            BigDecimal gross = defaultGross(r);
            BigDecimal retained = retainedGross(r, list);
            int pct = r.getPack().getExpertSharePct();
            BigDecimal expertNet = PrepEarningService.expertShare(retained, pct);
            BigDecimal platform = retained.subtract(expertNet);
            Instant paidAt = earningOpt.map(PrepEarning::getPaidAt).orElse(null);
            if ("EN_COURS".equals(status)) {
                enCours = enCours.add(expertNet);
            } else if ("TERMINE_PAIEMENT_EN_ATTENTE".equals(status)) {
                enAttente = enAttente.add(expertNet);
            } else if ("PAYE".equals(status)) {
                boolean inMonth = wantedMonth == null || (paidAt != null
                        && YearMonth.from(paidAt.atZone(ZONE)).toString().equals(wantedMonth));
                if (inMonth) dejaRecu = dejaRecu.add(expertNet);
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("reservationId", r.getId());
            m.put("packId", r.getPack().getId());
            m.put("packCode", r.getPack().getCode());
            m.put("packLabel", r.getPack().getLabel());
            m.put("candidateFirstName", candidateFirstName(r.getCandidate()));
            User cand = r.getCandidate();
            m.put("candidateName", cand == null ? null : cand.getFullName());
            m.put("candidateEmail", cand == null ? null : cand.getEmail());
            m.put("candidatePhone", cand == null ? null : cand.getPhone());
            m.put("candidateCity", cand == null ? null : cand.getCity());
            m.put("candidateNote", r.getCandidateNote());
            m.put("status", status);
            m.put("statusLabel", statusLabel);
            m.put("sessionCount", r.getPack().getSessionCount());
            List<Map<String, Object>> sessionRows = new ArrayList<>();
            List<Boolean> refundedFlags = list.stream()
                    .map(s -> PrepSession.REFUNDED.equals(s.getStatus())).toList();
            List<BigDecimal[]> sessionShares = allocateSessionShares(refundedFlags, retained, expertNet, pct);
            for (int i = 0; i < list.size(); i++) {
                Map<String, Object> row = expertSessionRow(list.get(i));
                BigDecimal rowGross = sessionShares.get(i)[0];
                BigDecimal rowExpert = sessionShares.get(i)[1];
                row.put("pricePaid", rowGross);
                row.put("expertShare", rowExpert);
                row.put("platformCommission", rowGross.subtract(rowExpert).setScale(2, RoundingMode.HALF_UP));
                row.put("expertSharePct", pct);
                sessionRows.add(row);
            }
            m.put("sessions", sessionRows);
            m.put("totalPaid", BigDecimal.valueOf(r.getAmountTtc()).setScale(2, RoundingMode.HALF_UP));
            m.put("currency", r.getCurrency());
            m.put("grossRetained", retained);
            m.put("platformCommission", platform);
            m.put("expertNet", expertNet);
            m.put("expertSharePct", pct);
            m.put("refundedTotal", r.getRefundedTotal());
            m.put("packEndsAt", r.getPackEndsAt());
            m.put("finalizedAt", r.getFinalizedAt());
            m.put("expectedPaymentDate", paidOut ? paidAt : r.getPackEndsAt());
            m.put("paidAt", paidAt);
            m.put("paymentStatus", paidOut ? "PAID" : "PENDING");
            m.put("paidAtLabel", paidAt == null ? null : PrepScheduleService.format(paidAt));
            m.put("createdAt", r.getCreatedAt());
            items.add(m);
            if (gross.compareTo(BigDecimal.ZERO) < 0) gross = BigDecimal.ZERO;
        }
        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("enCours", enCours);
        totals.put("enAttente", enAttente);
        totals.put("dejaRecu", dejaRecu);
        totals.put("month", wantedMonth);
        totals.put("currency", paid.isEmpty() ? "MAD" : paid.get(0).getCurrency());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("trainerId", t.getId());
        out.put("trainerName", t.getFullName());
        out.put("items", items);
        out.put("totals", totals);
        out.put("enCours", enCours);
        out.put("enAttente", enAttente);
        out.put("dejaRecu", dejaRecu);
        out.put("month", wantedMonth);
        out.put("minWeeklyMinutes", calendar.minWeeklyMinutes());
        out.put("weeklyOpenMinutes", calendar.weeklyOpenMinutes(t.getId()));
        out.put("bookable", calendar.isBookable(t));
        out.put("commitmentAccepted", t.isCommitmentAccepted());
        out.put("penaltyStrikes", t.getPenaltyStrikes());
        out.put("suspended", t.isSuspended());
        out.put("reducedVisibility", t.isReducedVisibility());
        return out;
    }

    /**
     * Répartit le brut conservé et la part nette de l'expert entre les séances non remboursées, au centime près :
     * la somme des parts par séance est égale au brut conservé et au net du pack (le reliquat d'arrondi va à la
     * dernière séance). Une séance remboursée porte 0.
     */
    static List<BigDecimal[]> allocateSessionShares(List<Boolean> refunded, BigDecimal grossRetained,
                                                    BigDecimal expertNet, int pct) {
        List<BigDecimal[]> out = new ArrayList<>();
        for (int i = 0; i < refunded.size(); i++) {
            out.add(new BigDecimal[]{BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2)});
        }
        List<Integer> active = new ArrayList<>();
        for (int i = 0; i < refunded.size(); i++) {
            if (!Boolean.TRUE.equals(refunded.get(i))) active.add(i);
        }
        int n = active.size();
        if (n == 0) return out;
        long grossCents = grossRetained.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact();
        long targetExpertCents = expertNet.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact();
        long base = grossCents / n;
        long rem = grossCents % n;
        long[] gross = new long[n];
        long[] expert = new long[n];
        long sumExpert = 0;
        for (int k = 0; k < n; k++) {
            gross[k] = base + (k < rem ? 1 : 0);
            expert[k] = BigDecimal.valueOf(gross[k]).multiply(BigDecimal.valueOf(pct))
                    .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValue();
            sumExpert += expert[k];
        }
        expert[n - 1] += targetExpertCents - sumExpert;
        for (int k = 0; k < n; k++) {
            out.set(active.get(k), new BigDecimal[]{
                    BigDecimal.valueOf(gross[k]).movePointLeft(2).setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.valueOf(expert[k]).movePointLeft(2).setScale(2, RoundingMode.HALF_UP)});
        }
        return out;
    }

    private Map<String, Object> expertSessionRow(PrepSession s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("no", s.getSessionNo());
        m.put("title", s.getTitle());
        m.put("minutes", s.getMinutes());
        m.put("startsAt", s.getStartsAt());
        m.put("endsAt", s.getEndsAt());
        m.put("date", s.getStartsAt() == null ? null : s.getStartsAt().atZone(ZONE).toLocalDate().toString());
        m.put("hour", s.getStartsAt() == null ? null
                : java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(s.getStartsAt().atZone(ZONE)));
        m.put("status", s.getStatus());
        m.put("statusLabel", sessionStatusLabel(s.getStatus()));
        m.put("rescheduleUsed", s.isRescheduleUsed());
        m.put("refundedAmount", s.getRefundedAmount());
        return m;
    }

    private static String candidateFirstName(User c) {
        if (c == null) return "";
        String first = c.getFirstName();
        if (first != null && !first.isBlank()) return first.trim();
        String full = c.getFullName() == null ? "" : c.getFullName().trim();
        if (full.isEmpty()) return "";
        String[] parts = full.split("\\s+");
        return parts[0];
    }

    /* ---------------- réglages administrateur ---------------- */

    @Transactional
    public Map<String, Object> settings(User admin) {
        requireAdmin(admin);
        return settingsMap();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> settingsMap() {
        PrepSettings s = loadSettingsReadOnly();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("minWeeklyMinutes", s.getMinWeeklyMinutes());
        m.put("minWeeklyHours", s.getMinWeeklyMinutes() / 60.0);
        m.put("minWeeklyHoursLabel", hoursLabel(s.getMinWeeklyMinutes()));
        m.put("defaultMinWeeklyMinutes", DEFAULT_MIN_WEEKLY_MINUTES);
        m.put("updatedAt", s.getUpdatedAt());
        return m;
    }

    @Transactional
    public Map<String, Object> updateSettings(User admin, Map<String, Object> body) {
        requireAdmin(admin);
        PrepSettings s = loadSettings();
        Integer minutes = null;
        if (body != null && body.get("minWeeklyMinutes") != null) {
            minutes = intOrNull(body.get("minWeeklyMinutes"));
        } else if (body != null && body.get("minWeeklyHours") != null) {
            try {
                double h = body.get("minWeeklyHours") instanceof Number n
                        ? n.doubleValue() : Double.parseDouble(String.valueOf(body.get("minWeeklyHours")).trim().replace(',', '.'));
                minutes = (int) Math.round(h * 60.0);
            } catch (RuntimeException e) {
                throw bad("Nombre d'heures invalide.");
            }
        }
        if (minutes == null) throw bad("Indiquez le minimum d'heures ouvertes par semaine (minWeeklyHours ou minWeeklyMinutes).");
        if (minutes < 0 || minutes > 7 * 24 * 60) throw bad("Le minimum doit être compris entre 0 et 168 heures par semaine.");
        s.setMinWeeklyMinutes(minutes);
        s.setUpdatedAt(Instant.now());
        settingsRepo.save(s);
        audit.ok("PREP_SETTINGS_UPDATED", admin, "PREP_SETTINGS", 1L, minutes + " min");
        return settingsMap();
    }

    private PrepSettings loadSettings() {
        return settingsRepo.findById(1L).orElseGet(() -> {
            PrepSettings s = new PrepSettings();
            s.setId(1L);
            s.setMinWeeklyMinutes(DEFAULT_MIN_WEEKLY_MINUTES);
            return settingsRepo.save(s);
        });
    }

    @Transactional(readOnly = true)
    protected PrepSettings loadSettingsReadOnly() {
        return settingsRepo.findById(1L).orElseGet(() -> {
            PrepSettings s = new PrepSettings();
            s.setId(1L);
            s.setMinWeeklyMinutes(DEFAULT_MIN_WEEKLY_MINUTES);
            return s;
        });
    }

    /* ---------------- engagement expert ---------------- */

    @Transactional
    public Trainer acceptCommitment(User user) {
        Trainer t = experts.requireTrainer(user);
        if (!t.isCommitmentAccepted()) {
            t.setCommitmentAccepted(true);
            t.setCommitmentAcceptedAt(Instant.now());
            trainers.save(t);
            audit.ok("EXPERT_COMMITMENT_ACCEPTED", user, "TRAINER", t.getId(),
                    "ne pas annuler une séance réservée · payé à la fin du pack");
        }
        return t;
    }

    /* ---------------- outils ---------------- */

    private PrepReservation candidateReservation(User candidate, Long id) {
        if (candidate == null || candidate.getRole() != Role.CANDIDAT) throw forbidden("Réservé aux candidats");
        return reservations.findByIdAndCandidateId(id, candidate.getId())
                .orElseThrow(() -> notFound("Réservation introuvable"));
    }

    private PrepReservation trainerPaidReservation(Trainer t, Long reservationId) {
        PrepReservation r = reservations.findById(reservationId)
                .orElseThrow(() -> notFound("Réservation introuvable"));
        if (r.getTrainer() == null || r.getTrainer().getUser() == null
                || !r.getTrainer().getUser().getId().equals(t.getUser() == null ? null : t.getUser().getId())) {
            throw forbidden("Cette réservation ne vous est pas attribuée");
        }
        if (!"PAID".equals(r.getPaymentStatus())) {
            throw conflict("Le paiement n'a pas encore été débité.");
        }
        return r;
    }

    private PrepSession sessionOf(PrepReservation r, Integer sessionNo) {
        if (sessionNo == null) throw bad("Numéro de séance requis.");
        ensureSessions(r);
        return sessions.findByReservationIdAndSessionNo(r.getId(), sessionNo)
                .orElseThrow(() -> notFound("Séance introuvable"));
    }

    private void requirePaidPack(PrepReservation r) {
        if (!"PAID".equals(r.getPaymentStatus())) {
            throw conflict("Le pack doit être payé pour cette action.");
        }
    }

    private static boolean isClosed(PrepReservation r) {
        return "CANCELLED".equals(r.getStatus()) || "COMPLETED".equals(r.getStatus());
    }

    private static boolean isDraft(PrepReservation r) {
        return "UNPAID".equals(r.getPaymentStatus()) || "FAILED".equals(r.getPaymentStatus());
    }

    private void clearIncident(PrepSession s) {
        s.setIncidentType(null);
        s.setIncidentNote(null);
        s.setIncidentAt(null);
    }

    private void notifyCandidate(PrepReservation r, String title, String body, String kind) {
        User c = r.getCandidate();
        if (c == null || c.getId() == null) return;
        notifications.push("prep", c.getId(), title, body, kind == null ? "INFO" : kind);
    }

    private void notifyExpert(PrepReservation r, String title, String body) {
        if (r.getTrainer() != null && r.getTrainer().getUser() != null) {
            notifications.push("prep", r.getTrainer().getUser().getId(), title, body, "INFO");
        }
    }

    private void requireAdmin(User u) {
        if (u == null || u.getRole() != Role.ADMINISTRATEUR) throw forbidden("Réservé à l'administration");
    }

    private static String hoursLabel(int minutes) {
        if (minutes % 60 == 0) return (minutes / 60) + " h";
        return String.format(Locale.ROOT, "%.1f h", minutes / 60.0);
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o).trim(); }

    private static String clip(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max);
    }

    private static Integer intOrNull(Object v) {
        if (v == null) return null;
        if (v instanceof Number n) return n.intValue();
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) return null;
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return null; }
    }

    private static Long longOrNull(Object v) {
        if (v == null) return null;
        if (v instanceof Number n) return n.longValue();
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) return null;
        try { return Long.parseLong(s); } catch (NumberFormatException e) { return null; }
    }

    private static Instant parseOrNull(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) return null;
        try {
            return PrepScheduleService.parse(s);
        } catch (ResponseStatusException e) {
            return null;
        }
    }

    private record Selection(Long slotId, Instant startsAt) {}

    private static ResponseStatusException bad(String msg) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
    }

    private static ResponseStatusException conflict(String msg) {
        return new ResponseStatusException(HttpStatus.CONFLICT, msg);
    }

    private static ResponseStatusException notFound(String msg) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, msg);
    }

    private static ResponseStatusException forbidden(String msg) {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, msg);
    }
}
