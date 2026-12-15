package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "organizations")
public class Organization {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 200)
    private String name;
    @Column(length = 32)
    private String ice;
    @Column(nullable = false)
    private boolean verified = false;
    /** Même sémantique que User.verificationStatus (LinkedIn-like a posteriori). */
    @Column(name = "verification_status", length = 48)
    private String verificationStatus = "PENDING";
    /** AUTO_REGISTRY | ADMIN | PENDING | FORMAT_OK | … */
    @Column(name = "verification_method", length = 24)
    private String verificationMethod = "PENDING";
    /** Dénomination issue de la vérif identité ICE (registre interne ou futur fournisseur). */
    @Column(name = "ice_legal_name", length = 200)
    private String iceLegalName;
    @Column(name = "ice_address", length = 400)
    private String iceAddress;
    @Column(name = "ice_source", length = 180)
    private String iceSource;
    @Column(name = "ice_checked_at")
    private Instant iceCheckedAt;
    @Column(name = "ice_format_valid")
    private Boolean iceFormatValid;
    @Column(length = 180)
    private String website;
    @Column(name = "logo_url", length = 400)
    private String logoUrl;
    @Column(length = 80)
    private String sector;
    @Column(length = 80)
    private String city;
    @Column(name = "employee_range", length = 40)
    private String employeeRange;
    @Column(length = 1200)
    private String presentation;
    @Enumerated(EnumType.STRING)
    @Column(name = "plan_tier", nullable = false, length = 24)
    private PlanTier planTier = PlanTier.ESSENTIEL;

    /** Fin de la période déjà réglée. Nul si aucun paiement de cette version n'a fixé de date. */
    @Column(name = "subscription_ends_at")
    private Instant subscriptionEndsAt;

    /** La résiliation prend effet à subscriptionEndsAt. L'accès déjà payé n'est pas coupé tout de suite. */
    @Column(name = "cancel_at_period_end")
    private Boolean cancelAtPeriodEnd;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_user_id")
    private User owner;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /** HireLink Pro : vues sponsorisées consommées sur le mois {@link #sponsoredViewsPeriod} (AAAA-MM). */
    @Column(name = "sponsored_views_used", nullable = false)
    private int sponsoredViewsUsed = 0;

    @Column(name = "sponsored_views_period", length = 7)
    private String sponsoredViewsPeriod;

    /** Legacy database column; keep new rows active without using it for access decisions. */
    @Column(name = "active", nullable = false)
    private boolean legacyActive = true;

    /**
     * État décidé par l'administration : null = active, DISABLED = désactivée (réversible),
     * REMOVED = retirée (données conservées, plus d'accès). Colonne distincte de l'ancienne
     * colonne « active » laissée en base par une version précédente, qui n'est plus lue.
     */
    @Column(name = "access_status", length = 16)
    private String accessStatus;
    @Column(name = "access_changed_at")
    private Instant accessChangedAt;
    /** Comptes et offres mis en pause par la désactivation : seuls ceux-là sont rétablis à la réactivation. */
    @Column(name = "paused_member_ids", columnDefinition = "TEXT")
    private String pausedMemberIds;
    @Column(name = "paused_offer_ids", columnDefinition = "TEXT")
    private String pausedOfferIds;

    /** Membres de l'organisation (@OneToMany via Membership). */
    @OneToMany(mappedBy = "organization")
    private List<Membership> memberships = new ArrayList<>();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getIce() { return ice; }
    public void setIce(String ice) { this.ice = ice; }
    public boolean isVerified() { return verified; }
    public void setVerified(boolean verified) { this.verified = verified; }
    public String getVerificationStatus() { return verificationStatus; }
    public void setVerificationStatus(String verificationStatus) { this.verificationStatus = verificationStatus; }
    public String getVerificationMethod() { return verificationMethod; }
    public void setVerificationMethod(String verificationMethod) { this.verificationMethod = verificationMethod; }
    public String getIceLegalName() { return iceLegalName; }
    public void setIceLegalName(String iceLegalName) { this.iceLegalName = iceLegalName; }
    public String getIceAddress() { return iceAddress; }
    public void setIceAddress(String iceAddress) { this.iceAddress = iceAddress; }
    public String getIceSource() { return iceSource; }
    public void setIceSource(String iceSource) { this.iceSource = iceSource; }
    public Instant getIceCheckedAt() { return iceCheckedAt; }
    public void setIceCheckedAt(Instant iceCheckedAt) { this.iceCheckedAt = iceCheckedAt; }
    public Boolean getIceFormatValid() { return iceFormatValid; }
    public void setIceFormatValid(Boolean iceFormatValid) { this.iceFormatValid = iceFormatValid; }
    public String getWebsite() { return website; }
    public void setWebsite(String website) { this.website = website; }
    public String getLogoUrl() { return logoUrl; }
    public void setLogoUrl(String logoUrl) { this.logoUrl = logoUrl; }
    public String getSector() { return sector; }
    public void setSector(String sector) { this.sector = sector; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getEmployeeRange() { return employeeRange; }
    public void setEmployeeRange(String employeeRange) { this.employeeRange = employeeRange; }
    public String getPresentation() { return presentation; }
    public void setPresentation(String presentation) { this.presentation = presentation; }
    public PlanTier getPlanTier() { return planTier; }
    public void setPlanTier(PlanTier planTier) { this.planTier = planTier; }
    public Instant getSubscriptionEndsAt() { return subscriptionEndsAt; }
    public void setSubscriptionEndsAt(Instant subscriptionEndsAt) { this.subscriptionEndsAt = subscriptionEndsAt; }
    public boolean isCancelAtPeriodEnd() { return Boolean.TRUE.equals(cancelAtPeriodEnd); }
    public void setCancelAtPeriodEnd(Boolean cancelAtPeriodEnd) { this.cancelAtPeriodEnd = cancelAtPeriodEnd; }
    public User getOwner() { return owner; }
    public void setOwner(User owner) { this.owner = owner; }
    public Instant getCreatedAt() { return createdAt; }
    public int getSponsoredViewsUsed() { return sponsoredViewsUsed; }
    public void setSponsoredViewsUsed(int sponsoredViewsUsed) { this.sponsoredViewsUsed = sponsoredViewsUsed; }
    public String getSponsoredViewsPeriod() { return sponsoredViewsPeriod; }
    public void setSponsoredViewsPeriod(String sponsoredViewsPeriod) { this.sponsoredViewsPeriod = sponsoredViewsPeriod; }
    public List<Membership> getMemberships() { return memberships; }
    public void setMemberships(List<Membership> memberships) { this.memberships = memberships; }

    public String getAccessStatus() { return accessStatus; }
    public void setAccessStatus(String accessStatus) { this.accessStatus = accessStatus; }
    public Instant getAccessChangedAt() { return accessChangedAt; }
    public void setAccessChangedAt(Instant accessChangedAt) { this.accessChangedAt = accessChangedAt; }
    public String getPausedMemberIds() { return pausedMemberIds; }
    public void setPausedMemberIds(String pausedMemberIds) { this.pausedMemberIds = pausedMemberIds; }
    public String getPausedOfferIds() { return pausedOfferIds; }
    public void setPausedOfferIds(String pausedOfferIds) { this.pausedOfferIds = pausedOfferIds; }
    /** Active tant que l'administration ne l'a ni désactivée ni retirée. */
    public boolean isAccessActive() { return accessStatus == null || accessStatus.isBlank() || "ACTIVE".equals(accessStatus); }
    public boolean isRemoved() { return "REMOVED".equals(accessStatus); }
}
