package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.OrganizationDepartment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface OrganizationDepartmentRepository extends JpaRepository<OrganizationDepartment, Long> {
    List<OrganizationDepartment> findByOrganizationIdAndActiveTrueOrderByNameAsc(Long organizationId);
    List<OrganizationDepartment> findByOrganizationIdOrderByNameAsc(Long organizationId);
    Optional<OrganizationDepartment> findByIdAndOrganizationId(Long id, Long organizationId);
    boolean existsByOrganizationIdAndNameIgnoreCaseAndActiveTrue(Long organizationId, String name);
}
