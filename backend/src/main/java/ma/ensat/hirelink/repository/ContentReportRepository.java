package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.ContentReport;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;

public interface ContentReportRepository extends JpaRepository<ContentReport, Long> {

    @Query("SELECT r FROM ContentReport r JOIN FETCH r.reporter ORDER BY r.createdAt DESC")
    List<ContentReport> findAllFetched();

    boolean existsByReservationIdAndStatusIn(Long reservationId, Collection<String> statuses);

    boolean existsByTargetTypeAndTargetKeyAndReporterIdAndStatusIn(String type, String key, Long reporterId, Collection<String> statuses);

    List<ContentReport> findByReporterIdOrderByCreatedAtDesc(Long reporterId);
}
