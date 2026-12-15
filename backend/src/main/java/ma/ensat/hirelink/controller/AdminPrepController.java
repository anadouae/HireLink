package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.ExpertRatingService;
import ma.ensat.hirelink.service.ExpertService;
import ma.ensat.hirelink.service.PrepEarningService;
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
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Administration : experts partenaires (vérification des inscrits, anciennes candidatures, packs, liens d'accès),
 * packs (prix et part de l'expert), notifications, avis et gains.
 */
@PreAuthorize("hasRole('ADMINISTRATEUR')")
@RestController
@RequestMapping("/api/v1/admin/prep")
@Tag(name = "Admin — experts et packs", description = "Validation des experts, packs d'accompagnement et abonnés Pro.")
public class AdminPrepController {

    private final PrepService prep;
    private final ExpertService experts;
    private final PrepEarningService earnings;
    private final ExpertRatingService ratings;

    public AdminPrepController(PrepService prep, ExpertService experts, PrepEarningService earnings,
                               ExpertRatingService ratings) {
        this.prep = prep;
        this.experts = experts;
        this.earnings = earnings;
        this.ratings = ratings;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private ma.ensat.hirelink.service.ExpertProofService proofs;

    /** Justificatifs d'un expert (diplômes, certifications, références, portfolio) avant validation. */
    @Operation(summary = "Trainer proofs")
    @GetMapping("/trainers/{id}/proofs")
    public List<Map<String, Object>> trainerProofs(@AuthenticationPrincipal User admin, @PathVariable Long id) {
        return proofs.forAdmin(admin, id);
    }

    /**
     * Vérification d'un expert inscrit : {@code approve} vrai pour valider, faux pour refuser.
     * Pour valider, {@code checks} doit contenir identity, qualification et experience à vrai.
     */
    @Operation(summary = "Verify")
    @PostMapping("/trainers/{id}/verify")
    public Map<String, Object> verify(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                      @RequestBody(required = false) Map<String, Object> body) {
        boolean approve = body != null && Boolean.parseBoolean(String.valueOf(body.get("approve")));
        Object raw = body == null ? null : body.get("checks");
        @SuppressWarnings("unchecked")
        Map<String, Object> checks = raw instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        return experts.verify(admin, id, approve, note(body), checks);
    }

    /** Notification de l'équipe à un expert, ou à tous les experts actifs sans {@code trainerId}. */
    @Operation(summary = "Notify experts")
    @PostMapping("/notify")
    public Map<String, Object> notifyExperts(@AuthenticationPrincipal User admin, @RequestBody Map<String, Object> body) {
        Object raw = body.get("trainerId");
        Long trainerId = raw == null || String.valueOf(raw).isBlank() ? null
                : raw instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(raw).trim());
        return experts.notifyExperts(admin, trainerId,
                body.get("title") == null ? null : String.valueOf(body.get("title")),
                body.get("body") == null ? null : String.valueOf(body.get("body")));
    }

    @Operation(summary = "Ratings")
    @GetMapping("/ratings")
    public List<Map<String, Object>> ratings() {
        return ratings.listAdmin();
    }

    @Operation(summary = "Rating")
    @PatchMapping("/ratings/{id}")
    public Map<String, Object> rating(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                      @RequestBody Map<String, Object> body) {
        return ratings.setHidden(admin, id, Boolean.parseBoolean(String.valueOf(body.get("hidden"))));
    }

    @Operation(summary = "Applications")
    @GetMapping("/expert-applications")
    public List<Map<String, Object>> applications(@RequestParam(required = false) String status) {
        return experts.listApplications(status);
    }

    @Operation(summary = "Approve")
    @PostMapping("/expert-applications/{id}/approve")
    public Map<String, Object> approve(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                       @RequestBody(required = false) Map<String, Object> body) {
        return experts.approve(admin, id, note(body));
    }

    @Operation(summary = "Reject")
    @PostMapping("/expert-applications/{id}/reject")
    public Map<String, Object> reject(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                      @RequestBody(required = false) Map<String, Object> body) {
        return experts.reject(admin, id, note(body));
    }

    @Operation(summary = "Proof")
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

    @Operation(summary = "Trainer packs")
    @PutMapping("/trainers/{id}/packs")
    public Map<String, Object> trainerPacks(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                            @RequestBody Map<String, Object> body) {
        Object raw = body == null ? null : body.get("packIds");
        List<Long> ids = raw instanceof List<?> l
                ? l.stream().map(v -> v instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(v))).toList()
                : List.of();
        return experts.setPacks(admin, id, ids);
    }

    @Operation(summary = "Invite")
    @PostMapping("/trainers/{id}/invite")
    public Map<String, Object> invite(@AuthenticationPrincipal User admin, @PathVariable Long id) {
        return experts.issueInvite(admin, id);
    }

    @Operation(summary = "Earnings")
    @GetMapping("/earnings")
    public List<Map<String, Object>> earnings() {
        return earnings.listAdmin();
    }

    @Operation(summary = "Mark paid")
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

    @Operation(summary = "Trainers")
    @GetMapping("/trainers")
    public List<Map<String, Object>> trainers(@RequestParam(defaultValue = "false") boolean activeOnly) {
        return prep.listTrainers(activeOnly);
    }

    @Operation(summary = "Create trainer")
    @PostMapping("/trainers")
    public Map<String, Object> createTrainer(@AuthenticationPrincipal User admin, @RequestBody Map<String, Object> body) {
        return prep.upsertTrainer(admin, null, body);
    }

    @Operation(summary = "Update trainer")
    @PatchMapping("/trainers/{id}")
    public Map<String, Object> updateTrainer(@AuthenticationPrincipal User admin,
                                             @PathVariable Long id,
                                             @RequestBody Map<String, Object> body) {
        return prep.upsertTrainer(admin, id, body);
    }

    @Operation(summary = "Packs")
    @GetMapping("/packs")
    public List<Map<String, Object>> packs() {
        return prep.listAllPacksAdmin();
    }

    @Operation(summary = "Create pack")
    @PostMapping("/packs")
    public Map<String, Object> createPack(@AuthenticationPrincipal User admin, @RequestBody Map<String, Object> body) {
        return prep.upsertPack(admin, null, body);
    }

    @Operation(summary = "Update pack")
    @PatchMapping("/packs/{id}")
    public Map<String, Object> updatePack(@AuthenticationPrincipal User admin,
                                          @PathVariable Long id,
                                          @RequestBody Map<String, Object> body) {
        return prep.upsertPack(admin, id, body);
    }

    @Operation(summary = "Réglages du cycle de vie des packs")
    @GetMapping("/settings")
    public Map<String, Object> lifecycleSettings(@AuthenticationPrincipal User admin) {
        return prep.lifecycleSettings(admin);
    }

    @Operation(summary = "Modifier les réglages du cycle de vie des packs")
    @PatchMapping("/settings")
    public Map<String, Object> updateLifecycleSettings(@AuthenticationPrincipal User admin,
                                                       @RequestBody Map<String, Object> body) {
        return prep.updateLifecycleSettings(admin, body);
    }

    @Operation(summary = "Lancer le traitement automatique (validation 24 h, expiration)")
    @PostMapping("/lifecycle/run")
    public Map<String, Object> runLifecycle(@AuthenticationPrincipal User admin) {
        return prep.runLifecycle(admin);
    }
}
