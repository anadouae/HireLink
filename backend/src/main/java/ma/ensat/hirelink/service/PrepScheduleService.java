package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.*;
import ma.ensat.hirelink.repository.*;
import ma.ensat.hirelink.security.AuthThrottle;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.*;
import java.util.*;

/**
 * Planning croisé et messagerie d'une réservation payée :
 * l'expert publie ses créneaux, le candidat indique ses disponibilités, le système propose les créneaux
 * compatibles, le candidat en réserve un (verrou atomique : jamais deux réservations sur un créneau).
 */
@Service
public class PrepScheduleService {

    static final ZoneId ZONE = ZoneId.of("Africa/Casablanca");
    private static final Duration MIN_SLOT = Duration.ofMinutes(15);
    private static final Duration MAX_SLOT = Duration.ofHours(4);
    private static final Duration MAX_AVAILABILITY = Duration.ofHours(12);
    /** Règle des 24 h : un créneau réservé ne peut plus être libéré à moins de 24 h de la séance. */
    static final Duration RESCHEDULE_LIMIT = Duration.ofHours(24);
    /** Le lien de visio s'affiche 15 minutes avant la séance. */
    static final Duration MEETING_OPENS = Duration.ofMinutes(15);
    /** Service de visioconférence libre et gratuit (salle créée à la première connexion, sans compte ni clé). */
    static final String MEETING_BASE = "https://meet.jit.si/";
    private static final java.security.SecureRandom ROOM_RANDOM = new java.security.SecureRandom();

    private final PrepReservationRepository reservations;
    private final ExpertSlotRepository slots;
    private final PrepAvailabilityRepository availabilities;
    private final PrepMessageRepository messages;
    private final ExpertService experts;
    private final NotificationService notifications;
    private final AuthThrottle throttle;
    @org.springframework.beans.factory.annotation.Autowired
    private AuditService audit;
    @org.springframework.beans.factory.annotation.Autowired
    private ExpertCalendarService calendar;

    public PrepScheduleService(PrepReservationRepository reservations, ExpertSlotRepository slots,
                               PrepAvailabilityRepository availabilities, PrepMessageRepository messages,
                               ExpertService experts, NotificationService notifications, AuthThrottle throttle) {
        this.reservations = reservations;
        this.slots = slots;
        this.availabilities = availabilities;
        this.messages = messages;
        this.experts = experts;
        this.notifications = notifications;
        this.throttle = throttle;
    }

    /* ---------------- créneaux de l'expert ---------------- */

    @Transactional(readOnly = true)
    public List<Map<String, Object>> expertSlots(User u) {
        Trainer t = experts.requireTrainer(u);
        return slots.findByTrainerIdAndEndsAtAfterOrderByStartsAtAsc(t.getId(), Instant.now()).stream()
                .map(this::slotForExpert).toList();
    }

    @Transactional
    public Map<String, Object> addSlot(User u, String start, String end) {
        Trainer t = experts.requireTrainer(u);
        Instant s = parse(start), e = parse(end);
        checkRange(s, e, MIN_SLOT, MAX_SLOT, "Un créneau dure entre 15 minutes et 4 heures.");
        if (slots.countOverlapping(t.getId(), s, e) > 0) {
            throw bad("Ce créneau chevauche un créneau déjà publié.");
        }
        if (slots.findByTrainerIdAndEndsAtAfterOrderByStartsAtAsc(t.getId(), Instant.now()).size() >= 200) {
            throw bad("Vous avez déjà 200 créneaux à venir.");
        }
        ExpertSlot slot = new ExpertSlot();
        slot.setTrainerId(t.getId());
        slot.setStartsAt(s);
        slot.setEndsAt(e);
        slots.save(slot);
        return slotForExpert(slot);
    }

