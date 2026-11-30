package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.ExternalSyncRun;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;

public interface ExternalSyncRunRepository extends JpaRepository<ExternalSyncRun, Long> {
    Optional<ExternalSyncRun> findFirstBySourceOrderByFinishedAtDesc(String source);

    @Query("SELECT MAX(r.finishedAt) FROM ExternalSyncRun r")
    Optional<Instant> findLatestFinishedAt();
}
