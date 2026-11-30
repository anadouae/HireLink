package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.ExpertRatingService;
import ma.ensat.hirelink.service.ExpertService;
import ma.ensat.hirelink.service.PrepEarningService;
import ma.ensat.hirelink.service.PrepScheduleService;
import ma.ensat.hirelink.service.PrepService;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Administration : experts partenaires (vérification des inscrits, anciennes candidatures, packs, liens d'accès),
 * packs (prix et part de l'expert), réservations, messagerie, notifications, avis et gains.
 */
@PreAuthorize("hasRole('ADMINISTRATEUR')")
@RestController
@RequestMapping("/api/v1/admin/prep")
public class AdminPrepController {

    private final PrepService prep;
    private final ExpertService experts;
    private final PrepEarningService earnings;
    private final PrepScheduleService schedule;
    private final ExpertRatingService ratings;

    public AdminPrepController(PrepService prep, ExpertService experts, PrepEarningService earnings,
                               PrepScheduleService schedule, ExpertRatingService ratings) {
        this.prep = prep;
        this.experts = experts;
        this.earnings = earnings;
        this.schedule = schedule;
        this.ratings = ratings;
    }

    /** Vérification d'un expert inscrit : {@code approve} vrai pour valider, faux pour refuser. */
    @PostMapping("/trainers/{id}/verify")
    public Map<String, Object> verify(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                      @RequestBody(required = false) Map<String, Object> body) {
        boolean approve = body != null && Boolean.parseBoolean(String.valueOf(body.get("approve")));
        return experts.verify(admin, id, approve, note(body));
    }

    /** Notification de l'équipe à un expert, ou à tous les experts actifs sans {@code trainerId}. */
    @PostMapping("/notify")
    public Map<String, Object> notifyExperts(@AuthenticationPrincipal User admin, @RequestBody Map<String, Object> body) {
        Object raw = body.get("trainerId");
        Long trainerId = raw == null || String.valueOf(raw).isBlank() ? null
                : raw instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(raw).trim());
        return experts.notifyExperts(admin, trainerId,
                body.get("title") == null ? null : String.valueOf(body.get("title")),
                body.get("body") == null ? null : String.valueOf(body.get("body")));
    }

    @GetMapping("/reservations/{id}/messages")
    public Map<String, Object> messages(@AuthenticationPrincipal User admin, @PathVariable Long id) {
        return schedule.threadForAdmin(admin, id);
    }

    @GetMapping("/ratings")
    public List<Map<String, Object>> ratings() {
        return ratings.listAdmin();
    }

    @PatchMapping("/ratings/{id}")
    public Map<String, Object> rating(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                      @RequestBody Map<String, Object> body) {
        return ratings.setHidden(admin, id, Boolean.parseBoolean(String.valueOf(body.get("hidden"))));
    }

    @GetMapping("/expert-applications")
    public List<Map<String, Object>> applications(@RequestParam(required = false) String status) {
        return experts.listApplications(status);
    }

    @PostMapping("/expert-applications/{id}/approve")
    public Map<String, Object> approve(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                       @RequestBody(required = false) Map<String, Object> body) {
        return experts.approve(admin, id, note(body));
    }

    @PostMapping("/expert-applications/{id}/reject")
    public Map<String, Object> reject(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                      @RequestBody(required = false) Map<String, Object> body) {
        return experts.reject(admin, id, note(body));
    }

    @GetMapping("/expert-applications/{id}/proof")
    public ResponseEntity<Resource> proof(@PathVariable Long id) {
        ExpertService.FileOut f = experts.proof(id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(f.mediaType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(f.fileName(), StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(f.resource());
    }

    @PutMapping("/trainers/{id}/packs")
    public Map<String, Object> trainerPacks(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                            @RequestBody Map<String, Object> body) {
        Object raw = body == null ? null : body.get("packIds");
        List<Long> ids = raw instanceof List<?> l
                ? l.stream().map(v -> v instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(v))).toList()
                : List.of();
        return experts.setPacks(admin, id, ids);
    }

    @PostMapping("/trainers/{id}/invite")
    public Map<String, Object> invite(@AuthenticationPrincipal User admin, @PathVariable Long id) {
        return experts.issueInvite(admin, id);
    }

    @GetMapping("/earnings")
    public List<Map<String, Object>> earnings() {
        return earnings.listAdmin();
    }

    @PostMapping("/earnings/{id}/paid")
    public Map<String, Object> markPaid(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                        @RequestBody(required = false) Map<String, Object> body) {
        Object ref = body == null ? null : body.get("reference");
        return earnings.markPaid(admin, id, ref == null ? null : String.valueOf(ref));
    }

    private static String note(Map<String, Object> body) {
        Object n = body == null ? null : body.get("note");
        return n == null ? null : String.valueOf(n);
    }

    @GetMapping("/trainers")
    public List<Map<String, Object>> trainers(@RequestParam(defaultValue = "false") boolean activeOnly) {
        return prep.listTrainers(activeOnly);
    }

    @PostMapping("/trainers")
    public Map<String, Object> createTrainer(@AuthenticationPrincipal User admin, @RequestBody Map<String, Object> body) {
        return prep.upsertTrainer(admin, null, body);
    }

    @PatchMapping("/trainers/{id}")
    public Map<String, Object> updateTrainer(@AuthenticationPrincipal User admin,
                                             @PathVariable Long id,
                                             @RequestBody Map<String, Object> body) {
        return prep.upsertTrainer(admin, id, body);
    }

    @GetMapping("/packs/dashboard")
    public Map<String, Object> packDashboard(@AuthenticationPrincipal User admin,
                                             @RequestParam(required = false) Long packId) {
        return prep.packDashboard(admin, packId);
    }

    @GetMapping("/packs")
    public List<Map<String, Object>> packs() {
        return prep.listAllPacksAdmin();
    }

    @PostMapping("/packs")
    public Map<String, Object> createPack(@AuthenticationPrincipal User admin, @RequestBody Map<String, Object> body) {
        return prep.upsertPack(admin, null, body);
    }

    @PatchMapping("/packs/{id}")
    public Map<String, Object> updatePack(@AuthenticationPrincipal User admin,
                                          @PathVariable Long id,
                                          @RequestBody Map<String, Object> body) {
        return prep.upsertPack(admin, id, body);
    }

    @GetMapping("/reservations")
    public List<Map<String, Object>> reservations(@AuthenticationPrincipal User admin,
                                                  @RequestParam(required = false) String status) {
        return prep.listReservationsAdmin(admin, status);
    }

    @PostMapping("/reservations/{id}/assign")
    public Map<String, Object> assign(@AuthenticationPrincipal User admin,
                                      @PathVariable Long id,
                                      @RequestBody Map<String, Object> body) {
        Long trainerId = body.get("trainerId") instanceof Number n ? n.longValue()
                : Long.parseLong(String.valueOf(body.get("trainerId")));
        return prep.assignTrainer(admin, id, trainerId);
    }

    @PatchMapping("/reservations/{id}/status")
    public Map<String, Object> status(@AuthenticationPrincipal User admin,
                                      @PathVariable Long id,
                                      @RequestBody Map<String, Object> body) {
        String st = body.get("status") == null ? null : String.valueOf(body.get("status"));
        String note = body.get("adminNote") == null ? null : String.valueOf(body.get("adminNote"));
        return prep.setReservationStatus(admin, id, st, note);
    }
}
