package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.TrainerPack;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface TrainerPackRepository extends JpaRepository<TrainerPack, TrainerPack.Key> {
    List<TrainerPack> findByTrainerId(Long trainerId);
    List<TrainerPack> findByTrainerIdIn(List<Long> trainerIds);
    boolean existsByTrainerIdAndPackId(Long trainerId, Long packId);

    @Modifying
    @Query("DELETE FROM TrainerPack tp WHERE tp.trainerId = :trainerId")
    void deleteByTrainer(@Param("trainerId") Long trainerId);
}
