package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.PrepPack;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PrepPackRepository extends JpaRepository<PrepPack, Long> {
    List<PrepPack> findByActiveTrueOrderBySortOrderAsc();
    List<PrepPack> findAllByOrderBySortOrderAsc();
    Optional<PrepPack> findByCodeIgnoreCase(String code);
    boolean existsByCodeIgnoreCase(String code);
}
