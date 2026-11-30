package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.ExpertRating;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ExpertRatingRepository extends JpaRepository<ExpertRating, Long> {
    Optional<ExpertRating> findByReservationId(Long reservationId);
    List<ExpertRating> findByReservationIdIn(Collection<Long> reservationIds);
    List<ExpertRating> findByTrainerIdOrderByCreatedAtDesc(Long trainerId);
    List<ExpertRating> findByTrainerIdInAndHiddenFalse(Collection<Long> trainerIds);
    List<ExpertRating> findAllByOrderByCreatedAtDesc();
}
