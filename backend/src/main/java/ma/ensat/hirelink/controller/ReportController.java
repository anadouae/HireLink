package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.ContentReportService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Signalements : côté candidat (expert après réservation payée, offre d'emploi) et file unifiée de l'administration. */
@RestController
@Tag(name = "Signalements", description = "Signalement de contenus ou d'offres.")
public class ReportController {

    private final ContentReportService reports;

    public ReportController(ContentReportService reports) {
        this.reports = reports;
    }

    @Operation(summary = "Reasons")
    @GetMapping("/api/v1/reports/reasons")
    public Map<String, Object> reasons() {
        return reports.reasons();
    }

    @Operation(summary = "Mine")
    @GetMapping("/api/v1/reports/mine")
    public List<Map<String, Object>> mine(@AuthenticationPrincipal User user) {
        return reports.mine(user);
    }

    @Operation(summary = "Eligibility")
    @GetMapping("/api/v1/reports/experts/{trainerId}/eligibility")
    public Map<String, Object> eligibility(@AuthenticationPrincipal User user, @PathVariable Long trainerId) {
        Long res = reports.reportableReservation(user, trainerId);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("eligible", res != null);
        m.put("reservationId", res);
        return m;
    }

    @Operation(summary = "Report expert")
    @PostMapping("/api/v1/reports/reservations/{reservationId}")
    public Map<String, Object> reportExpert(@AuthenticationPrincipal User user, @PathVariable Long reservationId,
                                            @RequestBody Map<String, Object> body) {
        return reports.reportExpert(user, reservationId, body);
    }

    @Operation(summary = "Report offer")
    @PostMapping("/api/v1/reports/offers/{offerKey}")
    public Map<String, Object> reportOffer(@AuthenticationPrincipal User user, @PathVariable String offerKey,
                                           @RequestBody Map<String, Object> body) {
        return reports.reportOffer(user, offerKey, body);
    }

    @PreAuthorize("hasRole('ADMINISTRATEUR')")
    @Operation(summary = "Admin list")
    @GetMapping("/api/v1/admin/reports")
    public List<Map<String, Object>> adminList(@AuthenticationPrincipal User admin,
                                               @RequestParam(required = false) String type,
                                               @RequestParam(required = false) String status) {
        return reports.adminList(admin, type, status);
    }

    @PreAuthorize("hasRole('ADMINISTRATEUR')")
    @Operation(summary = "Admin update")
    @PatchMapping("/api/v1/admin/reports/{id}")
    public Map<String, Object> adminUpdate(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                           @RequestBody Map<String, Object> body) {
        return reports.adminUpdate(admin, id, body);
    }
}
