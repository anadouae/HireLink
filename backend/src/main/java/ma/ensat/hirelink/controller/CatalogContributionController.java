package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.CatalogTermService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/catalog/contributions")
public class CatalogContributionController {

    private final CatalogTermService catalogTerms;

    public CatalogContributionController(CatalogTermService catalogTerms) {
        this.catalogTerms = catalogTerms;
    }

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
