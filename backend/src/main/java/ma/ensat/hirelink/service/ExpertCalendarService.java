package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.*;
import ma.ensat.hirelink.repository.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * Calendrier de l'expert : horaires récurrents de la semaine, créneaux ponctuels et journées fermées.
 * Les créneaux libres proposés aux candidats sont générés à partir de ces trois sources, en heure du Maroc,
 * sans chevauchement avec un créneau existant et avec un délai minimal avant la séance.
 */
@Service
public class ExpertCalendarService {

    static final ZoneId ZONE = PrepScheduleService.ZONE;
    /** Plancher plateforme : aucun préavis plus court, même si un pack ou un expert en demande moins. */
    public static final Duration LEAD_TIME = Duration.ofHours(12);
    /** Borne haute d'un préavis configuré (une semaine), pour qu'un expert ne bloque pas son agenda par erreur. */
    public static final int MAX_LEAD_HOURS = 168;
    /** Fenêtre de réservation ouverte aux candidats. */
    public static final int HORIZON_DAYS = 28;
    static final Set<Integer> SLOT_LENGTHS = Set.of(30, 45, 60, 90, 120);
    private static final int MAX_RULES = 28;
    private static final String[] DAY_FR = {"", "Lundi", "Mardi", "Mercredi", "Jeudi", "Vendredi", "Samedi", "Dimanche"};

    /** Créneau libre : slotId renseigné pour un créneau ponctuel, absent pour un créneau issu des horaires. */
    public record FreeSlot(Long slotId, Instant start, Instant end, String source) {}

    private final ExpertWeeklyHoursRepository weekly;
    private final ExpertBlockedDayRepository blocked;
    private final ExpertSlotRepository slots;
    private final TrainerRepository trainers;
    private final PrepReservationRepository reservations;
    private final PrepPackRepository packs;

    public static final int DEFAULT_MIN_WEEKLY_MINUTES = 360;

    @org.springframework.beans.factory.annotation.Autowired
    private PrepWaitlistService waitlist;

    @org.springframework.beans.factory.annotation.Autowired
    private PrepSettingsRepository settingsRepo;

    public ExpertCalendarService(ExpertWeeklyHoursRepository weekly, ExpertBlockedDayRepository blocked,
                                 ExpertSlotRepository slots, TrainerRepository trainers,
                                 PrepReservationRepository reservations, PrepPackRepository packs) {
        this.weekly = weekly;
        this.blocked = blocked;
        this.slots = slots;
        this.trainers = trainers;
        this.reservations = reservations;
        this.packs = packs;
    }

    /** Préavis effectif en heures : le plus long entre le plancher plateforme, le préavis du pack et celui de l'expert. */
    public static int effectiveLeadHours(Integer packHours, Integer expertHours) {
        int hours = (int) LEAD_TIME.toHours();
        if (packHours != null) hours = Math.max(hours, packHours);
        if (expertHours != null) hours = Math.max(hours, expertHours);
        return hours;
    }

    /** Préavis effectif d'un couple expert + pack (packId null = tout l'agenda de l'expert). */
    @Transactional(readOnly = true)
    public int leadHours(Long trainerId, Long packId) {
        PrepPack pack = packId == null ? null : packs.findById(packId).orElse(null);
        Integer packHours = pack == null ? null : pack.getLeadTimeHours();
        Integer expertHours = trainerId == null ? null : trainers.findById(trainerId).map(Trainer::getLeadTimeHours).orElse(null);
        return effectiveLeadHours(packHours, expertHours);
    }

    /* ---------------- créneaux libres ---------------- */

    @Transactional(readOnly = true)
    public List<FreeSlot> freeSlots(Long trainerId, Instant from, Instant to) {
        return freeSlots(trainerId, from, to, null);
    }

