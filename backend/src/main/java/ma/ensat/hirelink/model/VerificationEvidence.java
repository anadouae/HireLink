package ma.ensat.hirelink.model;

import jakarta.persistence.*;

import java.time.Instant;

/** Preuve rattachée à un dossier : document privé ou lien, avec son propre statut de contrôle. */
@Entity
@Table(name = "verification_evidence", indexes = {
        @Index(name = "idx_verification_evidence_case", columnList = "case_id, status"),
        @Index(name = "idx_verification_evidence_owner", columnList = "owner_user_id")
})
public class VerificationEvidence {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "case_id", nullable = false)
    private Long caseId;

    @Column(name = "owner_user_id", nullable = false)
    private Long ownerUserId;

    @Column(nullable = false, length = 24)
    private String kind;

    @Column(length = 200)
    private String purpose;

    @Column(name = "specialty_code", length = 32)
    private String specialtyCode;

    /** CASE | ORGANIZATION | REPRESENTATIVE | SPECIALTY */
    @Column(nullable = false, length = 20)
    private String scope = "CASE";

    @Column(name = "declared_label", length = 200)
    private String declaredLabel;

    @Column(name = "storage_key", length = 255)
    private String storageKey;

    @Column(name = "file_name", length = 200)
    private String fileName;

    @Column(name = "file_size", nullable = false)
    private int fileSize;

    @Column(name = "mime_type", length = 80)
    private String mimeType;

    @Column(name = "link_url", length = 500)
    private String linkUrl;

    /** FOURNI | EN_COURS_DE_VERIFICATION | VALIDE | REFUSE | EXPIRE | REMPLACE */
    @Column(nullable = false, length = 32)
    private String status = "FOURNI";

    @Column(name = "reviewed_by_user_id")
    private Long reviewedByUserId;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "refusal_reason", length = 1000)
    private String refusalReason;

    @Column(name = "expires_at")
    private Instant expiresAt;

    /** Preuve antérieure reprise par cette version : l'ancienne reste archivée avec le statut REMPLACE. */
    @Column(name = "replaces_evidence_id")
    private Long replacesEvidenceId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void touch() { this.updatedAt = Instant.now(); }

    public Long getId() { return id; }
    public Long getCaseId() { return caseId; }
    public void setCaseId(Long caseId) { this.caseId = caseId; }
    public Long getOwnerUserId() { return ownerUserId; }
    public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }
    public String getPurpose() { return purpose; }
    public void setPurpose(String purpose) { this.purpose = purpose; }
    public String getSpecialtyCode() { return specialtyCode; }
    public void setSpecialtyCode(String specialtyCode) { this.specialtyCode = specialtyCode; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public String getDeclaredLabel() { return declaredLabel; }
    public void setDeclaredLabel(String declaredLabel) { this.declaredLabel = declaredLabel; }
    public String getStorageKey() { return storageKey; }
    public void setStorageKey(String storageKey) { this.storageKey = storageKey; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public int getFileSize() { return fileSize; }
    public void setFileSize(int fileSize) { this.fileSize = fileSize; }
    public String getMimeType() { return mimeType; }
    public void setMimeType(String mimeType) { this.mimeType = mimeType; }
    public String getLinkUrl() { return linkUrl; }
    public void setLinkUrl(String linkUrl) { this.linkUrl = linkUrl; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getReviewedByUserId() { return reviewedByUserId; }
    public void setReviewedByUserId(Long reviewedByUserId) { this.reviewedByUserId = reviewedByUserId; }
    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }
    public String getRefusalReason() { return refusalReason; }
    public void setRefusalReason(String refusalReason) { this.refusalReason = refusalReason; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    public Long getReplacesEvidenceId() { return replacesEvidenceId; }
    public void setReplacesEvidenceId(Long replacesEvidenceId) { this.replacesEvidenceId = replacesEvidenceId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
