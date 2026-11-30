package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.PrepEarning;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PrepEarningRepository extends JpaRepository<PrepEarning, Long> {
    Optional<PrepEarning> findByReservationId(Long reservationId);
    List<PrepEarning> findByTrainerIdOrderByCreatedAtDesc(Long trainerId);
    List<PrepEarning> findAllByOrderByCreatedAtDesc();
}
