package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Réglages globaux des packs (ligne unique id = 1) : minimum d'heures ouvertes par semaine pour un expert. */
@Entity
@Table(name = "prep_settings")
public class PrepSettings {

    @Id
    private Long id = 1L;

    @Column(name = "min_weekly_minutes", nullable = false)
    private int minWeeklyMinutes = 360;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void touch() { this.updatedAt = Instant.now(); }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public int getMinWeeklyMinutes() { return minWeeklyMinutes; }
    public void setMinWeeklyMinutes(int v) { this.minWeeklyMinutes = v; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant v) { this.updatedAt = v; }
}
