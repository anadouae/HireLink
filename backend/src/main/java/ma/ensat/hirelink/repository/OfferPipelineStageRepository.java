package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.OfferPipelineStage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface OfferPipelineStageRepository extends JpaRepository<OfferPipelineStage, Long> {
    List<OfferPipelineStage> findByJobOfferIdAndActiveTrueOrderByPositionIndexAsc(Long jobOfferId);
    List<OfferPipelineStage> findByJobOfferIdOrderByPositionIndexAsc(Long jobOfferId);
    Optional<OfferPipelineStage> findByIdAndJobOfferIdAndActiveTrue(Long id, Long jobOfferId);
    Optional<OfferPipelineStage> findByJobOfferIdAndSystemCodeAndActiveTrue(Long jobOfferId, String systemCode);
    long countByJobOfferIdAndActiveTrue(Long jobOfferId);
}
