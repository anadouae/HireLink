package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.ApplicationQuestionAnswer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ApplicationQuestionAnswerRepository extends JpaRepository<ApplicationQuestionAnswer, Long> {
    List<ApplicationQuestionAnswer> findByApplicationIdOrderByIdAsc(Long applicationId);
    List<ApplicationQuestionAnswer> findByApplicationIdInOrderByApplicationIdAscIdAsc(Collection<Long> applicationIds);
    void deleteByApplicationId(Long applicationId);
}
