package ma.ensat.hirelink.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import ma.ensat.hirelink.model.Application;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.ApplicationRepository;
import ma.ensat.hirelink.service.OfferPipelineService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/** Parcours de candidature vu par le candidat : étapes réelles de l'offre, étapes personnalisées comprises. */
@RestController
@RequestMapping("/api/v1/applications")
@Tag(name = "Pipeline de recrutement", description = "Kanban, étapes et traitement des dossiers.")
public class ApplicationJourneyController {

    private final ApplicationRepository applications;
    private final OfferPipelineService pipeline;

    public ApplicationJourneyController(ApplicationRepository applications, OfferPipelineService pipeline) {
        this.applications = applications;
        this.pipeline = pipeline;
    }

    @Operation(summary = "Parcours de la candidature (vue candidat)")
    @GetMapping("/{id}/journey")
    @Transactional(readOnly = true)
    public Map<String, Object> journey(@AuthenticationPrincipal User user, @PathVariable Long id) {
        if (user == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Connexion requise");
        Application app = applications.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Candidature introuvable"));
        return pipeline.journeyFor(user, app);
    }
}
