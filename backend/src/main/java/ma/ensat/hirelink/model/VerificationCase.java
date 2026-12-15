package ma.ensat.hirelink.model;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * Dossier de vérification professionnelle d'un compte recruteur ou expert.
 * Le statut du dossier est distinct de l'état du compte, de la vérification de l'e-mail,
 * de la vérification d'une organisation et de l'approbation de chaque spécialité.
 */
@Entity
@Table(name = "verification_cases", uniqueConstraints =
        @UniqueConstraint(name = "uk_verification_case_user_type", columnNames = {"user_id", "case_type"}))
public class VerificationCase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** RECRUITER | EXPERT */
    @Column(name = "case_type", nullable = false, length = 16)
    private String caseType;

    @Column(name = "organization_id")
    private Long organizationId;

    @Column(name = "trainer_id")
    private Long trainerId;

    /** NOT_STARTED | DRAFT | PENDING | CHANGES_REQUESTED | APPROVED | REJECTED | SUSPENDED */
    @Column(nullable = false, length = 24)
    private String status = "NOT_STARTED";

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "last_decision_at")
    private Instant lastDecisionAt;

    @Column(name = "decided_by_user_id")
    private Long decidedByUserId;

    @Column(name = "decision_note", length = 2000)
    private String decisionNote;

    @Column(name = "next_review_at")
    private Instant nextReviewAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void touch() { this.updatedAt = Instant.now(); }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getCaseType() { return caseType; }
    public void setCaseType(String caseType) { this.caseType = caseType; }
    public Long getOrganizationId() { return organizationId; }
    public void setOrganizationId(Long organizationId) { this.organizationId = organizationId; }
    public Long getTrainerId() { return trainerId; }
    public void setTrainerId(Long trainerId) { this.trainerId = trainerId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Instant getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(Instant submittedAt) { this.submittedAt = submittedAt; }
    public Instant getLastDecisionAt() { return lastDecisionAt; }
    public void setLastDecisionAt(Instant lastDecisionAt) { this.lastDecisionAt = lastDecisionAt; }
    public Long getDecidedByUserId() { return decidedByUserId; }
    public void setDecidedByUserId(Long decidedByUserId) { this.decidedByUserId = decidedByUserId; }
    public String getDecisionNote() { return decisionNote; }
    public void setDecisionNote(String decisionNote) { this.decisionNote = decisionNote; }
    public Instant getNextReviewAt() { return nextReviewAt; }
    public void setNextReviewAt(Instant nextReviewAt) { this.nextReviewAt = nextReviewAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
