package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Offre visée par le candidat pour une réservation (offre HireLink, offre du catalogue ou lien / texte collé). */
@Entity
@Table(name = "prep_target_offers", indexes = @Index(name = "idx_prep_target_res", columnList = "reservation_id"))
public class PrepTargetOffer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reservation_id", nullable = false)
    private Long reservationId;

    @Column(name = "job_offer_id")
    private Long jobOfferId;

    @Column(name = "catalog_ref", length = 120)
    private String catalogRef;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 160)
    private String company;

    @Column(length = 500)
    private String url;

    @Column(length = 4000)
    private String details;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public Long getReservationId() { return reservationId; }
    public void setReservationId(Long v) { this.reservationId = v; }
    public Long getJobOfferId() { return jobOfferId; }
    public void setJobOfferId(Long v) { this.jobOfferId = v; }
    public String getCatalogRef() { return catalogRef; }
    public void setCatalogRef(String v) { this.catalogRef = v; }
    public String getTitle() { return title; }
    public void setTitle(String v) { this.title = v; }
    public String getCompany() { return company; }
    public void setCompany(String v) { this.company = v; }
    public String getUrl() { return url; }
    public void setUrl(String v) { this.url = v; }
    public String getDetails() { return details; }
    public void setDetails(String v) { this.details = v; }
    public Instant getCreatedAt() { return createdAt; }
}