    /**
     * Créneaux libres pour une séance de {@code minutes} minutes (null = durée des horaires) : un créneau ponctuel doit
     * durer au moins la séance ; un créneau des horaires démarre au pas de la plage et doit tenir avant sa fin.
     */
    @Transactional(readOnly = true)
    public List<FreeSlot> freeSlots(Long trainerId, Instant from, Instant to, Integer minutes) {
        return freeSlots(trainerId, from, to, minutes, null);
    }

    /** Idem, en ne gardant que les créneaux ponctuels ouverts au pack {@code packId} (null = tous les créneaux). */
    @Transactional(readOnly = true)
    public List<FreeSlot> freeSlots(Long trainerId, Instant from, Instant to, Integer minutes, Long packId) {
        if (!to.isAfter(from)) return List.of();
        LocalDate firstDay = from.atZone(ZONE).toLocalDate();
        LocalDate lastDay = to.atZone(ZONE).toLocalDate();
        Set<LocalDate> closed = new HashSet<>();
        blocked.findByTrainerIdAndDayBetween(trainerId, firstDay, lastDay).forEach(b -> closed.add(b.getDay()));
        // Créneaux existants (libres ou réservés) touchant la fenêtre, élargie d'une journée pour les chevauchements.
        List<ExpertSlot> existing = slots.findByTrainerIdAndStartsAtLessThanAndEndsAtGreaterThanOrderByStartsAtAsc(
                trainerId, to.plus(Duration.ofDays(1)), from.minus(Duration.ofDays(1)));
        List<FreeSlot> out = new ArrayList<>();
        for (ExpertSlot s : existing) {
            if (s.getReservationId() != null || s.getStartsAt().isBefore(from) || !s.getStartsAt().isBefore(to)) continue;
            if (closed.contains(s.getStartsAt().atZone(ZONE).toLocalDate())) continue;
            if (minutes != null && Duration.between(s.getStartsAt(), s.getEndsAt()).toMinutes() < minutes) continue;
            if (packId != null && s.getPackId() != null && !packId.equals(s.getPackId())) continue;
            out.add(new FreeSlot(s.getId(), s.getStartsAt(), s.getEndsAt(), "MANUAL"));
        }
        List<ExpertWeeklyHours> rules = weekly.findByTrainerIdOrderByDayOfWeekAscStartMinuteAsc(trainerId);
        if (!rules.isEmpty()) {
            for (LocalDate d = firstDay; !d.isAfter(lastDay); d = d.plusDays(1)) {
                if (closed.contains(d)) continue;
                int dow = d.getDayOfWeek().getValue();
                for (ExpertWeeklyHours r : rules) {
                    if (r.getDayOfWeek() != dow) continue;
                    int len = minutes == null ? r.getSlotMinutes() : minutes;
                    for (int m = r.getStartMinute(); m + len <= r.getEndMinute(); m += r.getSlotMinutes()) {
                        Instant s = d.atStartOfDay(ZONE).plusMinutes(m).toInstant();
                        Instant e = s.plus(Duration.ofMinutes(len));
                        if (s.isBefore(from) || !s.isBefore(to)) continue;
                        if (overlaps(existing, s, e)) continue;
                        out.add(new FreeSlot(null, s, e, "WEEKLY"));
                    }
                }
            }
        }
        out.sort(Comparator.comparing(FreeSlot::start));
        return out;
    }

    /** Minimum d'heures ouvertes par semaine, réglé par l'administrateur (6 h par défaut). */
    @Transactional(readOnly = true)
    public int minWeeklyMinutes() {
        if (settingsRepo == null) return DEFAULT_MIN_WEEKLY_MINUTES;
        return settingsRepo.findById(1L).map(PrepSettings::getMinWeeklyMinutes)
                .filter(v -> v != null && v > 0).orElse(DEFAULT_MIN_WEEKLY_MINUTES);
    }

