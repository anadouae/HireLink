package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.service.RefusalReasonService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Motifs de refus : catalogue fixe, en lecture seule (liste utilisée par le pipeline recruteur).
 */
@RestController
@RequestMapping("/api/v1/refusal-reasons")
@Tag(name = "Motifs de refus", description = "Catalogue des motifs de refus de candidature.")
public class RefusalReasonController {

    private final RefusalReasonService service;

    public RefusalReasonController(RefusalReasonService service) {
        this.service = service;
    }

    @Operation(summary = "Lister les ressources")
    @GetMapping
    public List<Map<String, Object>> list() {
        return service.listActive();
    }
}
