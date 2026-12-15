package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.VerificationSpecialty;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface VerificationSpecialtyRepository extends JpaRepository<VerificationSpecialty, Long> {
    List<VerificationSpecialty> findByTrainerIdOrderBySpecialtyCodeAsc(Long trainerId);
    Optional<VerificationSpecialty> findByTrainerIdAndSpecialtyCode(Long trainerId, String specialtyCode);
    Optional<VerificationSpecialty> findByIdAndTrainerId(Long id, Long trainerId);
    long countByTrainerIdAndStatus(Long trainerId, String status);
    List<VerificationSpecialty> findByTrainerIdAndStatus(Long trainerId, String status);
}
