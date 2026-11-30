package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.CatalogTermService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/catalog-terms")
@PreAuthorize("hasRole('ADMINISTRATEUR')")
public class CatalogTermAdminController {

    private final CatalogTermService catalogTerms;

    public CatalogTermAdminController(CatalogTermService catalogTerms) {
        this.catalogTerms = catalogTerms;
    }

    @GetMapping
    public List<Map<String, Object>> pending() {
        return catalogTerms.pending();
    }

    @PatchMapping("/{id}")
    public Map<String, Object> review(
            @PathVariable Long id,
            @AuthenticationPrincipal User reviewer,
            @RequestBody(required = false) Map<String, String> body
    ) {
        return catalogTerms.review(id, reviewer, body == null ? null : body.get("decision"));
    }
}
