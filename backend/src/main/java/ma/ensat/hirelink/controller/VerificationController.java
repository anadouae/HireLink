package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.VerificationService;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Espace privé du dossier de vérification professionnelle (recruteur et expert).
 * Le dossier ne remplace pas la vérification d'e-mail : c'est un état distinct.
 */
@PreAuthorize("hasAnyRole('RECRUTEUR','FORMATEUR')")
@RestController
@RequestMapping("/api/v1/verification")
@Tag(name = "Vérification professionnelle", description = "Dossier de vérification du recruteur ou de l'expert.")
public class VerificationController {

    private final VerificationService verification;

    public VerificationController(VerificationService verification) {
        this.verification = verification;
    }

    @Operation(summary = "Mon dossier de vérification")
    @GetMapping("/me")
    public Map<String, Object> me(@AuthenticationPrincipal User user) {
        return verification.myOverview(user);
    }

    @Operation(summary = "Soumettre mon dossier")
    @PostMapping("/me/submit")
    public Map<String, Object> submit(@AuthenticationPrincipal User user) {
        return verification.submit(user);
    }

    @Operation(summary = "Ajouter un justificatif (ou une nouvelle version via « replaces »)")
    @PostMapping(value = "/me/evidence", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> addEvidence(@AuthenticationPrincipal User user,
                                           @RequestParam String kind,
                                           @RequestParam String label,
                                           @RequestParam(required = false) String purpose,
                                           @RequestParam(required = false) String scope,
                                           @RequestParam(required = false) String specialtyCode,
                                           @RequestParam(required = false) String url,
                                           @RequestParam(required = false) Long replaces,
                                           @RequestPart(value = "file", required = false) MultipartFile file) {
        return verification.addEvidence(user, kind, label, purpose, scope, specialtyCode, url, file, replaces);
    }

    @Operation(summary = "Supprimer un justificatif non validé")
    @DeleteMapping("/me/evidence/{id}")
    public Map<String, Object> deleteEvidence(@AuthenticationPrincipal User user, @PathVariable Long id) {
        verification.deleteEvidence(user, id);
        return Map.of("deleted", true);
    }

    @Operation(summary = "Lire un justificatif (propriétaire ou administration)")
    @GetMapping("/evidence/{id}/file")
    public ResponseEntity<Resource> file(@AuthenticationPrincipal User user, @PathVariable Long id) {
        VerificationService.FileOut f = verification.evidenceFile(user, id);
        ContentDisposition disposition = ContentDisposition.inline()
                .filename(f.fileName() == null ? "justificatif" : f.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(f.mediaType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(f.resource());
    }

    @Operation(summary = "Demander la vérification d'une spécialité")
    @PostMapping("/me/specialties")
    public Map<String, Object> requestSpecialty(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        Object code = body.get("code");
        Object note = body.get("note");
        return verification.requestSpecialty(user, code == null ? null : String.valueOf(code),
                note == null ? null : String.valueOf(note));
    }

    @Operation(summary = "Retirer une spécialité non approuvée")
    @DeleteMapping("/me/specialties/{id}")
    public Map<String, Object> removeSpecialty(@AuthenticationPrincipal User user, @PathVariable Long id) {
        verification.removeSpecialty(user, id);
        return Map.of("deleted", true);
    }
}
