package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "users", indexes = {
        @Index(name = "idx_users_role", columnList = "role")
})
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 160)
    private String email;

    /** Nullable = compte frictionless / Google sans mot de passe encore. */
    @Column(name = "password_hash", length = 255)
    private String passwordHash;

    @Column(name = "full_name", nullable = false, length = 160)
    private String fullName;

    @Column(name = "first_name", length = 80)
    private String firstName;

    @Column(name = "last_name", length = 80)
    private String lastName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private Role role;

    @Column(nullable = false)
    private boolean active = true;

    /** Compte de démonstration / test : signalé dans l'interface par un badge « DÉMO ». */
    @Column(name = "is_demo", nullable = false)
    private boolean demo = false;

    @Column(name = "must_set_password", nullable = false)
    private boolean mustSetPassword = false;

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified = false;

    @Column(name = "google_sub", length = 128, unique = true)
    private String googleSub;

    /** Préférence : e-mails de suivi (candidatures, entretiens). Les e-mails de sécurité sont toujours envoyés ; {@code null} = oui. */
    @Column(name = "email_notifications")
    private Boolean emailNotifications;

    @Column(length = 500)
    private String skills;

    @Column(length = 120)
    private String company;

    /** ICE Maroc — preuve d'existence légale (recruteurs). */
    @Column(name = "company_ice", length = 32)
    private String companyIce;

    /** Présentation publique de l'entreprise, rédigée par le recruteur. */
    @Column(name = "company_presentation", length = 800)
    private String companyPresentation;

    @Column(name = "company_verified", nullable = false)
    private boolean companyVerified = false;

    /**
     * Statut anti-fraude LinkedIn-like :
     * PENDING | NEED_CORPORATE_EMAIL | WAITING_REGISTRY | NAME_MISMATCH | REGISTRY_MATCH
     */
    @Column(name = "verification_status", length = 48)
    private String verificationStatus = "PENDING";

    @Column(name = "profile_complete", nullable = false)
    private boolean profileComplete = false;

    /** Rôles / métiers recherchés (candidat) — ex: Développeur Java, Data */
    @Column(name = "sought_roles", length = 400)
    private String soughtRoles;

    /** Villes / modes préférés — ex: Tétouan, Remote, Hybride */
    @Column(name = "preferred_locations", length = 300)
    private String preferredLocations;

    @Column(length = 40)
    private String phone;

    /** Pays du numéro, pour l'indicatif affiché. */
    @Column(name = "phone_country", length = 80)
    private String phoneCountry;

    /** Ville de résidence, distincte des villes de recherche. */
    @Column(length = 80)
    private String city;

    @Column(length = 80)
    private String nationality;

    @Column(name = "birth_date")
    private LocalDate birthDate;

    @Column(length = 24)
    private String gender;

    @Column(length = 40)
    private String availability;

    @Column(length = 160)
    private String school;

    /** Domaine / filière d'études (ex. Informatique, Génie civil). */
    @Column(name = "education_domain", length = 120)
    private String educationDomain;

    /** Année d'obtention du diplôme (ou année prévue). */
    @Column(name = "graduation_year")
    private Integer graduationYear;

    @Column(name = "work_mode", length = 40)
    private String workMode;

    @Column(name = "job_title", length = 120)
    private String jobTitle;

    /** Types de contrat — ex: CDI,Stage,Alternance */
    @Column(name = "preferred_contracts", length = 120)
    private String preferredContracts;

    /** Niveau — Junior / Confirmé / Senior */
    @Column(name = "experience_level", length = 40)
    private String experienceLevel;

    @Column(name = "cv_file_name", length = 255)
    private String cvFileName;

    /** Chemin relatif sous le dossier CV, jamais exposé tel quel au client. */
    @Column(name = "cv_storage_name", length = 255)
    private String cvStorageName;

    /** JSON : identity, experience, education, skills, languages. */
    @Column(name = "cv_sections", columnDefinition = "TEXT")
    private String cvSections;

    /** JSON array d’expériences structurées (Vague 3). */
    @Column(name = "profile_experiences", columnDefinition = "TEXT")
    private String profileExperiences;

    /** JSON array de formations structurées (Vague 3). */
    @Column(name = "profile_educations", columnDefinition = "TEXT")
    private String profileEducations;

    @Column(name = "country", length = 80)
    private String country;

    /** E-mail en attente de confirmation OTP (changement sécurisé). */
    @Column(name = "pending_email", length = 180)
    private String pendingEmail;

    /** Palier CDC §9 : ESSENTIEL / PERFORMANCE (candidat) ou ACCES / PREMIUM (org). */
    @Enumerated(EnumType.STRING)
    @Column(name = "plan_tier", length = 24)
    private PlanTier planTier;

    @Column(name = "subscription_ends_at")
    private Instant subscriptionEndsAt;

    @Column(name = "cancel_at_period_end")
    private Boolean cancelAtPeriodEnd;

    /** Hiring Manager assigné (R14) — optionnel. */
    @Column(name = "assigned_org_id")
    private Long assignedOrgId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /** Double authentification TOTP (RFC 6238). Le secret est chiffré (AES-GCM) ; jamais renvoyé au client après activation. */
    @Column(name = "mfa_enabled", nullable = false)
    private boolean mfaEnabled = false;

    @Column(name = "mfa_secret_enc", length = 255)
    private String mfaSecretEnc;

    /** Empreintes (HMAC) des codes de secours encore valides, séparées par des virgules. */
    @Column(name = "mfa_backup_hashes", length = 1000)
    private String mfaBackupHashes;

    @Column(name = "password_changed_at")
    private Instant passwordChangedAt;


    /** Candidatures déposées par ce candidat (@OneToMany). */
    @OneToMany(mappedBy = "candidate")
    private List<Application> applications = new ArrayList<>();

    /** Appartenances org via Membership — N–N User↔Organization (@OneToMany côté association). */
    @OneToMany(mappedBy = "user")
    private List<Membership> memberships = new ArrayList<>();

    public boolean isMfaEnabled() { return mfaEnabled; }
    public void setMfaEnabled(boolean mfaEnabled) { this.mfaEnabled = mfaEnabled; }
    public String getMfaSecretEnc() { return mfaSecretEnc; }
    public void setMfaSecretEnc(String mfaSecretEnc) { this.mfaSecretEnc = mfaSecretEnc; }
    public String getMfaBackupHashes() { return mfaBackupHashes; }
    public void setMfaBackupHashes(String mfaBackupHashes) { this.mfaBackupHashes = mfaBackupHashes; }
    public Instant getPasswordChangedAt() { return passwordChangedAt; }
    public void setPasswordChangedAt(Instant passwordChangedAt) { this.passwordChangedAt = passwordChangedAt; }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }

    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }

    public String getFirstName() { return firstName; }
    public void setFirstName(String firstName) { this.firstName = firstName; }

    public String getLastName() { return lastName; }
    public void setLastName(String lastName) { this.lastName = lastName; }

    public Role getRole() { return role; }
    public void setRole(Role role) { this.role = role; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public boolean isDemo() { return demo; }
    public void setDemo(boolean demo) { this.demo = demo; }

    public boolean isMustSetPassword() { return mustSetPassword; }
    public void setMustSetPassword(boolean mustSetPassword) { this.mustSetPassword = mustSetPassword; }

    public boolean isEmailVerified() { return emailVerified; }
    public void setEmailVerified(boolean emailVerified) { this.emailVerified = emailVerified; }

    public String getGoogleSub() { return googleSub; }
    public void setGoogleSub(String googleSub) { this.googleSub = googleSub; }

    public boolean isEmailNotifications() { return emailNotifications == null || emailNotifications; }
    public void setEmailNotifications(boolean emailNotifications) { this.emailNotifications = emailNotifications; }

    public String getSkills() { return skills; }
    public void setSkills(String skills) { this.skills = skills; }

    public String getCompany() { return company; }
    public void setCompany(String company) { this.company = company; }

    public String getCompanyIce() { return companyIce; }
    public void setCompanyIce(String companyIce) { this.companyIce = companyIce; }

    public String getCompanyPresentation() { return companyPresentation; }
    public void setCompanyPresentation(String companyPresentation) { this.companyPresentation = companyPresentation; }

    public boolean isCompanyVerified() { return companyVerified; }
    public void setCompanyVerified(boolean companyVerified) { this.companyVerified = companyVerified; }

    public String getVerificationStatus() { return verificationStatus; }
    public void setVerificationStatus(String verificationStatus) { this.verificationStatus = verificationStatus; }

    public boolean isProfileComplete() { return profileComplete; }
    public void setProfileComplete(boolean profileComplete) { this.profileComplete = profileComplete; }

    public String getSoughtRoles() { return soughtRoles; }
    public void setSoughtRoles(String soughtRoles) { this.soughtRoles = soughtRoles; }

    public String getPreferredLocations() { return preferredLocations; }
    public void setPreferredLocations(String preferredLocations) { this.preferredLocations = preferredLocations; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getPhoneCountry() { return phoneCountry; }
    public void setPhoneCountry(String phoneCountry) { this.phoneCountry = phoneCountry; }

    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }

    public String getNationality() { return nationality; }
    public void setNationality(String nationality) { this.nationality = nationality; }

    public LocalDate getBirthDate() { return birthDate; }
    public void setBirthDate(LocalDate birthDate) { this.birthDate = birthDate; }

    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }

    public String getAvailability() { return availability; }
    public void setAvailability(String availability) { this.availability = availability; }

    public String getSchool() { return school; }
    public void setSchool(String school) { this.school = school; }

    public String getEducationDomain() { return educationDomain; }
    public void setEducationDomain(String educationDomain) { this.educationDomain = educationDomain; }

    public Integer getGraduationYear() { return graduationYear; }
    public void setGraduationYear(Integer graduationYear) { this.graduationYear = graduationYear; }

    public String getWorkMode() { return workMode; }
    public void setWorkMode(String workMode) { this.workMode = workMode; }

    public String getJobTitle() { return jobTitle; }
    public void setJobTitle(String jobTitle) { this.jobTitle = jobTitle; }

    public String getPreferredContracts() { return preferredContracts; }
    public void setPreferredContracts(String preferredContracts) { this.preferredContracts = preferredContracts; }

    public String getExperienceLevel() { return experienceLevel; }
    public void setExperienceLevel(String experienceLevel) { this.experienceLevel = experienceLevel; }

    public String getCvFileName() { return cvFileName; }
    public void setCvFileName(String cvFileName) { this.cvFileName = cvFileName; }

    public String getCvStorageName() { return cvStorageName; }
    public void setCvStorageName(String cvStorageName) { this.cvStorageName = cvStorageName; }

    public String getCvSections() { return cvSections; }
    public void setCvSections(String cvSections) { this.cvSections = cvSections; }

    public String getProfileExperiences() { return profileExperiences; }
    public void setProfileExperiences(String profileExperiences) { this.profileExperiences = profileExperiences; }
    public String getProfileEducations() { return profileEducations; }
    public void setProfileEducations(String profileEducations) { this.profileEducations = profileEducations; }
    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public String getPendingEmail() { return pendingEmail; }
    public void setPendingEmail(String pendingEmail) { this.pendingEmail = pendingEmail; }

    public PlanTier getPlanTier() { return planTier; }
    public void setPlanTier(PlanTier planTier) { this.planTier = planTier; }
    public Instant getSubscriptionEndsAt() { return subscriptionEndsAt; }
    public void setSubscriptionEndsAt(Instant subscriptionEndsAt) { this.subscriptionEndsAt = subscriptionEndsAt; }
    public boolean isCancelAtPeriodEnd() { return Boolean.TRUE.equals(cancelAtPeriodEnd); }
    public void setCancelAtPeriodEnd(Boolean cancelAtPeriodEnd) { this.cancelAtPeriodEnd = cancelAtPeriodEnd; }

    public Long getAssignedOrgId() { return assignedOrgId; }
    public void setAssignedOrgId(Long assignedOrgId) { this.assignedOrgId = assignedOrgId; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }


    public List<Application> getApplications() { return applications; }
    public void setApplications(List<Application> applications) { this.applications = applications; }

    public List<Membership> getMemberships() { return memberships; }
    public void setMemberships(List<Membership> memberships) { this.memberships = memberships; }
}
