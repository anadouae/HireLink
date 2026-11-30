package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.OfferPipelineService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/offers/{offerId}/pipeline-stages")
public class OfferPipelineController {

    private final OfferPipelineService pipeline;

    public OfferPipelineController(OfferPipelineService pipeline) {
        this.pipeline = pipeline;
    }

    public record StageLabelRequest(@jakarta.validation.constraints.Size(max = 80) String label) {}
    public record ReorderRequest(List<Long> orderedIds) {}

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal User user, @PathVariable Long offerId) {
        return pipeline.listForOffer(user, offerId);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @PostMapping
    public Map<String, Object> create(@AuthenticationPrincipal User user,
                                      @PathVariable Long offerId,
                                      @RequestBody StageLabelRequest body) {
        return pipeline.createCustom(user, offerId, body == null ? null : body.label());
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @PutMapping("/reorder")
    public List<Map<String, Object>> reorder(@AuthenticationPrincipal User user,
                                             @PathVariable Long offerId,
                                             @RequestBody ReorderRequest body) {
        return pipeline.reorder(user, offerId, body == null ? null : body.orderedIds());
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @PutMapping("/{stageId}")
    public Map<String, Object> rename(@AuthenticationPrincipal User user,
                                      @PathVariable Long offerId,
                                      @PathVariable Long stageId,
                                      @RequestBody StageLabelRequest body) {
        return pipeline.rename(user, offerId, stageId, body == null ? null : body.label());
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @DeleteMapping("/{stageId}")
    public Map<String, Object> delete(@AuthenticationPrincipal User user,
                                      @PathVariable Long offerId,
                                      @PathVariable Long stageId,
                                      @RequestParam(required = false) Long reassignTo) {
        return pipeline.delete(user, offerId, stageId, reassignTo);
    }
}
