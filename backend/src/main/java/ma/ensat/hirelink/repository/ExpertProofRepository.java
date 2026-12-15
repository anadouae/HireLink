package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.ExpertProof;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ExpertProofRepository extends JpaRepository<ExpertProof, Long> {
    List<ExpertProof> findByTrainerIdOrderByCreatedAtAsc(Long trainerId);
    List<ExpertProof> findByTrainerIdIn(Collection<Long> trainerIds);
    long countByTrainerId(Long trainerId);
}
