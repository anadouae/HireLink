package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.ExpertBlockedDay;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ExpertBlockedDayRepository extends JpaRepository<ExpertBlockedDay, Long> {
    List<ExpertBlockedDay> findByTrainerIdAndDayGreaterThanEqualOrderByDayAsc(Long trainerId, LocalDate from);
    List<ExpertBlockedDay> findByTrainerIdAndDayBetween(Long trainerId, LocalDate from, LocalDate to);
    Optional<ExpertBlockedDay> findByTrainerIdAndDay(Long trainerId, LocalDate day);
}
