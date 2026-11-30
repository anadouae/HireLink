package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.CandidateCv;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CandidateCvRepository extends JpaRepository<CandidateCv, Long> {
    List<CandidateCv> findByUserIdOrderByPrimaryDescCreatedAtDesc(Long userId);
    Optional<CandidateCv> findByIdAndUserId(Long id, Long userId);
    Optional<CandidateCv> findFirstByUserIdAndPrimaryTrue(Long userId);
    Optional<CandidateCv> findFirstByUserIdAndStorageName(Long userId, String storageName);
    long countByUserId(Long userId);
}
