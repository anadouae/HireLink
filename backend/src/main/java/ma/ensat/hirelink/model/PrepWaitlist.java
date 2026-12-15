package ma.ensat.hirelink.model;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * Liste d'attente « me prévenir » : un candidat inscrit à un pack — et éventuellement à un expert —
 * est prévenu dès qu'une place ou un créneau se libère. Une seule alerte par inscription.
 */
@Entity
@Table(name = "prep_waitlist", indexes = {
        @Index(name = "idx_prep_wait_candidate", columnList = "candidate_user_id,status"),
        @Index(name = "idx_prep_wait_pack", columnList = "pack_id,trainer_id,status,created_at")
})
public class PrepWaitlist {

    /** Inscrit, encore en attente. */
    public static final String WAITING = "WAITING";
    /** Prévenu qu'une place ou un créneau s'est libéré ; l'inscription sort de la file. */
    public static final String NOTIFIED = "NOTIFIED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "candidate_user_id", nullable = false)
    private User candidate;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pack_id", nullable = false)
    private PrepPack pack;

    /** Expert visé ; nul quand le candidat attend une place chez n'importe quel expert du pack. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "trainer_id")
    private Trainer trainer;

    @Column(nullable = false, length = 16)
    private String status = WAITING;

    @Column(name = "notified_at")
    private Instant notifiedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void touch() { this.updatedAt = Instant.now(); }

    public Long getId() { return id; }
    public User getCandidate() { return candidate; }
    public void setCandidate(User candidate) { this.candidate = candidate; }
    public PrepPack getPack() { return pack; }
    public void setPack(PrepPack pack) { this.pack = pack; }
    public Trainer getTrainer() { return trainer; }
    public void setTrainer(Trainer trainer) { this.trainer = trainer; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Instant getNotifiedAt() { return notifiedAt; }
    public void setNotifiedAt(Instant notifiedAt) { this.notifiedAt = notifiedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
