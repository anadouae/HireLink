package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.JobAlertSubscription;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.JobAlertSubscriptionRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/job-alerts")
@Tag(name = "Alertes emploi", description = "Alertes de nouvelles offres pour les candidats.")
public class JobAlertController {
    private final JobAlertSubscriptionRepository repository;

    public JobAlertController(JobAlertSubscriptionRepository repository) {
        this.repository = repository;
    }

    @Operation(summary = "Lister les ressources")
    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal User user) {
        candidateOnly(user);
        return repository.findByUserIdAndActiveTrueOrderByUpdatedAtDesc(user.getId()).stream()
                .map(this::row).toList();
    }

    @Operation(summary = "Créer une ressource")
    @PostMapping
    public Map<String, Object> create(@AuthenticationPrincipal User user,
                                      @RequestBody Map<String, Object> body) {
        candidateOnly(user);
        String keywords = text(body, "keywords", 240);
        String location = text(body, "location", 160);
        String country = text(body, "countryCode", 8);
        String contract = text(body, "contractType", 60);
        if ((keywords == null || keywords.isBlank()) && (location == null || location.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Ajoutez au moins un mot-clé ou une ville.");
        }
        if (body != null && Boolean.TRUE.equals(body.get("emailEnabled"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Les alertes d’offres sont actuellement envoyées dans HireLink, pas par e-mail.");
        }
        JobAlertSubscription alert = new JobAlertSubscription();
        alert.setUserId(user.getId());
        alert.setKeywords(keywords);
        alert.setLocation(location);
        alert.setCountryCode(country);
        alert.setContractType(contract);
        alert.setRemoteOnly(Boolean.TRUE.equals(body.get("remoteOnly")));
        alert.setEmailEnabled(false);
        return row(repository.save(alert));
    }

    @Operation(summary = "Supprimer une ressource")
    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@AuthenticationPrincipal User user, @PathVariable Long id) {
        candidateOnly(user);
        JobAlertSubscription alert = repository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Alerte introuvable."));
        alert.setActive(false);
        repository.save(alert);
        return Map.of("status", "DELETED", "id", id);
    }

    private void candidateOnly(User user) {
        if (user == null || user.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats.");
        }
    }

    private Map<String, Object> row(JobAlertSubscription alert) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", alert.getId());
        out.put("keywords", alert.getKeywords());
        out.put("location", alert.getLocation());
        out.put("countryCode", alert.getCountryCode());
        out.put("contractType", alert.getContractType());
        out.put("remoteOnly", alert.isRemoteOnly());
        out.put("emailEnabled", alert.isEmailEnabled());
        out.put("active", alert.isActive());
        out.put("createdAt", alert.getCreatedAt());
        out.put("updatedAt", alert.getUpdatedAt());
        out.put("lastSentAt", alert.getLastSentAt());
        return out;
    }

    private static String text(Map<String, Object> body, String key, int max) {
        Object value = body == null ? null : body.get(key);
        if (!(value instanceof String raw) || raw.isBlank()) return null;
        String clean = raw.trim();
        if (clean.length() > max) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Champ trop long : " + key);
        return clean;
    }
}
