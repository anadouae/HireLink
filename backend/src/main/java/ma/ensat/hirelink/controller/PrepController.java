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
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Packs ponctuels (candidat) et espace expert : catalogue, réservation, paiement, planning, gains. */
@RestController
@RequestMapping("/api/v1/prep")
@Tag(name = "Packs et experts", description = "Réservations de packs, planning, séances et avis sur les experts.")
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
    @Operation(summary = "Add target")
    @PostMapping("/reservations/{id}/targets")
    public Map<String, Object> addTarget(@AuthenticationPrincipal User user, @PathVariable Long id,
                                         @RequestBody Map<String, Object> body) {
        return prep.addTarget(user, id, body);
    }

    @PreAuthorize("hasRole('CANDIDAT')")
    @Operation(summary = "Remove target")
    @DeleteMapping("/reservations/{id}/targets/{targetId}")
    public Map<String, Object> removeTarget(@AuthenticationPrincipal User user, @PathVariable Long id,
                                            @PathVariable Long targetId) {
        return prep.removeTarget(user, id, targetId);
    }

    /** Avis du candidat sur l'expert, après une séance terminée. */
    @PreAuthorize("hasRole('CANDIDAT')")
    @Operation(summary = "Noter un expert après une séance terminée")
    @PostMapping("/reservations/{id}/rating")
    public Map<String, Object> rate(@AuthenticationPrincipal User user, @PathVariable Long id,
                                    @RequestBody Map<String, Object> body) {
        return ratings.rate(user, id, body == null ? null : body.get("stars"), body == null ? null : body.get("comment"));
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Trainer ratings")
    @GetMapping("/trainer/ratings")
    public Map<String, Object> trainerRatings(@AuthenticationPrincipal User user) {
        return ratings.forTrainer(experts.requireTrainer(user));
    }

    /** Réponse publique de l'expert à un avis. */
    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Reply rating")
    @PostMapping("/trainer/ratings/{id}/reply")
    public Map<String, Object> replyRating(@AuthenticationPrincipal User user, @PathVariable Long id,
                                           @RequestBody Map<String, Object> body) {
        return ratings.reply(experts.requireTrainer(user), id, body == null ? null : body.get("reply"));
    }

    /* ---------------- calendrier de l'expert ---------------- */

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Calendar")
    @GetMapping("/trainer/calendar")
    public Map<String, Object> calendar(@AuthenticationPrincipal User user, @RequestParam(required = false) String from) {
        return calendar.calendar(user, from);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Weekly hours")
    @PutMapping("/trainer/weekly-hours")
    public Map<String, Object> weeklyHours(@AuthenticationPrincipal User user, @RequestBody List<Map<String, Object>> body) {
        return calendar.setWeekly(user, body);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Block day")
    @PostMapping("/trainer/blocked-days")
    public Map<String, Object> blockDay(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        return calendar.addBlocked(user, text(body, "day"), text(body, "note"));
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Unblock day")
    @DeleteMapping("/trainer/blocked-days/{dayId}")
    public Map<String, Object> unblockDay(@AuthenticationPrincipal User user, @PathVariable Long dayId) {
        return calendar.removeBlocked(user, dayId);
    }

    @Operation(summary = "Packs")
    @GetMapping("/packs")
    public List<Map<String, Object>> packs() {
        return prep.listActivePacks();
    }

    @Operation(summary = "Mine")
    @GetMapping("/reservations")
    public List<Map<String, Object>> mine(@AuthenticationPrincipal User user) {
        return prep.mine(user);
    }

    @Operation(summary = "One")
    @GetMapping("/reservations/{id}")
    public Map<String, Object> one(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return prep.one(user, id);
    }

    @Operation(summary = "Reserve")
    @PostMapping("/reservations")
    public Map<String, Object> reserve(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        Long packId = body.get("packId") instanceof Number n ? n.longValue()
                : Long.parseLong(String.valueOf(body.get("packId")));
        String note = body.get("note") == null ? null : String.valueOf(body.get("note"));
        Long trainerId = body.get("trainerId") == null || String.valueOf(body.get("trainerId")).isBlank()
                ? null : number(body, "trainerId");
        return prep.reserve(user, packId, note, trainerId);
    }

    @Operation(summary = "Payer un abonnement")
    @PostMapping("/reservations/{id}/pay")
    public Map<String, Object> pay(@AuthenticationPrincipal User user,
                                   @PathVariable Long id,
                                   @RequestBody Map<String, Object> body) {
        String scenario = body.get("scenario") == null ? "SUCCESS" : String.valueOf(body.get("scenario"));
        String key = body.get("idempotencyKey") == null ? null : String.valueOf(body.get("idempotencyKey"));
        return prep.pay(user, id, scenario, key, body);
    }

    @Operation(summary = "Cancel")
    @PostMapping("/reservations/{id}/cancel")
    public Map<String, Object> cancel(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return prep.cancel(user, id);
    }

    /** Premiers créneaux avant paiement : ceux de l'expert choisi (tout l'horizon), ou des experts validés du pack. */
    @Operation(summary = "First slots")
    @GetMapping("/packs/{id}/first-slots")
    public List<Map<String, Object>> firstSlots(@AuthenticationPrincipal User user, @PathVariable Long id,
                                                @RequestParam(required = false) Long trainerId) {
        return prep.firstSlots(user, id, trainerId);
    }

    /** Retient le premier créneau de la séance 1 avant l'autorisation (10 minutes). */
    @Operation(summary = "Hold first slot")
    @PostMapping("/reservations/{id}/first-slot")
    public Map<String, Object> firstSlot(@AuthenticationPrincipal User user, @PathVariable Long id,
                                         @RequestBody(required = false) Map<String, Object> body) {
        Object rawSlot = body == null ? null : body.get("slotId");
        Long slotId = rawSlot == null || String.valueOf(rawSlot).isBlank() ? null : number(body, "slotId");
        Object rawTrainer = body == null ? null : body.get("trainerId");
        Long trainerId = rawTrainer == null || String.valueOf(rawTrainer).isBlank() ? null : number(body, "trainerId");
        return prep.holdFirstSlot(user, id, slotId, text(body, "startsAt"), trainerId);
    }

    /* ---------------- liste d'attente « me prévenir » ---------------- */

    /** S'inscrit à la liste d'attente d'un pack (et d'un expert, facultatif) quand aucune place n'est libre. */
    @PreAuthorize("hasRole('CANDIDAT')")
    @Operation(summary = "S'inscrire à la liste d'attente")
    @PostMapping("/packs/{packId}/waitlist")
    public Map<String, Object> joinWaitlist(@AuthenticationPrincipal User user, @PathVariable Long packId,
                                            @RequestBody(required = false) Map<String, Object> body) {
        Object raw = body == null ? null : body.get("trainerId");
        Long trainerId = raw == null || String.valueOf(raw).isBlank() ? null : number(body, "trainerId");
        return prep.subscribeWaitlist(user, packId, trainerId);
    }

    @PreAuthorize("hasRole('CANDIDAT')")
    @Operation(summary = "Mes alertes de place")
    @GetMapping("/waitlist")
    public List<Map<String, Object>> waitlist(@AuthenticationPrincipal User user) {
        return prep.listWaitlist(user);
    }

    @PreAuthorize("hasRole('CANDIDAT')")
    @Operation(summary = "Retirer une alerte de place")
    @DeleteMapping("/waitlist/{id}")
    public Map<String, Object> leaveWaitlist(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return prep.unsubscribeWaitlist(user, id);
    }

    /* ---------------- experts publiés et planning (candidat) ---------------- */

    @Operation(summary = "Experts")
    @GetMapping("/experts")
    public List<Map<String, Object>> experts(@AuthenticationPrincipal User user,
                                             @RequestParam(required = false) String domaine,
                                             @RequestParam(required = false) String pack,
                                             @RequestParam(required = false) String sort) {
        return experts.expertsFor(user, domaine, pack, sort);
    }

    /** Liste de référence des domaines d'expertise (filtres et formulaires). */
    @Operation(summary = "Sectors")
    @GetMapping("/sectors")
    public Map<String, String> sectors() {
        return ExpertService.SECTORS;
    }

    @Operation(summary = "Expert")
    @GetMapping("/experts/{id}")
    public Map<String, Object> expert(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return experts.publishedExpert(id, user);
    }

    @Operation(summary = "Photo")
    @GetMapping("/experts/{id}/photo")
    public ResponseEntity<Resource> photo(@AuthenticationPrincipal User user, @PathVariable Long id) {
        ExpertService.FileOut f = experts.photo(id, user);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(f.mediaType()))
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=600")
                .header("X-Content-Type-Options", "nosniff")
                .body(f.resource());
    }

    @Operation(summary = "Planning")
    @GetMapping("/reservations/{id}/planning")
    public Map<String, Object> planning(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return schedule.planning(user, id);
    }

    @Operation(summary = "Add availability")
    @PostMapping("/reservations/{id}/availabilities")
    public Map<String, Object> addAvailability(@AuthenticationPrincipal User user, @PathVariable Long id,
                                               @RequestBody Map<String, Object> body) {
        return schedule.addAvailability(user, id, text(body, "startsAt"), text(body, "endsAt"));
    }

    @Operation(summary = "Delete availability")
    @DeleteMapping("/reservations/{id}/availabilities/{availabilityId}")
    public Map<String, Object> deleteAvailability(@AuthenticationPrincipal User user, @PathVariable Long id,
                                                  @PathVariable Long availabilityId) {
        return schedule.deleteAvailability(user, id, availabilityId);
    }

    @Operation(summary = "Réserver un créneau avec un expert")
    @PostMapping("/reservations/{id}/book")
    public Map<String, Object> book(@AuthenticationPrincipal User user, @PathVariable Long id,
                                    @RequestBody Map<String, Object> body) {
        Long slotId = body == null || body.get("slotId") == null || String.valueOf(body.get("slotId")).isBlank()
                ? null : number(body, "slotId");
        return schedule.book(user, id, slotId, text(body, "startsAt"));
    }

    @Operation(summary = "Release")
    @PostMapping("/reservations/{id}/release")
    public Map<String, Object> release(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return schedule.releaseBooking(user, id);
    }

    /* ---------------- cycle de vie des packs (séances) ---------------- */

    @PreAuthorize("hasRole('CANDIDAT')")
    @Operation(summary = "Dates proposées pour toutes les séances du pack")
    @GetMapping("/reservations/{id}/proposed-dates")
    public Map<String, Object> proposedDates(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return prep.proposedDates(user, id);
    }

    @PreAuthorize("hasRole('CANDIDAT')")
    @Operation(summary = "Choisir toutes les dates du pack avant paiement")
    @PostMapping("/reservations/{id}/schedule")
    public Map<String, Object> scheduleAll(@AuthenticationPrincipal User user, @PathVariable Long id,
                                           @RequestBody Map<String, Object> body) {
        return prep.scheduleAll(user, id, body);
    }

    @PreAuthorize("hasRole('CANDIDAT')")
    @Operation(summary = "Créneaux libres pour reporter une séance")
    @GetMapping("/reservations/{id}/sessions/{sessionNo}/reschedule-slots")
    public Map<String, Object> rescheduleSlots(@AuthenticationPrincipal User user, @PathVariable Long id,
                                               @PathVariable Integer sessionNo) {
        return prep.rescheduleSlots(user, id, sessionNo);
    }

    @PreAuthorize("hasRole('CANDIDAT')")
    @Operation(summary = "Reporter une séance (48 h avant, une seule fois par séance)")
    @PostMapping("/reservations/{id}/sessions/{sessionNo}/reschedule")
    public Map<String, Object> reschedule(@AuthenticationPrincipal User user, @PathVariable Long id,
                                          @PathVariable Integer sessionNo,
                                          @RequestBody Map<String, Object> body) {
        return prep.reschedule(user, id, sessionNo, body);
    }

    @PreAuthorize("hasAnyRole('CANDIDAT','FORMATEUR')")
    @Operation(summary = "Signaler un problème sur une séance")
    @PostMapping("/reservations/{id}/sessions/{sessionNo}/report")
    public Map<String, Object> reportProblem(@AuthenticationPrincipal User user, @PathVariable Long id,
                                             @PathVariable Integer sessionNo,
                                             @RequestBody Map<String, Object> body) {
        return prep.reportProblem(user, id, sessionNo, body);
    }

    @PreAuthorize("hasRole('CANDIDAT')")
    @Operation(summary = "Après annulation par l'expert : nouvelle date ou remboursement")
    @PostMapping("/reservations/{id}/sessions/{sessionNo}/resolve-cancel")
    public Map<String, Object> resolveExpertCancel(@AuthenticationPrincipal User user, @PathVariable Long id,
                                                   @PathVariable Integer sessionNo,
                                                   @RequestBody Map<String, Object> body) {
        return prep.resolveExpertCancel(user, id, sessionNo, body);
    }

    /* ---------------- espace expert ---------------- */

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Mes packs (paiement validé uniquement)")
    @GetMapping("/trainer/packs")
    public Map<String, Object> expertPacks(@AuthenticationPrincipal User user,
                                           @RequestParam(required = false) String month) {
        return prep.expertPacks(user, month);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Marquer terminée une séance précise")
    @PostMapping("/trainer/reservations/{id}/sessions/{sessionNo}/complete")
    public Map<String, Object> completeSessionNo(@AuthenticationPrincipal User user, @PathVariable Long id,
                                                 @PathVariable Integer sessionNo) {
        return prep.completeSession(user, id, sessionNo);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Annuler une séance (pénalité pour l'expert)")
    @PostMapping("/trainer/reservations/{id}/sessions/{sessionNo}/cancel")
    public Map<String, Object> expertCancel(@AuthenticationPrincipal User user, @PathVariable Long id,
                                            @PathVariable Integer sessionNo,
                                            @RequestBody(required = false) Map<String, Object> body) {
        return prep.expertCancel(user, id, sessionNo, body);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Accepter l'engagement de l'expert")
    @PostMapping("/trainer/commitment")
    public Map<String, Object> acceptCommitment(@AuthenticationPrincipal User user) {
        return prep.acceptCommitment(user);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Profil de l'utilisateur connecté")
    @GetMapping("/trainer/me")
    public Map<String, Object> me(@AuthenticationPrincipal User user) {
        return experts.me(user);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Mettre à jour le profil")
    @PatchMapping("/trainer/me")
    public Map<String, Object> updateMe(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        return experts.updateMe(user, body);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Update photo")
    @PostMapping(value = "/trainer/me/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> updatePhoto(@AuthenticationPrincipal User user, @RequestPart("file") MultipartFile file) {
        return experts.updatePhoto(user, file);
    }

    @org.springframework.beans.factory.annotation.Autowired
    private ma.ensat.hirelink.service.ExpertProofService proofs;

    /** Ne renvoie jamais d'identifiants. Liste toujours vide : les comptes de démo ne sont plus exposés par l'API. */
    @Operation(summary = "Demo accounts")
    @GetMapping("/demo-accounts")
    public List<Map<String, Object>> demoAccounts() {
        return List.of();
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "My proofs")
    @GetMapping("/trainer/me/proofs")
    public List<Map<String, Object>> myProofs(@AuthenticationPrincipal User user) {
        return proofs.mine(user);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Add proof")
    @PostMapping(value = "/trainer/me/proofs", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> addProof(@AuthenticationPrincipal User user,
                                        @RequestParam("kind") String kind, @RequestParam("label") String label,
                                        @RequestParam(value = "url", required = false) String url,
                                        @RequestPart(value = "file", required = false) MultipartFile file) {
        return proofs.add(user, kind, label, url, file);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Delete proof")
    @DeleteMapping("/trainer/me/proofs/{proofId}")
    public Map<String, Object> deleteProof(@AuthenticationPrincipal User user, @PathVariable Long proofId) {
        proofs.delete(user, proofId);
        return Map.of("deleted", true);
    }

    @Operation(summary = "Proof file")
    @GetMapping("/proofs/{proofId}/file")
    public ResponseEntity<Resource> proofFile(@AuthenticationPrincipal User user, @PathVariable Long proofId) {
        ExpertService.FileOut f = proofs.file(user, proofId);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(f.mediaType()))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(f.resource());
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Delete photo")
    @DeleteMapping("/trainer/me/photo")
    public Map<String, Object> deletePhoto(@AuthenticationPrincipal User user) {
        return experts.deletePhoto(user);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Trainer reservations")
    @GetMapping("/trainer/reservations")
    public List<Map<String, Object>> trainerReservations(@AuthenticationPrincipal User user,
                                                         @RequestParam(required = false) Long packId) {
        return prep.listTrainerReservations(user, packId);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Marquer une séance comme terminée")
    @PostMapping("/trainer/reservations/{id}/complete")
    public Map<String, Object> complete(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return prep.completeSession(user, id);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Slots")
    @GetMapping("/trainer/slots")
    public List<Map<String, Object>> slots(@AuthenticationPrincipal User user) {
        return schedule.expertSlots(user);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Add slot")
    @PostMapping("/trainer/slots")
    public Map<String, Object> addSlot(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        Object pk = body == null ? null : body.get("packId");
        Long slotPack = pk instanceof Number n ? Long.valueOf(n.longValue())
                : pk instanceof String ps && ps.matches("\\d{1,18}") ? Long.valueOf(ps) : null;
        return schedule.addSlot(user, text(body, "startsAt"), text(body, "endsAt"), slotPack);
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Delete slot")
    @DeleteMapping("/trainer/slots/{slotId}")
    public ResponseEntity<Void> deleteSlot(@AuthenticationPrincipal User user, @PathVariable Long slotId) {
        schedule.deleteSlot(user, slotId);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("hasRole('FORMATEUR')")
    @Operation(summary = "Earnings")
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
