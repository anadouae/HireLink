package ma.ensat.hirelink.service;

import ma.ensat.hirelink.dto.ApiDtos.InterviewRequest;
import ma.ensat.hirelink.model.Application;
import ma.ensat.hirelink.model.ApplicationStatus;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Règles d'un entretien (type, nature, lieu ou lien selon le mode, fuseau, durée), report, annulation
 * et export calendrier (.ics). L'entretien est une convocation décidée par le recruteur : aucune réponse
 * du candidat n'est attendue. Ne touche ni aux droits ni à la base : l'appelant s'en charge.
 */
@Service
public class InterviewService {

    public static final String SCHEDULED = "SCHEDULED";
    public static final String CANCELLED = "CANCELLED";

    public static final Map<String, String> TYPE_FR = Map.of(
            "ONSITE", "Sur site", "VISIO", "Visioconférence", "PHONE", "Téléphone");
    public static final Map<String, String> KIND_FR = Map.of(
            "HR", "Entretien RH",
            "TECHNICAL", "Entretien technique",
            "TECH_TEST", "Test technique",
            "MANAGER", "Entretien avec le manager",
            "CASE", "Étude de cas",
            "TEAM", "Rencontre avec l'équipe",
            "FINAL", "Entretien final");
    /** Modes proposés à la planification (Vague 4 : téléphone réintroduit). */
    private static final Set<String> SCHEDULABLE = Set.of("ONSITE", "VISIO", "PHONE");

