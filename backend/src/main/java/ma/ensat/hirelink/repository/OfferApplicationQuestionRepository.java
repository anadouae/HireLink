package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.OfferApplicationQuestion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface OfferApplicationQuestionRepository extends JpaRepository<OfferApplicationQuestion, Long> {
    List<OfferApplicationQuestion> findByJobOfferIdAndActiveTrueOrderByPositionIndexAsc(Long jobOfferId);
    List<OfferApplicationQuestion> findByJobOfferIdOrderByPositionIndexAsc(Long jobOfferId);
    List<OfferApplicationQuestion> findByJobOfferIdInAndActiveTrue(Collection<Long> jobOfferIds);
    void deleteByJobOfferId(Long jobOfferId);
}
