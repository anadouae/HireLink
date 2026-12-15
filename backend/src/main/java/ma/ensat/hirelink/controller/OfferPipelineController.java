package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.OfferPipelineService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/offers/{offerId}/pipeline-stages")
@Tag(name = "Pipeline de recrutement", description = "Kanban, étapes et traitement des dossiers.")
public class OfferPipelineController {

    private final OfferPipelineService pipeline;

    public OfferPipelineController(OfferPipelineService pipeline) {
        this.pipeline = pipeline;
    }

    /** label = nom interne ; candidateLabel = intitulé vu par le candidat (facultatif) ; afterStageId : 0 = en tête, null = en fin. */
    public record StageLabelRequest(String label, String candidateLabel, Long afterStageId) {}
    public record ReorderRequest(List<Long> orderedIds) {}

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Lister les ressources")
    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal User user, @PathVariable Long offerId) {
        return pipeline.listForOffer(user, offerId);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Créer une ressource")
    @PostMapping
    public Map<String, Object> create(@AuthenticationPrincipal User user,
                                      @PathVariable Long offerId,
                                      @RequestBody StageLabelRequest body) {
        return pipeline.createCustom(user, offerId, body == null ? null : body.label(),
                body == null ? null : body.candidateLabel(), body == null ? null : body.afterStageId());
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Reorder")
    @PutMapping("/reorder")
    public List<Map<String, Object>> reorder(@AuthenticationPrincipal User user,
                                             @PathVariable Long offerId,
                                             @RequestBody ReorderRequest body) {
        return pipeline.reorder(user, offerId, body == null ? null : body.orderedIds());
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Rename")
    @PutMapping("/{stageId}")
    public Map<String, Object> rename(@AuthenticationPrincipal User user,
                                      @PathVariable Long offerId,
                                      @PathVariable Long stageId,
                                      @RequestBody StageLabelRequest body) {
        return pipeline.rename(user, offerId, stageId, body == null ? null : body.label(),
                body == null ? null : body.candidateLabel());
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Supprimer une ressource")
    @DeleteMapping("/{stageId}")
    public Map<String, Object> delete(@AuthenticationPrincipal User user,
                                      @PathVariable Long offerId,
                                      @PathVariable Long stageId,
                                      @RequestParam(required = false) Long reassignTo) {
        return pipeline.delete(user, offerId, stageId, reassignTo);
    }
}