    @Transactional
    public void deleteSlot(User u, Long slotId) {
        Trainer t = experts.requireTrainer(u);
        ExpertSlot slot = slots.findById(slotId).filter(x -> x.getTrainerId().equals(t.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Créneau introuvable"));
        if (slot.getReservationId() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce créneau est réservé par un candidat.");
        }
        slots.delete(slot);
    }

    /* ---------------- disponibilités du candidat et croisement ---------------- */

    @Transactional(readOnly = true)
    public Map<String, Object> planning(User candidate, Long reservationId) {
        PrepReservation r = candidateReservation(candidate, reservationId);
        Map<String, Object> out = new LinkedHashMap<>();
        List<PrepAvailability> avail = availabilities.findByReservationIdOrderByStartsAtAsc(r.getId());
        out.put("availabilities", avail.stream().map(this::availabilityMap).toList());
        out.put("scheduledAt", r.getScheduledAt());
        out.put("canReschedule", canReschedule(r));
        List<Map<String, Object>> sessions = sessionsOf(r, true);
        out.put("sessions", sessions);
        out.put("sessionCount", r.getPack().getSessionCount());
        out.put("sessionsDone", r.getSessionsDone());
        Integer next = nextUnbooked(r);
        out.put("nextSessionNo", next);
        out.put("windowEndsAt", windowEnd(r));
        boolean ready = r.getTrainer() != null && r.getTrainerAcceptedAt() != null;
        out.put("expertReady", ready);
        out.put("leadTimeHours", ExpertCalendarService.LEAD_TIME.toHours());
        if (!ready || next == null) {
            out.put("matching", List.of());
            out.put("otherSlots", List.of());
            return out;
        }
        PrepPack.Session s = r.getPack().session(next);
        out.put("nextSessionMinutes", s.minutes());
        out.put("nextSessionTitle", s.title());
        List<Map<String, Object>> matching = new ArrayList<>();
        List<Map<String, Object>> others = new ArrayList<>();
        // Créneaux libres de la bonne durée : ponctuels et issus des horaires, hors journées fermées et délai minimal,
        // après la séance précédente et dans la durée de l'accompagnement.
        for (ExpertCalendarService.FreeSlot f : calendar.bookable(r.getTrainer().getId(), ExpertCalendarService.HORIZON_DAYS, s.minutes())) {
            if (!fitsOrder(r, next, f.start(), f.start().plus(Duration.ofMinutes(s.minutes())))) continue;
            Instant end = f.slotId() == null ? f.end() : f.start().plus(Duration.ofMinutes(s.minutes()));
            boolean fits = avail.stream().anyMatch(a -> !f.start().isBefore(a.getStartsAt()) && !end.isAfter(a.getEndsAt()));
            (fits ? matching : others).add(ExpertCalendarService.slotItem(f.slotId(), f.start(), f.end(), "FREE", f.source()));
        }
        out.put("matching", matching);
        out.put("otherSlots", others);
        return out;
    }

    @Transactional
    public Map<String, Object> addAvailability(User candidate, Long reservationId, String start, String end) {
        PrepReservation r = candidateReservation(candidate, reservationId);
        requireOpen(r);
        Instant s = parse(start), e = parse(end);
        checkRange(s, e, MIN_SLOT, MAX_AVAILABILITY, "Une disponibilité dure entre 15 minutes et 12 heures.");
        if (availabilities.countByReservationId(r.getId()) >= 20) throw bad("20 disponibilités maximum par réservation.");
        PrepAvailability a = new PrepAvailability();
        a.setReservationId(r.getId());
        a.setStartsAt(s);
        a.setEndsAt(e);
        availabilities.save(a);
        return planning(candidate, reservationId);
    }

    @Transactional
    public Map<String, Object> deleteAvailability(User candidate, Long reservationId, Long availabilityId) {
        PrepReservation r = candidateReservation(candidate, reservationId);
        PrepAvailability a = availabilities.findById(availabilityId).filter(x -> x.getReservationId().equals(r.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Disponibilité introuvable"));
        availabilities.delete(a);
        return planning(candidate, reservationId);
    }

    /**
     * Réserve un créneau pour une séance de l'accompagnement (par défaut la prochaine non planifiée) : créneau ponctuel
     * par son id, ou créneau des horaires de la semaine par son heure de début. Les séances se suivent dans l'ordre et
     * tiennent dans la durée du pack. Une séance déjà planifiée peut être déplacée plus de 24 h avant.
     */
    @Transactional
    public Map<String, Object> book(User candidate, Long reservationId, Long slotId, String startsAt) {
        return book(candidate, reservationId, slotId, startsAt, null);
    }

    @Transactional
    public Map<String, Object> book(User candidate, Long reservationId, Long slotId, String startsAt, Integer sessionNo) {
        PrepReservation r = candidateReservation(candidate, reservationId);
        requireOpen(r);
        if (r.getTrainer() == null || r.getTrainerAcceptedAt() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "L'expert n'a pas encore accepté votre demande.");
        }
        if (slotId == null && (startsAt == null || startsAt.isBlank())) throw bad("Choisissez un créneau.");
        Instant start = slotId == null ? parse(startsAt) : null;
        if (start != null && !start.isAfter(Instant.now())) throw bad("Ce créneau est déjà passé.");
        int count = r.getPack().getSessionCount();
        int no = sessionNo != null ? sessionNo : Optional.ofNullable(nextUnbooked(r)).orElse(0);
        if (no < 1 || no > count) throw new ResponseStatusException(HttpStatus.CONFLICT, "Toutes les séances sont déjà planifiées.");
        if (no <= r.getSessionsDone()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette séance a déjà eu lieu.");
        ExpertSlot current = sessionSlot(r, no);
        if (current != null && Duration.between(Instant.now(), current.getStartsAt()).compareTo(RESCHEDULE_LIMIT) < 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La séance a lieu dans moins de 24 heures : le créneau ne peut plus être changé.");
        }
        int minutes = r.getPack().session(no).minutes();
        if (current != null) slots.releaseSession(r.getId(), no);
        ExpertSlot slot = calendar.lock(r.getTrainer().getId(), r.getId(), no, minutes, slotId, start);
        Instant end = slot.getStartsAt().plus(Duration.ofMinutes(minutes));
        if (!fitsOrder(r, no, slot.getStartsAt(), end)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Ce créneau ne respecte pas l'ordre des séances ou la durée de l'accompagnement (" + r.getPack().getDurationWeeks() + " semaines).");
        }
        ensureMeetingUrl(r, slot);
        refreshSchedule(r);
        reservations.save(r);
        String when = format(slot.getStartsAt());
        String label = "Séance " + no + "/" + count;
        notifications.push("prep", candidate.getId(), label + " réservée",
                "Votre " + label.toLowerCase(Locale.ROOT) + " « " + r.getPack().getLabel() + " » est fixée au " + when
                        + ", en visioconférence. Le lien s'affiche dans votre réservation 15 minutes avant.", "INFO");
        notifyExpert(r, label + " réservée", r.getCandidate().getFullName() + " a réservé votre créneau du " + when + " (visioconférence).");
        return planning(candidate, reservationId);
    }

    /** Libère une séance planifiée (par défaut la prochaine), plus de 24 h avant. */
    @Transactional
    public Map<String, Object> releaseBooking(User candidate, Long reservationId) {
        return releaseBooking(candidate, reservationId, null);
    }

    @Transactional
    public Map<String, Object> releaseBooking(User candidate, Long reservationId, Integer sessionNo) {
        PrepReservation r = candidateReservation(candidate, reservationId);
        ExpertSlot s = sessionNo != null ? sessionSlot(r, sessionNo)
                : slots.findByReservationIdOrderBySessionNoAsc(r.getId()).stream()
                .filter(x -> x.getSessionNo() != null && x.getSessionNo() > r.getSessionsDone()).findFirst().orElse(null);
        if (s == null || s.getSessionNo() <= r.getSessionsDone()) throw bad("Aucun créneau n'est réservé.");
        if (Duration.between(Instant.now(), s.getStartsAt()).compareTo(RESCHEDULE_LIMIT) < 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La séance a lieu dans moins de 24 heures : le créneau ne peut plus être libéré.");
        }
        int no = s.getSessionNo();
        slots.releaseSession(r.getId(), no);
        refreshSchedule(r);
        reservations.save(r);
        notifyExpert(r, "Créneau libéré", r.getCandidate().getFullName() + " a libéré la séance " + no + " de « " + r.getPack().getLabel() + " ».");
        return planning(candidate, reservationId);
    }

    /** Appelé quand l'administration change d'expert ou annule : les séances à venir redeviennent libres. */
    @Transactional
    public void releaseFor(PrepReservation r) {
        slots.releaseFrom(r.getId(), r.getSessionsDone() + 1);
        r.setScheduledAt(null);
    }

    /** Après une séance tenue ou un changement : prochaine séance planifiée et statut de la réservation. */
    @Transactional
    public void refreshSchedule(PrepReservation r) {
        ExpertSlot next = slots.findByReservationIdOrderBySessionNoAsc(r.getId()).stream()
                .filter(x -> x.getSessionNo() != null && x.getSessionNo() == r.getSessionsDone() + 1).findFirst().orElse(null);
        r.setScheduledAt(next == null ? null : next.getStartsAt());
        if (!"COMPLETED".equals(r.getStatus()) && !"CANCELLED".equals(r.getStatus())) {
            r.setStatus(next != null ? "SCHEDULED" : (r.getSessionsDone() > 0 ? "IN_PROGRESS" : "CONFIRMED"));
        }
    }

    /** Séances de l'accompagnement avec leur créneau ; le lien de visio n'est donné qu'aux participants, 15 min avant. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> sessionsOf(PrepReservation r, boolean participant) {
        Map<Integer, ExpertSlot> byNo = new HashMap<>();
        slots.findByReservationIdOrderBySessionNoAsc(r.getId()).forEach(s -> { if (s.getSessionNo() != null) byNo.put(s.getSessionNo(), s); });
        Instant now = Instant.now();
        List<Map<String, Object>> out = new ArrayList<>();
        for (PrepPack.Session s : r.getPack().sessions()) {
            Map<String, Object> m = new LinkedHashMap<>();
            ExpertSlot slot = byNo.get(s.no());
            m.put("no", s.no());
            m.put("minutes", s.minutes());
            m.put("title", s.title());
            m.put("done", s.no() <= r.getSessionsDone());
            m.put("startsAt", slot == null ? null : slot.getStartsAt());
            m.put("endsAt", slot == null ? null : slot.getStartsAt().plus(Duration.ofMinutes(s.minutes())));
            boolean open = slot != null && participant && !now.isBefore(slot.getStartsAt().minus(MEETING_OPENS))
                    && now.isBefore(slot.getStartsAt().plus(Duration.ofMinutes(s.minutes() + 60)));
            m.put("meetingOpen", open);
            m.put("meetingUrl", open ? slot.getMeetingUrl() : null);
            m.put("canReschedule", slot != null && s.no() > r.getSessionsDone()
                    && Duration.between(now, slot.getStartsAt()).compareTo(RESCHEDULE_LIMIT) >= 0);
            out.add(m);
        }
        return out;
    }

    /** Lien de visio de la séance : celui de l'expert s'il en a indiqué un, sinon une salle unique et difficile à deviner. */
    void ensureMeetingUrl(PrepReservation r, ExpertSlot slot) {
        String personal = r.getTrainer().getVisioLink();
        String url = personal != null && !personal.isBlank() ? personal : MEETING_BASE + "HireLink-" + roomToken();
        slots.setMeetingUrl(slot.getId(), url);
        slot.setMeetingUrl(url);
    }

    static String roomToken() {
        byte[] b = new byte[18];
        ROOM_RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b).replace('-', 'x').replace('_', 'y');
    }

    private ExpertSlot sessionSlot(PrepReservation r, int no) {
        return slots.findByReservationIdOrderBySessionNoAsc(r.getId()).stream()
                .filter(x -> x.getSessionNo() != null && x.getSessionNo() == no).findFirst().orElse(null);
    }

    private Integer nextUnbooked(PrepReservation r) {
        Set<Integer> booked = new HashSet<>();
        slots.findByReservationIdOrderBySessionNoAsc(r.getId()).forEach(s -> { if (s.getSessionNo() != null) booked.add(s.getSessionNo()); });
        for (int i = r.getSessionsDone() + 1; i <= r.getPack().getSessionCount(); i++) {
            if (!booked.contains(i)) return i;
        }
        return null;
    }

    /** Fin de la fenêtre de l'accompagnement : durée du pack à partir de la première séance planifiée. */
    private Instant windowEnd(PrepReservation r) {
        return slots.findByReservationIdOrderBySessionNoAsc(r.getId()).stream()
                .filter(s -> s.getSessionNo() != null).map(ExpertSlot::getStartsAt).min(Comparator.naturalOrder())
                .map(first -> first.plus(Duration.ofDays(7L * r.getPack().getDurationWeeks()))).orElse(null);
    }

    /** La séance n se place après la séance n-1 et avant la n+1, et l'ensemble tient dans la durée du pack. */
    private boolean fitsOrder(PrepReservation r, int no, Instant start, Instant end) {
        Instant first = start;
        Instant last = end;
        for (ExpertSlot s : slots.findByReservationIdOrderBySessionNoAsc(r.getId())) {
            if (s.getSessionNo() == null || s.getSessionNo() == no) continue;
            Instant sEnd = s.getStartsAt().plus(Duration.ofMinutes(r.getPack().session(s.getSessionNo()).minutes()));
            if (s.getSessionNo() < no && start.isBefore(sEnd)) return false;
            if (s.getSessionNo() > no && end.isAfter(s.getStartsAt())) return false;
            if (s.getStartsAt().isBefore(first)) first = s.getStartsAt();
            if (sEnd.isAfter(last)) last = sEnd;
        }
        return !last.isAfter(first.plus(Duration.ofDays(7L * r.getPack().getDurationWeeks())));
    }

    /* ---------------- messagerie ---------------- */

    @Transactional(readOnly = true)
    public Map<String, Object> thread(User u, Long reservationId, Long afterId) {
        PrepReservation r = participantReservation(u, reservationId);
        List<Map<String, Object>> items = messages
                .findTop200ByReservationIdAndIdGreaterThanOrderByIdAsc(r.getId(), afterId == null ? 0L : afterId)
                .stream().map(m -> messageMap(m, u)).toList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reservationId", r.getId());
        out.put("packLabel", r.getPack().getLabel());
        out.put("candidateName", r.getCandidate().getFullName());
        out.put("expertName", r.getTrainer() == null ? null : r.getTrainer().getFullName());
        out.put("expertDelivery", r.getTrainer() == null ? List.of()
                : ExpertService.labels(r.getTrainer().getDeliveryMethods(), ExpertService.DELIVERY));
        out.put("items", items);
        return out;
    }

    /** Lecture du fil par l'administration (modération) ; chaque consultation est tracée dans le journal. */
    @Transactional(readOnly = true)
    public Map<String, Object> threadForAdmin(User admin, Long reservationId) {
        PrepReservation r = reservations.findById(reservationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        List<Map<String, Object>> items = messages
                .findTop200ByReservationIdAndIdGreaterThanOrderByIdAsc(r.getId(), 0L)
                .stream().map(m -> messageMap(m, admin)).toList();
        audit.ok("PREP_MESSAGES_VIEWED", admin, "PREP_RESERVATION", r.getId(), items.size() + " message(s)");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reservationId", r.getId());
        out.put("packLabel", r.getPack().getLabel());
        out.put("candidateName", r.getCandidate().getFullName());
        out.put("expertName", r.getTrainer() == null ? null : r.getTrainer().getFullName());
        out.put("items", items);
        return out;
    }

    @Transactional
    public Map<String, Object> post(User u, Long reservationId, String body) {
        PrepReservation r = participantReservation(u, reservationId);
        String text = body == null ? "" : body.trim();
        if (text.isEmpty()) throw bad("Écrivez votre message.");
        if (text.length() > 2000) throw bad("Votre message dépasse 2 000 caractères.");
        if ("CANCELLED".equals(r.getStatus())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Réservation annulée.");
        throttle.hit("prep-msg:" + u.getId(), 30, 60, "Trop de messages envoyés. Patientez une minute.");
        boolean isCandidate = u.getRole() == Role.CANDIDAT;
        PrepMessage m = new PrepMessage();
        m.setReservationId(r.getId());
        m.setSenderUserId(u.getId());
        m.setSenderRole(isCandidate ? "CANDIDAT" : "EXPERT");
        m.setBody(text);
        messages.save(m);
        String preview = text.length() > 120 ? text.substring(0, 117) + "…" : text;
        if (isCandidate) {
            notifyExpert(r, "Nouveau message", r.getCandidate().getFullName() + " : " + preview);
        } else {
            notifications.push("prep", r.getCandidate().getId(), "Nouveau message de votre expert",
                    r.getTrainer().getFullName() + " : " + preview, "INFO");
        }
        return messageMap(m, u);
    }

    /* ---------------- accès ---------------- */

    private PrepReservation candidateReservation(User candidate, Long reservationId) {
        if (candidate == null || candidate.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        PrepReservation r = reservations.findByIdAndCandidateId(reservationId, candidate.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        if (!"PAID".equals(r.getPaymentStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Réglez d'abord la réservation.");
        }
        return r;
    }

    /** Candidat propriétaire, ou expert attribué ayant accepté la demande. */
    private PrepReservation participantReservation(User u, Long reservationId) {
        if (u != null && u.getRole() == Role.CANDIDAT) {
            PrepReservation r = candidateReservation(u, reservationId);
            if (r.getTrainer() == null || r.getTrainerAcceptedAt() == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "La messagerie s'ouvre quand l'expert a accepté votre demande.");
            }
            return r;
        }
        Trainer t = experts.requireTrainer(u);
        PrepReservation r = reservations.findById(reservationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        if (r.getTrainer() == null || !r.getTrainer().getId().equals(t.getId()) || r.getTrainerAcceptedAt() == null
                || !"PAID".equals(r.getPaymentStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cette réservation ne vous est pas attribuée");
        }
        return r;
    }

    private void requireOpen(PrepReservation r) {
        if ("CANCELLED".equals(r.getStatus()) || "COMPLETED".equals(r.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Réservation clôturée");
        }
    }

    private boolean canReschedule(PrepReservation r) {
        return r.getScheduledAt() == null || Duration.between(Instant.now(), r.getScheduledAt()).compareTo(RESCHEDULE_LIMIT) >= 0;
    }

    private void notifyExpert(PrepReservation r, String title, String body) {
        if (r.getTrainer() != null && r.getTrainer().getUser() != null) {
            notifications.push("prep", r.getTrainer().getUser().getId(), title, body, "INFO");
        }
    }

    /* ---------------- outils ---------------- */

    static Instant parse(String value) {
        String v = value == null ? "" : value.trim();
        if (v.isEmpty()) throw bad("Indiquez une date et une heure.");
        try {
            return Instant.parse(v);
        } catch (Exception ignored) {
            try {
                return LocalDateTime.parse(v).atZone(ZONE).toInstant();
            } catch (Exception ex) {
                throw bad("Date ou heure invalide.");
            }
        }
    }

    private static void checkRange(Instant s, Instant e, Duration min, Duration max, String message) {
        if (!s.isAfter(Instant.now())) throw bad("Choisissez une date à venir.");
        if (!e.isAfter(s)) throw bad("L'heure de fin doit suivre l'heure de début.");
        Duration d = Duration.between(s, e);
        if (d.compareTo(min) < 0 || d.compareTo(max) > 0) throw bad(message);
        if (s.isAfter(Instant.now().plus(Duration.ofDays(120)))) throw bad("Planifiez au plus 120 jours à l'avance.");
    }

    static String format(Instant i) {
        return java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy 'à' HH'h'mm").format(i.atZone(ZONE));
    }

    private Map<String, Object> slotMap(ExpertSlot s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("startsAt", s.getStartsAt());
        m.put("endsAt", s.getEndsAt());
        return m;
    }

    private Map<String, Object> slotForExpert(ExpertSlot s) {
        Map<String, Object> m = slotMap(s);
        m.put("booked", s.getReservationId() != null);
        if (s.getReservationId() != null) {
            reservations.findById(s.getReservationId()).ifPresent(r -> {
                m.put("reservationId", r.getId());
                m.put("candidateName", r.getCandidate().getFullName());
                m.put("packId", r.getPack().getId());
                m.put("packLabel", r.getPack().getLabel());
            });
        }
        return m;
    }

    private Map<String, Object> availabilityMap(PrepAvailability a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.getId());
        m.put("startsAt", a.getStartsAt());
        m.put("endsAt", a.getEndsAt());
        return m;
    }

    private Map<String, Object> messageMap(PrepMessage m, User viewer) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", m.getId());
        out.put("senderRole", m.getSenderRole());
        out.put("mine", m.getSenderUserId().equals(viewer.getId()));
        out.put("body", m.getBody());
        out.put("createdAt", m.getCreatedAt());
        return out;
    }

    private static ResponseStatusException bad(String msg) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
    }
}
