package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.ExpertAccessToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;

public interface ExpertAccessTokenRepository extends JpaRepository<ExpertAccessToken, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM ExpertAccessToken t WHERE t.tokenHash = :hash")
    Optional<ExpertAccessToken> findForUpdate(@Param("hash") String hash);

    @Modifying
    @Query("UPDATE ExpertAccessToken t SET t.revokedAt = :now WHERE t.trainerId = :trainerId AND t.usedAt IS NULL AND t.revokedAt IS NULL")
    int revokeOpen(@Param("trainerId") Long trainerId, @Param("now") Instant now);
}
