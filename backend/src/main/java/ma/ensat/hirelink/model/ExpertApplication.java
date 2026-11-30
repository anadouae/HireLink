package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Candidature publique d'un expert partenaire, examinée avant toute création de compte. */
@Entity
@Table(name = "expert_applications", indexes = {
        @Index(name = "idx_expert_app_status", columnList = "status, created_at"),
        @Index(name = "idx_expert_app_email", columnList = "email")
})
public class ExpertApplication {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Column(nullable = false, length = 180)
    private String email;

    @Column(length = 40)
    private String phone;

    @Column(nullable = false, length = 120)
    private String domains;

    @Column(name = "delivery_methods", nullable = false, length = 120)
    private String deliveryMethods;

    @Column(nullable = false, length = 1500)
    private String bio;

    @Column(name = "profile_url", length = 300)
    private String profileUrl;

    @Column(name = "proof_storage", nullable = false, length = 200)
    private String proofStorage;

    @Column(name = "proof_name", nullable = false, length = 160)
    private String proofName;

    @Column(name = "proof_size", nullable = false)
    private int proofSize;

    @Column(name = "consent_at", nullable = false)
    private Instant consentAt;

    /** PENDING | APPROVED | REJECTED */
    @Column(nullable = false, length = 16)
    private String status = "PENDING";

    @Column(name = "admin_note", length = 1000)
    private String adminNote;

    @Column(name = "reviewed_by_user_id")
    private Long reviewedByUserId;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "trainer_id")
    private Long trainerId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void touch() { this.updatedAt = Instant.now(); }

    public Long getId() { return id; }
    public String getFullName() { return fullName; }
    public void setFullName(String v) { this.fullName = v; }
    public String getEmail() { return email; }
    public void setEmail(String v) { this.email = v; }
    public String getPhone() { return phone; }
    public void setPhone(String v) { this.phone = v; }
    public String getDomains() { return domains; }
    public void setDomains(String v) { this.domains = v; }
    public String getDeliveryMethods() { return deliveryMethods; }
    public void setDeliveryMethods(String v) { this.deliveryMethods = v; }
    public String getBio() { return bio; }
    public void setBio(String v) { this.bio = v; }
    public String getProfileUrl() { return profileUrl; }
    public void setProfileUrl(String v) { this.profileUrl = v; }
    public String getProofStorage() { return proofStorage; }
    public void setProofStorage(String v) { this.proofStorage = v; }
    public String getProofName() { return proofName; }
    public void setProofName(String v) { this.proofName = v; }
    public int getProofSize() { return proofSize; }
    public void setProofSize(int v) { this.proofSize = v; }
    public Instant getConsentAt() { return consentAt; }
    public void setConsentAt(Instant v) { this.consentAt = v; }
    public String getStatus() { return status; }
    public void setStatus(String v) { this.status = v; }
    public String getAdminNote() { return adminNote; }
    public void setAdminNote(String v) { this.adminNote = v; }
    public Long getReviewedByUserId() { return reviewedByUserId; }
    public void setReviewedByUserId(Long v) { this.reviewedByUserId = v; }
    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant v) { this.reviewedAt = v; }
    public Long getTrainerId() { return trainerId; }
    public void setTrainerId(Long v) { this.trainerId = v; }
    public Instant getCreatedAt() { return createdAt; }
}
