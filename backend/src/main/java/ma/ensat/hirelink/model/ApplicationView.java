package ma.ensat.hirelink.model;

import jakarta.persistence.*;

import java.time.Instant;

/** Ouverture d'un dossier de candidature par un membre de l'équipe recruteur (« qui a vu mes candidatures »). */
@Entity
@Table(name = "application_views", indexes = {
        @Index(name = "idx_app_views_app", columnList = "application_id"),
        @Index(name = "idx_app_views_viewer", columnList = "application_id,viewer_user_id,viewed_at")
})
public class ApplicationView {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "viewer_user_id", nullable = false)
    private Long viewerUserId;

    @Column(name = "viewer_name", length = 200)
    private String viewerName;

    @Column(name = "organization_name", length = 200)
    private String organizationName;

    @Column(name = "viewed_at", nullable = false)
    private Instant viewedAt = Instant.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getApplicationId() { return applicationId; }
    public void setApplicationId(Long applicationId) { this.applicationId = applicationId; }
    public Long getViewerUserId() { return viewerUserId; }
    public void setViewerUserId(Long viewerUserId) { this.viewerUserId = viewerUserId; }
    public String getViewerName() { return viewerName; }
    public void setViewerName(String viewerName) { this.viewerName = viewerName; }
    public String getOrganizationName() { return organizationName; }
    public void setOrganizationName(String organizationName) { this.organizationName = organizationName; }
    public Instant getViewedAt() { return viewedAt; }
    public void setViewedAt(Instant viewedAt) { this.viewedAt = viewedAt; }
}
