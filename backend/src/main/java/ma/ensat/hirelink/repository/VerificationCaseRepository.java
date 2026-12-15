package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.VerificationCase;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface VerificationCaseRepository extends JpaRepository<VerificationCase, Long> {
    Optional<VerificationCase> findByUserIdAndCaseType(Long userId, String caseType);
    Optional<VerificationCase> findByTrainerIdAndCaseType(Long trainerId, String caseType);
    List<VerificationCase> findAllByOrderByUpdatedAtDesc();
    List<VerificationCase> findByStatusOrderBySubmittedAtAsc(String status);
    List<VerificationCase> findByCaseTypeOrderByUpdatedAtDesc(String caseType);
    long countByStatus(String status);
}