    private static final String DEFAULT_ZONE = "Africa/Casablanca";
    private static final int DEFAULT_DURATION = 45;
    private static final Set<String> ZONES = Set.of("Africa/Casablanca", "Europe/Paris", "Europe/London", "UTC");
    private static final DateTimeFormatter ICS_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneId.of("UTC"));
    private static final DateTimeFormatter HUMAN = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy 'à' HH'h'mm", java.util.Locale.FRENCH);

    /**
     * Instantané du créneau actif (ou annulé encore daté) avant remplacement — pour l'historique.
     * Ne fabrique jamais de date : si {@code interviewAt} est null, retourne une map sans créneau.
     */
    public Map<String, Object> snapshot(Application app) {
        java.util.LinkedHashMap<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("status", app.getInterviewStatus());
        m.put("type", app.getInterviewType());
        m.put("kind", app.getInterviewKind());
        m.put("at", app.getInterviewAt() == null ? null : app.getInterviewAt().toString());
        m.put("timeZone", app.getInterviewTimeZone());
        m.put("durationMinutes", app.getInterviewDurationMinutes());
        m.put("location", app.getInterviewLocation());
        m.put("videoUrl", app.getInterviewVideoUrl());
        m.put("cancelReason", app.getInterviewCancelReason());
        return m;
    }

    /** Valide la demande et applique l'entretien (nouvelle planification ou report) : le rappel J-1 est réarmé. */
    public void schedule(Application app, InterviewRequest req) {
        String type = req.type().trim().toUpperCase();
        if (!SCHEDULABLE.contains(type)) throw bad("Choisissez un entretien sur site, en visioconférence ou par téléphone.");
        String kind = req.kind().trim().toUpperCase();
        if (!KIND_FR.containsKey(kind)) throw bad("Nature d'entretien invalide.");
        String zone = req.timeZone() == null || req.timeZone().isBlank() ? DEFAULT_ZONE : req.timeZone().trim();
        if (!ZONES.contains(zone)) throw bad("Fuseau horaire non pris en charge.");
        Instant at = req.startsAt().atZone(ZoneId.of(zone)).toInstant();
        if (at.isBefore(Instant.now())) throw bad("Le créneau d'entretien est dans le passé.");
        String location = clean(req.location());
        String video = clean(req.videoUrl());
        switch (type) {
            case "ONSITE" -> require(location, "Indiquez l'adresse de l'entretien.");
            case "PHONE" -> require(location, "Indiquez le numéro de téléphone.");
            default -> require(video, "Indiquez le lien de visioconférence.");
        }
        app.setInterviewType(type);
        app.setInterviewKind(kind);
        app.setInterviewAt(at);
        app.setInterviewTimeZone(zone);
        app.setInterviewDurationMinutes(req.durationMinutes() == null ? DEFAULT_DURATION : req.durationMinutes());
        app.setInterviewLocation(("ONSITE".equals(type) || "PHONE".equals(type)) ? location : null);
        app.setInterviewMapUrl("ONSITE".equals(type) ? clean(req.mapUrl()) : null);
        app.setInterviewVideoUrl("VISIO".equals(type) ? video : null);
        app.setInterviewParticipants(clean(req.participants()));
        app.setInterviewNotes(clean(req.instructions()));
        app.setInterviewStatus(SCHEDULED);
        app.setInterviewCancelReason(null);
        app.setInterviewReminderSent(false);
    }

    public void cancel(Application app, String reason) {
        requireActive(app);
        app.setInterviewStatus(CANCELLED);
        app.setInterviewCancelReason(reason.trim());
    }

    public boolean isActive(Application app) {
        if (app.getInterviewAt() == null) return false;
        if (CANCELLED.equals(app.getInterviewStatus())) return false;
        // Dossier terminal : plus de convocation active même si le statut entretien est resté vide/SCHEDULED.
        var st = app.getStatus();
        if (st == ApplicationStatus.REJECTED || st == ApplicationStatus.WITHDRAWN) {
            return false;
        }
        return true;
    }

    private void requireActive(Application app) {
        if (!isActive(app)) throw bad("Aucun entretien planifié sur ce dossier.");
    }

    /** « jeudi 5 novembre 2026 à 10h30 (Africa/Casablanca) » — jamais une date inventée. */
    public String when(Application app) {
        if (app.getInterviewAt() == null) return "Date non renseignée";
        ZoneId zone = zoneOf(app);
        return HUMAN.format(app.getInterviewAt().atZone(zone)) + " (" + zone.getId() + ")";
    }

    /**
     * État d'affichage Vague 4 : TO_SCHEDULE | SCHEDULED | CANCELLED | NONE.
     * Une candidature INTERVIEW sans créneau → TO_SCHEDULE (pas une date fictive).
     */
    public String planningState(Application app) {
        if (app.getStatus() != ApplicationStatus.INTERVIEW) {
            if (app.getInterviewAt() == null) return "NONE";
            return CANCELLED.equals(app.getInterviewStatus()) ? "CANCELLED" : "SCHEDULED";
        }
        if (app.getInterviewAt() == null) return "TO_SCHEDULE";
        if (CANCELLED.equals(app.getInterviewStatus())) return "CANCELLED";
        if (SCHEDULED.equals(app.getInterviewStatus()) || app.getInterviewStatus() == null) return "SCHEDULED";
        return app.getInterviewStatus();
    }

    /** Numéro de l'entretien téléphonique : ces dossiers, les seuls à ce mode, portent le numéro dans le lieu. */
    public String phoneOf(Application app) {
        return app.getInterviewLocation();
    }

    /** Lieu, lien ou numéro selon le mode, pour les messages. */
    public String whereOrHow(Application app) {
        return switch (app.getInterviewType() == null ? "" : app.getInterviewType()) {
            case "ONSITE" -> app.getInterviewLocation();
            case "VISIO" -> app.getInterviewVideoUrl();
            case "PHONE" -> "Téléphone : " + phoneOf(app);
            default -> "";
        };
    }

    /** Résumé court : « jeudi 5 novembre 2026 à 10h30 · Visioconférence · Entretien technique ». */
    public String summary(Application app) {
        return when(app) + " · " + label(TYPE_FR, app.getInterviewType(), "") + " · " + label(KIND_FR, app.getInterviewKind(), "Entretien");
    }

    /** Créneau posé et toujours valide : seul cas où l'étape « Entretien » peut envoyer une invitation. */
    public boolean isPlanned(Application app) {
        return SCHEDULED.equals(app.getInterviewStatus()) && app.getInterviewAt() != null;
    }

    /** {@link Map#getOrDefault} refuse une clé null sur les maps immuables (JDK). */
    static String label(Map<String, String> labels, String key, String fallback) {
        if (key == null || key.isBlank()) return fallback;
        return labels.getOrDefault(key, fallback);
    }

    /** Événement iCalendar (RFC 5545), importable dans Google Agenda, Outlook ou Apple Calendrier. */
    public byte[] ics(Application app) {
        int minutes = app.getInterviewDurationMinutes() == null ? DEFAULT_DURATION : app.getInterviewDurationMinutes();
        List<String> lines = new ArrayList<>(List.of(
                "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//HireLink//Entretiens//FR", "CALSCALE:GREGORIAN", "METHOD:PUBLISH",
                "BEGIN:VEVENT",
                "UID:interview-" + app.getId() + "@hirelink",
                "DTSTAMP:" + ICS_STAMP.format(Instant.now()),
                "DTSTART:" + ICS_STAMP.format(app.getInterviewAt()),
                "DTEND:" + ICS_STAMP.format(app.getInterviewAt().plusSeconds(minutes * 60L)),
                "SUMMARY:" + escape(label(KIND_FR, app.getInterviewKind(), "Entretien") + " — " + app.getJobOffer().getTitle()),
                "STATUS:" + (isActive(app) ? "CONFIRMED" : "CANCELLED")));
        String where = whereOrHow(app);
        if (where != null && !where.isBlank()) lines.add("LOCATION:" + escape(where));
        List<String> description = new ArrayList<>();
        description.add("Mode : " + label(TYPE_FR, app.getInterviewType(), ""));
        if (app.getInterviewParticipants() != null) description.add("Avec : " + app.getInterviewParticipants());
        if (app.getInterviewMapUrl() != null) description.add("Plan : " + app.getInterviewMapUrl());
        if (app.getInterviewNotes() != null) description.add("Consignes : " + app.getInterviewNotes());
        lines.add("DESCRIPTION:" + escape(String.join("\n", description)));
        lines.add("BEGIN:VALARM");
        lines.add("TRIGGER:-PT1H");
        lines.add("ACTION:DISPLAY");
        lines.add("DESCRIPTION:Entretien dans une heure");
        lines.add("END:VALARM");
        lines.add("END:VEVENT");
        lines.add("END:VCALENDAR");
        StringBuilder out = new StringBuilder();
        lines.forEach(l -> out.append(fold(l)).append("\r\n"));
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static ZoneId zoneOf(Application app) {
        try {
            return ZoneId.of(app.getInterviewTimeZone() == null ? DEFAULT_ZONE : app.getInterviewTimeZone());
        } catch (DateTimeException e) {
            return ZoneId.of(DEFAULT_ZONE);
        }
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r", "").replace("\n", "\\n");
    }

    /** Lignes de 75 octets au plus (RFC 5545), suite précédée d'une espace. */
    private static String fold(String line) {
        StringBuilder out = new StringBuilder();
        int bytes = 0;
        for (int i = 0; i < line.length(); ) {
            int cp = line.codePointAt(i);
            int size = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
            if (bytes + size > 74) {
                out.append("\r\n ");
                bytes = 1;
            }
            out.appendCodePoint(cp);
            bytes += size;
            i += Character.charCount(cp);
        }
        return out.toString();
    }

    private static String clean(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static void require(String value, String message) {
        if (value == null) throw bad(message);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
