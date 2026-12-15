package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.CatalogTermService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/catalog/contributions")
@Tag(name = "Catalogue — contributions", description = "Propositions d'enrichissement du catalogue.")
public class CatalogContributionController {

    private final CatalogTermService catalogTerms;

    public CatalogContributionController(CatalogTermService catalogTerms) {
        this.catalogTerms = catalogTerms;
    }

    @Operation(summary = "Submit")
    @PostMapping
    public Map<String, Object> submit(
            @AuthenticationPrincipal User user,
            @RequestBody(required = false) Map<String, String> body
    ) {
        return catalogTerms.submit(user,
                body == null ? null : body.get("kind"),
                body == null ? null : body.get("label"));
    }
}
