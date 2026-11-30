package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.ExpertSkill;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ExpertSkillRepository extends JpaRepository<ExpertSkill, Long> {
    List<ExpertSkill> findByTrainerIdOrderBySortOrderAsc(Long trainerId);
    List<ExpertSkill> findByTrainerIdIn(Collection<Long> trainerIds);
    void deleteByTrainerId(Long trainerId);
}
