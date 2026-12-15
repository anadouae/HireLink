package ma.ensat.hirelink.service;

import ma.ensat.hirelink.config.PlanSettings;
import ma.ensat.hirelink.model.Application;
import ma.ensat.hirelink.model.ApplicationView;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.ApplicationRepository;
import ma.ensat.hirelink.repository.ApplicationViewRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Abonnement candidat — « Qui a vu mes candidatures » : chaque ouverture d'un dossier par un recruteur est
 * enregistrée (qui, quand) ; le candidat abonné voit la liste. Aucun effet sur le tri ni sur le statut.
 * openedAt = première ouverture (firstOpenedAt), calculée depuis ce journal : la table applications n'est pas modifiée.
 */
@Service
public class ApplicationViewService {

    private final ApplicationRepository applications;
    private final ApplicationViewRepository views;
    private final OrganizationService organizations;
    private final NotificationService notifications;

    public ApplicationViewService(ApplicationRepository applications, ApplicationViewRepository views,
                                  OrganizationService organizations, NotificationService notifications) {
        this.applications = applications;
        this.views = views;
        this.organizations = organizations;
        this.notifications = notifications;
    }

    /** Appelé quand un recruteur ouvre le dossier. Les ouvertures par l'administration ne sont pas montrées. */
    @Transactional
    public Map<String, Object> recordOpen(User viewer, Long applicationId) {
        if (viewer == null || viewer.getRole() == Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux recruteurs");
        }
        Application app = applications.findById(applicationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Candidature introuvable"));
        Map<String, Object> out = new LinkedHashMap<>();
        if (viewer.getRole() != Role.RECRUTEUR) {
            out.put("recorded", false);
            return out;
        }
        organizations.assertCanAccessApplication(viewer, app);
        Instant now = Instant.now();
        Instant since = now.minus(Duration.ofMinutes(PlanSettings.APPLICATION_VIEW_DEDUPE_MINUTES));
        if (views.existsByApplicationIdAndViewerUserIdAndViewedAtAfter(app.getId(), viewer.getId(), since)) {
            out.put("recorded", false);
            return out;
        }
        boolean firstByThisRecruiter = !views.existsByApplicationIdAndViewerUserId(app.getId(), viewer.getId());
        ApplicationView v = new ApplicationView();
        v.setApplicationId(app.getId());
        v.setViewerUserId(viewer.getId());
        v.setViewerName(viewer.getFullName());
        v.setOrganizationName(companyOf(app));
        v.setViewedAt(now);
        views.save(v);
        User candidate = app.getCandidate();
        if (firstByThisRecruiter && PlanSettings.isActivePaidCandidate(candidate)) {
            String offer = app.getJobOffer() != null ? app.getJobOffer().getTitle() : "votre candidature";
            notifications.push("application:" + app.getId(), candidate.getId(), "Votre candidature a été consultée",
                    nameOr(viewer.getFullName(), "Un recruteur") + " (" + nameOr(v.getOrganizationName(), "l'entreprise")
                            + ") a ouvert votre candidature « " + offer + " ».", "APPLICATION");
        }
        out.put("recorded", true);
        return out;
    }

    /** Vue candidat : abonné = liste détaillée ; gratuit = fonctionnalité verrouillée, aucune donnée. */
    @Transactional(readOnly = true)
    public Map<String, Object> viewsFor(User candidate, Long applicationId) {
        Application app = applications.findById(applicationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Candidature introuvable"));
        if (candidate == null || app.getCandidate() == null || !candidate.getId().equals(app.getCandidate().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Candidature d'un autre compte");
        }
        boolean paid = PlanSettings.isActivePaidCandidate(candidate);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("available", paid);
        if (!paid) {
            out.put("total", null);
            out.put("viewers", List.of());
            out.put("message", "Avec l'abonnement " + PlanSettings.CANDIDATE_PAID_LABEL
                    + ", voyez quels recruteurs ont ouvert votre candidature, et quand.");
            return out;
        }
        List<ApplicationView> rows = views.findByApplicationIdOrderByViewedAtDesc(app.getId());
        Map<Long, Map<String, Object>> byViewer = new LinkedHashMap<>();
        for (ApplicationView r : rows) {
            Map<String, Object> row = byViewer.get(r.getViewerUserId());
            if (row == null) {
                row = new LinkedHashMap<>();
                row.put("recruiterName", nameOr(r.getViewerName(), "Recruteur"));
                row.put("company", r.getOrganizationName());
                row.put("lastViewedAt", r.getViewedAt());
                row.put("firstViewedAt", r.getViewedAt());
                row.put("views", 0);
                byViewer.put(r.getViewerUserId(), row);
            }
            row.put("firstViewedAt", r.getViewedAt());
            row.put("views", ((Integer) row.get("views")) + 1);
        }
        out.put("total", rows.size());
        out.put("firstOpenedAt", rows.isEmpty() ? null : rows.get(rows.size() - 1).getViewedAt());
        out.put("lastOpenedAt", rows.isEmpty() ? null : rows.get(0).getViewedAt());
        out.put("viewers", new ArrayList<>(byViewer.values()));
        return out;
    }

    private static String companyOf(Application app) {
        JobOffer o = app.getJobOffer();
        if (o == null) return null;
        if (o.getOrganization() != null && o.getOrganization().getName() != null) return o.getOrganization().getName();
        return o.getRecruiter() != null ? o.getRecruiter().getCompany() : null;
    }

    private static String nameOr(String s, String fallback) {
        return s == null || s.isBlank() ? fallback : s.trim();
    }
}
