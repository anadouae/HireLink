package ma.ensat.hirelink.controller;

import jakarta.validation.Valid;
import ma.ensat.hirelink.dto.ApiDtos;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.JobOfferService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/offers")
@Tag(name = "Offres d'emploi", description = "Création, publication, mise en avant et consultation des offres.")
public class JobOfferController {

    private final JobOfferService jobOfferService;

    public JobOfferController(JobOfferService jobOfferService) {
        this.jobOfferService = jobOfferService;
    }

    @Operation(summary = "List public")
    @GetMapping("/public")
    public List<ApiDtos.JobOfferResponse> listPublic(@AuthenticationPrincipal User user) {
        return jobOfferService.listPublic(user);
    }

    /** Vitrine paginée côté serveur (page, size 1..50) : {page, size, totalElements, totalPages, items}. */
    @Operation(summary = "List public (paginée)")
    @GetMapping("/public/page")
    public Map<String, Object> listPublicPage(@AuthenticationPrincipal User user,
                                              @RequestParam(required = false, defaultValue = "0") int page,
                                              @RequestParam(required = false, defaultValue = "20") int size) {
        return jobOfferService.listPublicPage(user, page, size);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Mine")
    @GetMapping("/mine")
    public List<ApiDtos.JobOfferResponse> mine(@AuthenticationPrincipal User user,
                                               @RequestParam(required = false) Long departmentId) {
        return jobOfferService.listMine(user, departmentId);
    }

    @Operation(summary = "Consulter une ressource")
    @GetMapping("/{id}")
    public ApiDtos.JobOfferResponse get(@PathVariable Long id, @AuthenticationPrincipal User user) {
        return jobOfferService.get(id, user);
    }

    /** Compteur de vues : appelé quand un candidat ouvre la fiche de l'offre. */
    @Operation(summary = "Enregistrer une vue sur une offre")
    @PostMapping("/{id}/view")
    public java.util.Map<String, Object> view(@PathVariable Long id, @AuthenticationPrincipal User user) {
        return java.util.Map.of("viewCount", jobOfferService.recordView(id, user));
    }

    @org.springframework.beans.factory.annotation.Autowired
    private ma.ensat.hirelink.service.SponsoredVisibilityService sponsored;

    /** HireLink Pro : stock de vues sponsorisées du mois. */
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Consulter le stock de vues sponsorisées")
    @GetMapping("/sponsored/stock")
    public java.util.Map<String, Object> sponsoredStock(@AuthenticationPrincipal User user) {
        return sponsored.stock(user);
    }

    /** HireLink Pro : interrupteur « mis en avant » d'une offre ({"on": true|false}). */
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Activer ou désactiver la mise en avant d'une offre")
    @PatchMapping("/{id}/boost")
    public java.util.Map<String, Object> boost(@PathVariable Long id, @AuthenticationPrincipal User user,
                                               @RequestBody java.util.Map<String, Object> body) {
        boolean on = body != null && Boolean.parseBoolean(String.valueOf(body.get("on")));
        return sponsored.setBoost(user, id, on);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Créer une ressource")
    @PostMapping
    public ApiDtos.JobOfferResponse create(
            @AuthenticationPrincipal User user,
            @Valid @RequestBody ApiDtos.JobOfferRequest body
    ) {
        return jobOfferService.create(user, body);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Mettre à jour une ressource")
    @PutMapping("/{id}")
    public ApiDtos.JobOfferResponse update(
            @AuthenticationPrincipal User user,
            @PathVariable Long id,
            @Valid @RequestBody ApiDtos.JobOfferRequest body
    ) {
        return jobOfferService.update(user, id, body);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Supprimer une ressource")
    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@AuthenticationPrincipal User user, @PathVariable Long id) {
        jobOfferService.delete(user, id);
        return Map.of("status", "DELETED", "id", id);
    }

    /** Cycle de vie : chaque action a son verbe, aucun ne passe par la réécriture complète de l'offre. */
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Publier une offre")
    @PostMapping("/{id}/publish")
    public ApiDtos.JobOfferResponse publish(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return jobOfferService.publish(user, id);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Dépublier une offre")
    @PostMapping("/{id}/unpublish")
    public ApiDtos.JobOfferResponse unpublish(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return jobOfferService.unpublish(user, id);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Clôturer une offre")
    @PostMapping("/{id}/close")
    public ApiDtos.JobOfferResponse close(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return jobOfferService.close(user, id);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Rouvrir une offre")
    @PostMapping("/{id}/reopen")
    public ApiDtos.JobOfferResponse reopen(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return jobOfferService.reopen(user, id);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Archiver une offre")
    @PostMapping("/{id}/archive")
    public ApiDtos.JobOfferResponse archive(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return jobOfferService.archive(user, id);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Désarchiver une offre")
    @PostMapping("/{id}/unarchive")
    public ApiDtos.JobOfferResponse unarchive(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return jobOfferService.unarchive(user, id);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Dupliquer une offre")
    @PostMapping("/{id}/duplicate")
    public ApiDtos.JobOfferResponse duplicate(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return jobOfferService.duplicate(user, id);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Prolonger une offre")
    @PostMapping("/{id}/extend")
    public ApiDtos.JobOfferResponse extend(@AuthenticationPrincipal User user, @PathVariable Long id,
                                           @RequestBody Map<String, Integer> body) {
        return jobOfferService.extendDeadline(user, id, body.get("days"));
    }
}
