package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.ExpertWeeklyHours;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ExpertWeeklyHoursRepository extends JpaRepository<ExpertWeeklyHours, Long> {
    List<ExpertWeeklyHours> findByTrainerIdOrderByDayOfWeekAscStartMinuteAsc(Long trainerId);
    void deleteByTrainerId(Long trainerId);
}
