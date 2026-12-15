package ma.ensat.hirelink.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Endpoint de santé — valide le démarrage Spring Boot et la connexion MySQL (Séance 1).
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Santé", description = "État de l'application et de la connexion à la base.")
public class HealthController {

    private final DataSource dataSource;

    @Autowired
    public HealthController(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Operation(summary = "État de santé de l'application et de la base")
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("application", "HireLink");
        body.put("status", "UP");
        body.put("timestamp", Instant.now().toString());
        body.put("database", probeDatabase());
        return ResponseEntity.ok(body);
    }

    /** Pas de version, de nom de base ni de message d'erreur : rien d'utile à un attaquant (A05). */
    private Map<String, Object> probeDatabase() {
        Map<String, Object> db = new LinkedHashMap<>();
        try (Connection connection = dataSource.getConnection()) {
            db.put("connected", connection.isValid(2));
        } catch (Exception ex) {
            db.put("connected", false);
        }
        return db;
    }
}
