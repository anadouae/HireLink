package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.Trainer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TrainerRepository extends JpaRepository<Trainer, Long> {
    List<Trainer> findByActiveTrueOrderByFullNameAsc();
    List<Trainer> findAllByOrderByFullNameAsc();
    Optional<Trainer> findByUser_Id(Long userId);
}
