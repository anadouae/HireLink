package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/** Pack qu'un expert est autorisé à assurer (attribué par l'administration, limité à ses domaines). */
@Entity
@Table(name = "trainer_packs", indexes = @Index(name = "idx_trainer_packs_pack", columnList = "pack_id"))
@IdClass(TrainerPack.Key.class)
public class TrainerPack {

    @Id
    @Column(name = "trainer_id")
    private Long trainerId;

    @Id
    @Column(name = "pack_id")
    private Long packId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public TrainerPack() {}

    public TrainerPack(Long trainerId, Long packId) {
        this.trainerId = trainerId;
        this.packId = packId;
    }

    public Long getTrainerId() { return trainerId; }
    public Long getPackId() { return packId; }

    public static class Key implements Serializable {
        private Long trainerId;
        private Long packId;

        public Key() {}

        public Key(Long trainerId, Long packId) {
            this.trainerId = trainerId;
            this.packId = packId;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(trainerId, k.trainerId) && Objects.equals(packId, k.packId);
        }

        @Override
        public int hashCode() { return Objects.hash(trainerId, packId); }
    }
}