    /** Heures ouvertes sur une semaine : horaires récurrents déclarés + créneaux ponctuels libres des 7 prochains jours. */
    @Transactional(readOnly = true)
    public int weeklyOpenMinutes(Long trainerId) {
        if (trainerId == null) return 0;
        int total = 0;
        for (ExpertWeeklyHours r : weekly.findByTrainerIdOrderByDayOfWeekAscStartMinuteAsc(trainerId)) {
            total += Math.max(0, r.getEndMinute() - r.getStartMinute());
        }
        Instant now = Instant.now();
        Instant limit = now.plus(Duration.ofDays(7));
        for (ExpertSlot s : slots.findByTrainerIdAndReservationIdIsNullAndStartsAtAfterOrderByStartsAtAsc(trainerId, now)) {
            if (!s.getStartsAt().isBefore(limit)) continue;
            total += (int) Math.max(0, Duration.between(s.getStartsAt(), s.getEndsAt()).toMinutes());
        }
        return total;
    }

    /** Un expert suspendu ou sous le minimum d'heures ouvertes n'accepte plus de nouveaux candidats. */
    @Transactional(readOnly = true)
    public boolean isBookable(Trainer t) {
        if (t == null || t.isSuspended()) return false;
        return weeklyOpenMinutes(t.getId()) >= minWeeklyMinutes();
    }

    /** Créneaux libres réservables par un candidat : à partir de maintenant + délai minimal, sur la fenêtre ouverte. */
    @Transactional(readOnly = true)
    public List<FreeSlot> bookable(Long trainerId, int days) {
        return bookable(trainerId, days, null);
    }

    @Transactional(readOnly = true)
    public List<FreeSlot> bookable(Long trainerId, int days, Integer minutes) {
        return bookable(trainerId, days, minutes, null);
    }

    @Transactional(readOnly = true)
    public List<FreeSlot> bookable(Long trainerId, int days, Integer minutes, Long packId) {
        Trainer t = trainerId == null ? null : trainers.findById(trainerId).orElse(null);
        if (t == null || !isBookable(t)) return List.of();
        Instant from = Instant.now().plus(Duration.ofHours(leadHours(trainerId, packId)));
        return freeSlots(trainerId, from, Instant.now().plus(Duration.ofDays(days)), minutes, packId);
    }

    /** Créneaux libres pour un candidat déjà engagé (report, nouvelle date après annulation de l'expert). */
    @Transactional(readOnly = true)
    public List<FreeSlot> freeForExisting(Long trainerId, int days, Integer minutes, Long packId) {
        if (trainerId == null) return List.of();
        Instant from = Instant.now().plus(Duration.ofHours(leadHours(trainerId, packId)));
        return freeSlots(trainerId, from, Instant.now().plus(Duration.ofDays(days)), minutes, packId);
    }

    /** Vérifie qu'un créneau (ponctuel ou généré) est réservable ; renvoie le créneau verrouillé pour la réservation. */
    @Transactional
    public ExpertSlot lock(Long trainerId, Long reservationId, Long slotId, Instant start) {
        return lock(trainerId, reservationId, 1, null, slotId, start);
    }

    /** Verrouille un créneau pour la séance n° sessionNo d'une réservation (durée minutes, null = durée des horaires). */
    @Transactional
    public ExpertSlot lock(Long trainerId, Long reservationId, int sessionNo, Integer minutes, Long slotId, Instant start) {
        return lock(trainerId, reservationId, sessionNo, minutes, slotId, start, null);
    }

    /**
     * Retient un créneau avant le paiement : il est bloqué pour les autres candidats jusqu'à {@code heldUntil}.
     * Si l'autorisation aboutit, le créneau devient tenu (heldUntil effacé) jusqu'à la réponse de l'expert.
     */
    @Transactional
    public ExpertSlot hold(Long trainerId, Long reservationId, int sessionNo, Integer minutes, Long slotId, Instant start, Instant heldUntil) {
        return lock(trainerId, reservationId, sessionNo, minutes, slotId, start, heldUntil);
    }

