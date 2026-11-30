package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.ExpertCalendarService;
import ma.ensat.hirelink.service.ExpertRatingService;
import ma.ensat.hirelink.service.ExpertService;
import ma.ensat.hirelink.service.PrepEarningService;
import ma.ensat.hirelink.service.PrepScheduleService;
import ma.ensat.hirelink.service.PrepService;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/** Packs ponctuels (candidat) et espace expert : catalogue, réservation, paiement, planning, messagerie, gains. */
@RestController
@RequestMapping("/api/v1/prep")
public class PrepController {

    private final PrepService prep;
    private final ExpertService experts;
    private final PrepScheduleService schedule;
    private final PrepEarningService earningsService;
    private final ExpertRatingService ratings;
    private final ExpertCalendarService calendar;

    public PrepController(PrepService prep, ExpertService experts, PrepScheduleService schedule,
                          PrepEarningService earningsService, ExpertRatingService ratings,
                          ExpertCalendarService calendar) {
        this.calendar = calendar;
        this.prep = prep;
        this.experts = experts;
        this.schedule = schedule;
        this.earningsService = earningsService;
        this.ratings = ratings;
    }

    /** Offre visée rattachée à la réservation (offre HireLink, du catalogue, ou lien / texte collé). */
    @PreAuthorize("hasRole('CANDIDAT')")
    @PostMapping("/reservations/{id}/targets")
    public Map<String, Object> addTarget(@AuthenticationPrincipal User user, @PathVariable Long id,
                                         @RequestBody Map<String, Object> body) {
        return prep.addTarget(user, id, body);
    }

    @PreAuthorize("hasRole('CANDIDAT')")
    @DeleteMapping("/reservations/{id}/targets/{targetId}")
    public Map<String, Object> removeTarget(@AuthenticationPrincipal User user, @PathVariable Long id,
                                            @PathVariable Long targetId) {
        return prep.removeTarget(user, id, targetId);
    }

