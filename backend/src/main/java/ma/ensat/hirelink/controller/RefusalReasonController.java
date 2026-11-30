package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.service.RefusalReasonService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Motifs de refus : catalogue fixe, en lecture seule (liste utilisée par le pipeline recruteur).
 */
@RestController
@RequestMapping("/api/v1/refusal-reasons")
public class RefusalReasonController {

    private final RefusalReasonService service;

    public RefusalReasonController(RefusalReasonService service) {
        this.service = service;
    }

    @GetMapping
    public List<Map<String, Object>> list() {
        return service.listActive();
    }
}
