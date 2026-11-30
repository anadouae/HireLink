package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.PrepAvailability;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PrepAvailabilityRepository extends JpaRepository<PrepAvailability, Long> {
    List<PrepAvailability> findByReservationIdOrderByStartsAtAsc(Long reservationId);
    long countByReservationId(Long reservationId);
}
