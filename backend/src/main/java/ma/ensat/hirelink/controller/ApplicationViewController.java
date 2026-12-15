package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.ApplicationViewService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** « Qui a vu mes candidatures » : le recruteur signale l'ouverture d'un dossier, le candidat abonné la consulte. */
@RestController
@RequestMapping("/api/v1/applications")
@Tag(name = "Vues des candidatures", description = "Qui a consulté une candidature.")
public class ApplicationViewController {

    private final ApplicationViewService service;

    public ApplicationViewController(ApplicationViewService service) {
        this.service = service;
    }

    @PreAuthorize("hasAnyRole('RECRUTEUR','ADMINISTRATEUR')")
    @Operation(summary = "Opened")
    @PostMapping("/{id}/opened")
    public Map<String, Object> opened(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return service.recordOpen(user, id);
    }

    @PreAuthorize("hasRole('CANDIDAT')")
    @Operation(summary = "Views")
    @GetMapping("/{id}/views")
    public Map<String, Object> views(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return service.viewsFor(user, id);
    }
}