    private ExpertSlot lock(Long trainerId, Long reservationId, int sessionNo, Integer minutes, Long slotId, Instant start,
                            Instant heldUntil) {
        Trainer trainer = trainerId == null ? null : trainers.findById(trainerId).orElse(null);
        if (trainer == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Expert introuvable");
        }
        if (trainer.isSuspended()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cet expert est suspendu et ne peut plus recevoir de nouvelles séances.");
        }
        if (heldUntil != null && weeklyOpenMinutes(trainerId) < minWeeklyMinutes()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cet expert n'a pas encore assez d'heures ouvertes dans la semaine (minimum "
                            + String.format(Locale.ROOT, "%dh%02d", minWeeklyMinutes() / 60, minWeeklyMinutes() % 60)
                            + "). Choisissez un autre expert.");
        }
        PrepReservation reservation = reservationId == null ? null : reservations.findById(reservationId).orElse(null);
        Long packId = reservation == null || reservation.getPack() == null ? null : reservation.getPack().getId();
        int lead = leadHours(trainerId, packId);
        Instant from = Instant.now().plus(Duration.ofHours(lead));
        if (start != null && start.isBefore(from) || start == null && slotId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Choisissez un créneau au moins " + lead + " heures à l'avance.");
        }
        if (slotId != null) {
            ExpertSlot slot = slots.findById(slotId).filter(s -> s.getTrainerId().equals(trainerId))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Créneau introuvable"));
            if (slot.getStartsAt().isBefore(from)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Choisissez un créneau au moins " + lead + " heures à l'avance.");
            }
            if (blocked.findByTrainerIdAndDay(trainerId, slot.getStartsAt().atZone(ZONE).toLocalDate()).isPresent()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "L'expert a fermé cette journée. Choisissez un autre créneau.");
            }
            if (minutes != null && Duration.between(slot.getStartsAt(), slot.getEndsAt()).toMinutes() < minutes) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ce créneau est trop court pour cette séance (" + minutes + " min).");
            }
            if (slots.claim(slot.getId(), trainerId, reservationId, sessionNo, heldUntil) != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce créneau vient d'être réservé. Choisissez-en un autre.");
            }
            // La requête de verrou contourne le contexte de persistance : on resynchronise l'entité chargée,
            // sinon le prochain flush (meeting_url) réécrit reservation_id/session_no à NULL et annule la réservation.
            slot.setReservationId(reservationId);
            slot.setSessionNo(sessionNo);
            slot.setHeldUntil(heldUntil);
            return slot;
        }
        FreeSlot free = freeSlots(trainerId, start, start.plusSeconds(60), minutes).stream()
                .filter(f -> f.slotId() == null && f.start().equals(start)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Ce créneau n'est plus libre. Choisissez-en un autre."));
        ExpertSlot slot = new ExpertSlot();
        slot.setTrainerId(trainerId);
        slot.setStartsAt(free.start());
        slot.setEndsAt(free.end());
        slot.setSource("WEEKLY");
        slot.setReservationId(reservationId);
        slot.setSessionNo(sessionNo);
        slot.setHeldUntil(heldUntil);
        try {
            return slots.saveAndFlush(slot);
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce créneau vient d'être réservé. Choisissez-en un autre.");
        }
    }

    /* ---------------- espace expert ---------------- */

    @Transactional(readOnly = true)
    public Map<String, Object> calendar(User u, String weekStart) {
        Trainer t = requireTrainer(u);
        LocalDate today = LocalDate.now(ZONE);
        LocalDate monday = parseDay(weekStart, today).with(DayOfWeek.MONDAY);
        Instant from = monday.atStartOfDay(ZONE).toInstant();
        Instant to = monday.plusDays(7).atStartOfDay(ZONE).toInstant();
        Instant now = Instant.now();
        List<FreeSlot> free = freeSlots(t.getId(), from.isAfter(now) ? from : now, to);
        List<ExpertSlot> booked = slots.findByTrainerIdAndStartsAtLessThanAndEndsAtGreaterThanOrderByStartsAtAsc(t.getId(), to, from)
                .stream().filter(s -> s.getReservationId() != null).toList();
        Map<LocalDate, String> closed = new HashMap<>();
        blocked.findByTrainerIdAndDayBetween(t.getId(), monday, monday.plusDays(6)).forEach(b -> closed.put(b.getDay(), b.getNote() == null ? "" : b.getNote()));
        List<Map<String, Object>> days = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDate d = monday.plusDays(i);
            Map<String, Object> day = new LinkedHashMap<>();
            day.put("date", d.toString());
            day.put("label", DAY_FR[d.getDayOfWeek().getValue()]);
            day.put("past", d.isBefore(today));
            day.put("blocked", closed.containsKey(d));
            day.put("blockedNote", closed.get(d));
            List<Map<String, Object>> items = new ArrayList<>();
            for (ExpertSlot s : booked) {
                if (!s.getStartsAt().atZone(ZONE).toLocalDate().equals(d)) continue;
                Map<String, Object> m = slotItem(s.getId(), s.getStartsAt(), s.getEndsAt(), "BOOKED", s.getSource());
                reservations.findById(s.getReservationId()).ifPresent(r -> {
                    m.put("reservationId", r.getId());
                    m.put("sessionNo", s.getSessionNo());
                    m.put("sessionCount", r.getPack().getSessionCount());
                    m.put("packLabel", r.getPack().getLabel());
                    m.put("candidateName", r.getCandidate().getFullName());
                });
                items.add(m);
            }
            for (FreeSlot f : free) {
                if (f.start().atZone(ZONE).toLocalDate().equals(d)) items.add(slotItem(f.slotId(), f.start(), f.end(), "FREE", f.source()));
            }
            items.sort(Comparator.comparing(m -> (Instant) m.get("startsAt")));
            day.put("slots", items);
            days.add(day);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("weekStart", monday.toString());
        out.put("days", days);
        out.put("weekly", weekly.findByTrainerIdOrderByDayOfWeekAscStartMinuteAsc(t.getId()).stream().map(this::ruleMap).toList());
        out.put("blockedDays", blocked.findByTrainerIdAndDayGreaterThanEqualOrderByDayAsc(t.getId(), today).stream().map(b -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", b.getId());
            m.put("day", b.getDay().toString());
            m.put("note", b.getNote());
            return m;
        }).toList());
        out.put("leadTimeHours", effectiveLeadHours(null, t.getLeadTimeHours()));
        out.put("horizonDays", HORIZON_DAYS);
        out.put("slotLengths", SLOT_LENGTHS.stream().sorted().toList());
        out.put("minWeeklyMinutes", minWeeklyMinutes());
        out.put("weeklyOpenMinutes", weeklyOpenMinutes(t.getId()));
        out.put("bookable", isBookable(t));
        return out;
    }

    /** Remplace les horaires récurrents de l'expert. */
    @Transactional
    public Map<String, Object> setWeekly(User u, List<Map<String, Object>> body) {
        Trainer t = requireTrainer(u);
        List<ExpertWeeklyHours> rules = new ArrayList<>();
        for (Map<String, Object> m : body == null ? List.<Map<String, Object>>of() : body) {
            int day = intOf(m.get("dayOfWeek"), "Jour invalide");
            if (day < 1 || day > 7) throw bad("Jour invalide");
            int start = minutes(m.get("start")), end = minutes(m.get("end"));
            int len = m.get("slotMinutes") == null ? 60 : intOf(m.get("slotMinutes"), "Durée invalide");
            if (!SLOT_LENGTHS.contains(len)) throw bad("Durée d'un créneau : 30, 45, 60, 90 ou 120 minutes.");
            if (end <= start || end - start < len) {
                throw bad(DAY_FR[day] + " : la plage doit durer au moins " + len + " minutes.");
            }
            ExpertWeeklyHours r = new ExpertWeeklyHours();
            r.setTrainerId(t.getId());
            r.setDayOfWeek(day);
            r.setStartMinute(start);
            r.setEndMinute(end);
            r.setSlotMinutes(len);
            for (ExpertWeeklyHours o : rules) {
                if (o.getDayOfWeek() == day && start < o.getEndMinute() && end > o.getStartMinute()) {
                    throw bad(DAY_FR[day] + " : deux plages se chevauchent.");
                }
            }
            rules.add(r);
        }
        if (rules.size() > MAX_RULES) throw bad(MAX_RULES + " plages maximum.");
        weekly.deleteByTrainerId(t.getId());
        weekly.flush();
        weekly.saveAll(rules);
        // De nouvelles disponibilités ouvrent des créneaux pour tous les packs de l'expert.
        if (isBookable(t)) waitlist.notifyNewAvailability(t.getId(), null);
        return calendar(u, null);
    }

    @Transactional
    public Map<String, Object> addBlocked(User u, String day, String note) {
        Trainer t = requireTrainer(u);
        LocalDate d = parseDay(day, null);
        if (d == null) throw bad("Indiquez la date à fermer.");
        if (d.isBefore(LocalDate.now(ZONE))) throw bad("Cette date est passée.");
        if (blocked.findByTrainerIdAndDay(t.getId(), d).isEmpty()) {
            ExpertBlockedDay b = new ExpertBlockedDay();
            b.setTrainerId(t.getId());
            b.setDay(d);
            b.setNote(ExpertService.clip(note, 120));
            blocked.save(b);
        }
        return calendar(u, d.toString());
    }

    @Transactional
    public Map<String, Object> removeBlocked(User u, Long id) {
        Trainer t = requireTrainer(u);
        ExpertBlockedDay b = blocked.findById(id).filter(x -> x.getTrainerId().equals(t.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Journée introuvable"));
        blocked.delete(b);
        return calendar(u, b.getDay().toString());
    }

    /* ---------------- outils ---------------- */

    public static Map<String, Object> slotItem(Long id, Instant s, Instant e, String state, String source) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("startsAt", s);
        m.put("endsAt", e);
        m.put("state", state);
        m.put("source", source);
        return m;
    }

    private Map<String, Object> ruleMap(ExpertWeeklyHours r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getId());
        m.put("dayOfWeek", r.getDayOfWeek());
        m.put("dayLabel", DAY_FR[r.getDayOfWeek()]);
        m.put("start", hhmm(r.getStartMinute()));
        m.put("end", hhmm(r.getEndMinute()));
        m.put("slotMinutes", r.getSlotMinutes());
        return m;
    }

    private static boolean overlaps(List<ExpertSlot> existing, Instant s, Instant e) {
        for (ExpertSlot x : existing) {
            if (x.getStartsAt().isBefore(e) && x.getEndsAt().isAfter(s)) return true;
        }
        return false;
    }

    private Trainer requireTrainer(User u) {
        if (u == null || u.getRole() != Role.FORMATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux experts partenaires");
        }
        return trainers.findByUser_Id(u.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Aucun profil expert n'est lié à ce compte"));
    }

    static String hhmm(int m) {
        return String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60);
    }

    static int minutes(Object v) {
        String s = v == null ? "" : String.valueOf(v).trim();
        try {
            LocalTime t = LocalTime.parse(s.length() == 4 ? "0" + s : s);
            return t.getHour() * 60 + t.getMinute();
        } catch (DateTimeParseException e) {
            throw bad("Heure invalide : utilisez le format HH:MM.");
        }
    }

    private static LocalDate parseDay(String s, LocalDate fallback) {
        if (s == null || s.isBlank()) return fallback;
        try {
            return LocalDate.parse(s.trim());
        } catch (DateTimeParseException e) {
            throw bad("Date invalide : utilisez le format AAAA-MM-JJ.");
        }
    }

    private static int intOf(Object v, String msg) {
        try {
            return v instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(v).trim());
        } catch (RuntimeException e) {
            throw bad(msg);
        }
    }

    private static ResponseStatusException bad(String msg) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
    }
}
