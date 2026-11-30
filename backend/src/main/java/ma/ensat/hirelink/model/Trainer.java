package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "trainers", indexes = {
        @Index(name = "idx_trainers_active", columnList = "active, status")
})
public class Trainer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Column(length = 180)
    private String email;

    @Column(length = 40)
    private String phone;

    @Column(length = 1500)
    private String bio;

    @Column(name = "profile_url", length = 300)
    private String profileUrl;

    /** Titre court affiché sous le nom (ex. « Responsable recrutement IT »). */
    @Column(length = 160)
    private String headline;

    /** Domaine d'expertise principal (code de ExpertService.SECTORS) et domaines secondaires (liste à virgules). */
    @Column(name = "main_sector", length = 32)
    private String mainSector;

    @Column(name = "secondary_sectors", length = 255)
    private String secondarySectors;

    /** Lien de visioconférence personnel de l'expert (facultatif ; sinon une salle est générée pour chaque séance). */
    @Column(name = "visio_link", length = 300)
    private String visioLink;

    @Column(name = "years_experience")
    private Integer yearsExperience;

    /** Langues au format « fr:C2,en:B2 » (niveaux du CECRL ou NATIF). */
    @Column(length = 500)
    private String languages;

    /** Certifications, une par ligne. */
    @Column(length = 2000)
    private String certifications;

    /** Codes de packs couverts, séparés par des virgules (CV, ENTRETIEN, COMPLET). */
    @Column(length = 120)
    private String domains;

    /** VISIO, TELEPHONE, EMAIL, PRESENTIEL, séparés par des virgules. */
    @Column(name = "delivery_methods", length = 120)
    private String deliveryMethods;

    @Column(name = "photo_storage", length = 200)
    private String photoStorage;

    @Column(length = 400)
    private String specialties;

    @Column(name = "availability_note", length = 500)
    private String availabilityNote;

    /** ACTIVE | INACTIVE | BUSY */
    @Column(nullable = false, length = 24)
    private String status = "ACTIVE";

    @Column(nullable = false)
    private boolean active = true;

    /** Profil visible des candidats (après validation de la candidature). */
    @Column(nullable = false)
    private boolean published = false;

    /** PENDING (inscrit, à vérifier) | APPROVED | REJECTED. Les experts créés par l'équipe sont vérifiés. */
    @Column(name = "verification_status", nullable = false, length = 16)
    @org.hibernate.annotations.ColumnDefault("'APPROVED'")
    private String verificationStatus = "APPROVED";

    @Column(name = "verification_note", length = 1000)
    private String verificationNote;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Column(name = "verified_by_user_id")
    private Long verifiedByUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void touch() { this.updatedAt = Instant.now(); }

    public Long getId() { return id; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getSpecialties() { return specialties; }
    public void setSpecialties(String specialties) { this.specialties = specialties; }
    public String getAvailabilityNote() { return availabilityNote; }
    public void setAvailabilityNote(String availabilityNote) { this.availabilityNote = availabilityNote; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getBio() { return bio; }
    public void setBio(String bio) { this.bio = bio; }
    public String getHeadline() { return headline; }
    public void setHeadline(String v) { this.headline = v; }
    public String getMainSector() { return mainSector; }
    public void setMainSector(String v) { this.mainSector = v; }
    public String getSecondarySectors() { return secondarySectors; }
    public void setSecondarySectors(String v) { this.secondarySectors = v; }
    public String getVisioLink() { return visioLink; }
    public void setVisioLink(String v) { this.visioLink = v; }
    public Integer getYearsExperience() { return yearsExperience; }
    public void setYearsExperience(Integer v) { this.yearsExperience = v; }
    public String getLanguages() { return languages; }
    public void setLanguages(String v) { this.languages = v; }
    public String getCertifications() { return certifications; }
    public void setCertifications(String v) { this.certifications = v; }
    public String getProfileUrl() { return profileUrl; }
    public void setProfileUrl(String profileUrl) { this.profileUrl = profileUrl; }
    public String getDomains() { return domains; }
    public void setDomains(String domains) { this.domains = domains; }
    public String getDeliveryMethods() { return deliveryMethods; }
    public void setDeliveryMethods(String deliveryMethods) { this.deliveryMethods = deliveryMethods; }
    public String getPhotoStorage() { return photoStorage; }
    public void setPhotoStorage(String photoStorage) { this.photoStorage = photoStorage; }
    public boolean isPublished() { return published; }
    public void setPublished(boolean published) { this.published = published; }
    public String getVerificationStatus() { return verificationStatus; }
    public void setVerificationStatus(String v) { this.verificationStatus = v; }
    public String getVerificationNote() { return verificationNote; }
    public void setVerificationNote(String v) { this.verificationNote = v; }
    public Instant getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(Instant v) { this.verifiedAt = v; }
    public Long getVerifiedByUserId() { return verifiedByUserId; }
    public void setVerifiedByUserId(Long v) { this.verifiedByUserId = v; }
    public boolean isVerified() { return "APPROVED".equals(verificationStatus); }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
