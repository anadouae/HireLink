package ma.ensat.hirelink.controller;

import jakarta.validation.Valid;
import ma.ensat.hirelink.dto.ApiDtos;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.ApplicationService;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/applications")
@Tag(name = "Candidatures", description = "Dépôt, suivi et traitement des candidatures.")
public class ApplicationController {

    private final ApplicationService applicationService;

    public ApplicationController(ApplicationService applicationService) {
        this.applicationService = applicationService;
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('CANDIDAT')")
    @Operation(summary = "Apply")
    @PostMapping
    public ApiDtos.ApplicationResponse apply(
            @AuthenticationPrincipal User user,
            @Valid @RequestBody ApiDtos.ApplyRequest body
    ) {
        return applicationService.apply(user, body);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('CANDIDAT')")
    @Operation(summary = "Mine")
    @GetMapping("/mine")
    public List<ApiDtos.ApplicationResponse> mine(@AuthenticationPrincipal User user) {
        return applicationService.mineAsCandidate(user);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Pipeline")
    @GetMapping("/pipeline")
    public List<ApiDtos.ApplicationResponse> pipeline(@AuthenticationPrincipal User user) {
        return applicationService.pipelineForRecruiter(user);
    }

    /**
     * Pipeline paginé côté serveur (vue liste) : page, size (1..100), offerId, status (active | all | statut),
     * minScore (Pro : 80 / 60 / 40 ; 0 = toutes), q, sort (recent | match | name). Ordre stable, total filtré.
     */
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Pipeline paginé")
    @GetMapping("/pipeline/page")
    public ApplicationService.PipelinePage pipelinePage(
            @AuthenticationPrincipal User user,
            @RequestParam(required = false) Long offerId,
            @RequestParam(required = false, defaultValue = "active") String status,
            @RequestParam(required = false, defaultValue = "0") Integer minScore,
            @RequestParam(required = false) String q,
            @RequestParam(required = false, defaultValue = "recent") String sort,
            @RequestParam(required = false, defaultValue = "0") int page,
            @RequestParam(required = false, defaultValue = "25") int size) {
        return applicationService.pipelinePage(user, offerId, status, minScore, q, sort, page, size);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Pace")
    @GetMapping("/pace")
    public ApiDtos.PaceSignal pace(@AuthenticationPrincipal User user) {
        return applicationService.paceForRecruiter(user);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "By offer")
    @GetMapping("/by-offer/{offerId}")
    public List<ApiDtos.ApplicationResponse> byOffer(
            @AuthenticationPrincipal User user,
            @PathVariable Long offerId
    ) {
        return applicationService.forOffer(user, offerId);
    }

    @Operation(summary = "Advance")
    @PatchMapping("/{id}/status")
    public ApiDtos.ApplicationResponse advance(
            @AuthenticationPrincipal User user,
            @PathVariable Long id,
            @Valid @RequestBody ApiDtos.AdvanceRequest body
    ) {
        return applicationService.advance(user, id, body);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Reschedule interview")
    @PutMapping("/{id}/interview")
    public java.util.Map<String, Object> rescheduleInterview(
            @AuthenticationPrincipal User user,
            @PathVariable Long id,
            @Valid @RequestBody ApiDtos.InterviewRequest body
    ) {
        return applicationService.rescheduleInterview(user, id, body);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Cancel interview")
    @PostMapping("/{id}/interview/cancel")
    public java.util.Map<String, Object> cancelInterview(
            @AuthenticationPrincipal User user,
            @PathVariable Long id,
            @Valid @RequestBody ApiDtos.CancelInterviewRequest body
    ) {
        return applicationService.cancelInterview(user, id, body.reason());
    }

    @Operation(summary = "Interview calendar")
    @GetMapping("/{id}/interview.ics")
    public ResponseEntity<byte[]> interviewCalendar(@AuthenticationPrincipal User user, @PathVariable Long id) {
        ApplicationService.CalendarFile file = applicationService.interviewCalendar(user, id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.filename() + "\"")
                .contentType(MediaType.parseMediaType("text/calendar; charset=UTF-8"))
                .body(file.content());
    }

    public record AssignHmRequest(Long hmUserId) {}

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Assign hm")
    @PatchMapping("/{id}/assign-hm")
    public ApiDtos.ApplicationResponse assignHm(
            @AuthenticationPrincipal User user,
            @PathVariable Long id,
            @jakarta.validation.Valid @RequestBody AssignHmRequest body
    ) {
        return applicationService.assignHm(user, id, body.hmUserId());
    }

    /** Le candidat joint un fichier CV à sa candidature (choix « Nouveau CV » de l'assistant). */
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('CANDIDAT')")
    @Operation(summary = "Attach cv")
    @PostMapping(value = "/{id}/cv", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiDtos.ApplicationResponse attachCv(
            @AuthenticationPrincipal User user,
            @PathVariable Long id,
            @RequestPart("file") MultipartFile file,
            @RequestParam(value = "sections", required = false) String sections
    ) {
        return applicationService.attachCv(user, id, file, sections);
    }

    /** CV joint : le candidat lui-même ou l'équipe de l'organisation qui a publié l'offre. */
    @Operation(summary = "Download cv")
    @GetMapping("/{id}/cv")
    public ResponseEntity<Resource> downloadCv(@AuthenticationPrincipal User user, @PathVariable Long id) {
        ApplicationService.CvFile cv = applicationService.loadApplicationCv(user, id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + cv.filename().replaceAll("[^\\p{L}\\p{N}._ -]", "_") + "\"")
                .contentType(MediaType.parseMediaType(cv.mediaType()))
                .body(cv.resource());
    }
}
