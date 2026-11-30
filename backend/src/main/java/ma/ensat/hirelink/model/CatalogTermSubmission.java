package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Proposition de valeur libre soumise par un candidat, validable par l'administration. */
@Entity
@Table(name = "catalog_term_submissions", indexes = {
        @Index(name = "idx_catalog_term_status", columnList = "status, submitted_at")
}, uniqueConstraints = {
        @UniqueConstraint(name = "uq_catalog_term_kind_label", columnNames = {"kind", "normalized_label"})
})
public class CatalogTermSubmission {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 32)
    private String kind;

    @Column(nullable = false, length = 160)
    private String label;

    @Column(name = "normalized_label", nullable = false, length = 160)
    private String normalizedLabel;

    @Column(nullable = false, length = 16)
    private String status = "PENDING";

    @Column(name = "submitted_by", nullable = false)
    private Long submittedBy;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "submitted_at", nullable = false, updatable = false)
    private Instant submittedAt = Instant.now();

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    public Long getId() { return id; }
    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public String getNormalizedLabel() { return normalizedLabel; }
    public void setNormalizedLabel(String normalizedLabel) { this.normalizedLabel = normalizedLabel; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(Long submittedBy) { this.submittedBy = submittedBy; }
    public Long getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(Long reviewedBy) { this.reviewedBy = reviewedBy; }
    public Instant getSubmittedAt() { return submittedAt; }
    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }
}