    /** Avis du candidat sur l'expert, après une séance terminée. */
    @PreAuthorize("hasRole('CANDIDAT')")
    @PostMapping("/reservations/{id}/rating")
    public Map<String, Object> rate(@AuthenticationPrincipal User user, @PathVariable Long id,
                                    @RequestBody Map<String, Object> body) {
        return ratings.rate(user, id, body == null ? null : body.get("stars"), body == null ? null : body.get("comment"));
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @GetMapping("/trainer/ratings")
    public Map<String, Object> trainerRatings(@AuthenticationPrincipal User user) {
        return ratings.forTrainer(experts.requireTrainer(user));
    }

    /** Réponse publique de l'expert à un avis. */
    @PreAuthorize("hasRole('FORMATEUR')")
    @PostMapping("/trainer/ratings/{id}/reply")
    public Map<String, Object> replyRating(@AuthenticationPrincipal User user, @PathVariable Long id,
                                           @RequestBody Map<String, Object> body) {
        return ratings.reply(experts.requireTrainer(user), id, body == null ? null : body.get("reply"));
    }

    /* ---------------- calendrier de l'expert ---------------- */

    @PreAuthorize("hasRole('FORMATEUR')")
    @GetMapping("/trainer/calendar")
    public Map<String, Object> calendar(@AuthenticationPrincipal User user, @RequestParam(required = false) String from) {
        return calendar.calendar(user, from);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @PutMapping("/trainer/weekly-hours")
    public Map<String, Object> weeklyHours(@AuthenticationPrincipal User user, @RequestBody List<Map<String, Object>> body) {
        return calendar.setWeekly(user, body);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @PostMapping("/trainer/blocked-days")
    public Map<String, Object> blockDay(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        return calendar.addBlocked(user, text(body, "day"), text(body, "note"));
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @DeleteMapping("/trainer/blocked-days/{dayId}")
    public Map<String, Object> unblockDay(@AuthenticationPrincipal User user, @PathVariable Long dayId) {
        return calendar.removeBlocked(user, dayId);
    }

    @GetMapping("/packs")
    public List<Map<String, Object>> packs() {
        return prep.listActivePacks();
    }

    /** Pack inclus dans l'abonnement du candidat : montant à payer 0 et mention à afficher. */
    @PreAuthorize("hasRole('CANDIDAT')")
    @GetMapping("/packs/{id}/inclusion")
    public Map<String, Object> inclusion(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return prep.inclusion(user, id);
    }

    @GetMapping("/reservations")
    public List<Map<String, Object>> mine(@AuthenticationPrincipal User user) {
        return prep.mine(user);
    }

    @PostMapping("/reservations")
    public Map<String, Object> reserve(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        Long packId = body.get("packId") instanceof Number n ? n.longValue()
                : Long.parseLong(String.valueOf(body.get("packId")));
        String note = body.get("note") == null ? null : String.valueOf(body.get("note"));
        Long trainerId = body.get("trainerId") == null || String.valueOf(body.get("trainerId")).isBlank()
                ? null : number(body, "trainerId");
        return prep.reserve(user, packId, note, trainerId);
    }

    @PostMapping("/reservations/{id}/pay")
    public Map<String, Object> pay(@AuthenticationPrincipal User user,
                                   @PathVariable Long id,
                                   @RequestBody Map<String, Object> body) {
        String scenario = body.get("scenario") == null ? "SUCCESS" : String.valueOf(body.get("scenario"));
        String key = body.get("idempotencyKey") == null ? null : String.valueOf(body.get("idempotencyKey"));
        return prep.pay(user, id, scenario, key, body);
    }

    @PostMapping("/reservations/{id}/cancel")
    public Map<String, Object> cancel(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return prep.cancel(user, id);
    }

    /* ---------------- experts publiés, planning et messagerie (candidat) ---------------- */

    @GetMapping("/experts")
    public List<Map<String, Object>> experts(@AuthenticationPrincipal User user,
                                             @RequestParam(required = false) String domaine,
                                             @RequestParam(required = false) String pack) {
        return experts.expertsFor(user, domaine, pack);
    }

    /** Liste de référence des domaines d'expertise (filtres et formulaires). */
    @GetMapping("/sectors")
    public Map<String, String> sectors() {
        return ExpertService.SECTORS;
    }

    @GetMapping("/experts/{id}")
    public Map<String, Object> expert(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return experts.publishedExpert(id, user);
    }

    @GetMapping("/experts/{id}/photo")
    public ResponseEntity<Resource> photo(@AuthenticationPrincipal User user, @PathVariable Long id) {
        ExpertService.FileOut f = experts.photo(id, user);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(f.mediaType()))
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=600")
                .header("X-Content-Type-Options", "nosniff")
                .body(f.resource());
    }

    @GetMapping("/reservations/{id}/planning")
    public Map<String, Object> planning(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return schedule.planning(user, id);
    }

    @PostMapping("/reservations/{id}/availabilities")
    public Map<String, Object> addAvailability(@AuthenticationPrincipal User user, @PathVariable Long id,
                                               @RequestBody Map<String, Object> body) {
        return schedule.addAvailability(user, id, text(body, "startsAt"), text(body, "endsAt"));
    }

    @DeleteMapping("/reservations/{id}/availabilities/{availabilityId}")
    public Map<String, Object> deleteAvailability(@AuthenticationPrincipal User user, @PathVariable Long id,
                                                  @PathVariable Long availabilityId) {
        return schedule.deleteAvailability(user, id, availabilityId);
    }

    @PostMapping("/reservations/{id}/book")
    public Map<String, Object> book(@AuthenticationPrincipal User user, @PathVariable Long id,
                                    @RequestBody Map<String, Object> body) {
        Long slotId = body == null || body.get("slotId") == null || String.valueOf(body.get("slotId")).isBlank()
                ? null : number(body, "slotId");
        return schedule.book(user, id, slotId, text(body, "startsAt"));
    }

    @PostMapping("/reservations/{id}/release")
    public Map<String, Object> release(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return schedule.releaseBooking(user, id);
    }

    @GetMapping("/reservations/{id}/messages")
    public Map<String, Object> messages(@AuthenticationPrincipal User user, @PathVariable Long id,
                                        @RequestParam(required = false) Long after) {
        return schedule.thread(user, id, after);
    }

    @PostMapping("/reservations/{id}/messages")
    public Map<String, Object> postMessage(@AuthenticationPrincipal User user, @PathVariable Long id,
                                           @RequestBody Map<String, Object> body) {
        return schedule.post(user, id, text(body, "body"));
    }

    /* ---------------- espace expert ---------------- */

    @PreAuthorize("hasRole('FORMATEUR')")
    @GetMapping("/trainer/me")
    public Map<String, Object> me(@AuthenticationPrincipal User user) {
        return experts.me(user);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @PatchMapping("/trainer/me")
    public Map<String, Object> updateMe(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        return experts.updateMe(user, body);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @PostMapping(value = "/trainer/me/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> updatePhoto(@AuthenticationPrincipal User user, @RequestPart("file") MultipartFile file) {
        return experts.updatePhoto(user, file);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @DeleteMapping("/trainer/me/photo")
    public Map<String, Object> deletePhoto(@AuthenticationPrincipal User user) {
        return experts.deletePhoto(user);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @GetMapping("/trainer/reservations")
    public List<Map<String, Object>> trainerReservations(@AuthenticationPrincipal User user,
                                                         @RequestParam(required = false) Long packId) {
        return prep.listTrainerReservations(user, packId);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @PostMapping("/trainer/reservations/{id}/accept")
    public Map<String, Object> accept(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return prep.trainerDecision(user, id, true);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @PostMapping("/trainer/reservations/{id}/decline")
    public Map<String, Object> decline(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return prep.trainerDecision(user, id, false);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @PostMapping("/trainer/reservations/{id}/complete")
    public Map<String, Object> complete(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return prep.completeSession(user, id);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @GetMapping("/trainer/slots")
    public List<Map<String, Object>> slots(@AuthenticationPrincipal User user) {
        return schedule.expertSlots(user);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @PostMapping("/trainer/slots")
    public Map<String, Object> addSlot(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        return schedule.addSlot(user, text(body, "startsAt"), text(body, "endsAt"));
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @DeleteMapping("/trainer/slots/{slotId}")
    public ResponseEntity<Void> deleteSlot(@AuthenticationPrincipal User user, @PathVariable Long slotId) {
        schedule.deleteSlot(user, slotId);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @GetMapping("/trainer/earnings")
    public Map<String, Object> earnings(@AuthenticationPrincipal User user) {
        return earningsService.forTrainer(experts.requireTrainer(user));
    }

    private static String text(Map<String, Object> body, String key) {
        return body == null || body.get(key) == null ? null : String.valueOf(body.get(key));
    }

    private static Long number(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        if (v instanceof Number n) return n.longValue();
        try {
            return Long.parseLong(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identifiant invalide");
        }
    }
}
