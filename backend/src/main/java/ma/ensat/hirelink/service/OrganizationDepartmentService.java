package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.*;
import ma.ensat.hirelink.repository.OrganizationDepartmentRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class OrganizationDepartmentService {

    private final OrganizationDepartmentRepository departments;
    private final OrganizationService organizations;

    public OrganizationDepartmentService(OrganizationDepartmentRepository departments,
                                         OrganizationService organizations) {
        this.departments = departments;
        this.organizations = organizations;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listMine(User actor) {
        Membership m = organizations.requireMembership(actor);
        return departments.findByOrganizationIdAndActiveTrueOrderByNameAsc(m.getOrganization().getId())
                .stream().map(this::toMap).toList();
    }

    @Transactional
    public Map<String, Object> create(User actor, String name) {
        Membership m = requireOwner(actor);
        String clean = cleanName(name);
        if (departments.existsByOrganizationIdAndNameIgnoreCaseAndActiveTrue(m.getOrganization().getId(), clean)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce département existe déjà");
        }
        OrganizationDepartment d = new OrganizationDepartment();
        d.setOrganization(m.getOrganization());
        d.setName(clean);
        d.setActive(true);
        return toMap(departments.save(d));
    }

    @Transactional
    public Map<String, Object> rename(User actor, Long id, String name) {
        Membership m = requireOwner(actor);
        OrganizationDepartment d = departments.findByIdAndOrganizationId(id, m.getOrganization().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Département introuvable"));
        String clean = cleanName(name);
        if (!clean.equalsIgnoreCase(d.getName())
                && departments.existsByOrganizationIdAndNameIgnoreCaseAndActiveTrue(m.getOrganization().getId(), clean)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce département existe déjà");
        }
        d.setName(clean);
        return toMap(departments.save(d));
    }

    @Transactional
    public Map<String, Object> deactivate(User actor, Long id) {
        Membership m = requireOwner(actor);
        OrganizationDepartment d = departments.findByIdAndOrganizationId(id, m.getOrganization().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Département introuvable"));
        d.setActive(false);
        departments.save(d);
        return Map.of("status", "DELETED", "id", id);
    }

    @Transactional(readOnly = true)
    public OrganizationDepartment requireForOrg(Long departmentId, Organization org) {
        if (departmentId == null) return null;
        if (org == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Organisation requise pour un département");
        }
        OrganizationDepartment d = departments.findByIdAndOrganizationId(departmentId, org.getId())
                .filter(OrganizationDepartment::isActive)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Département introuvable pour cette entreprise"));
        return d;
    }

    private Membership requireOwner(User actor) {
        Membership m = organizations.requireMembership(actor);
        if (actor.getRole() != Role.ADMINISTRATEUR && m.getOrgRole() != OrgRole.OWNER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Seuls les propriétaires peuvent gérer les départements");
        }
        return m;
    }

    private static String cleanName(String name) {
        if (name == null || name.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nom de département requis");
        }
        String t = name.trim();
        if (t.length() > 80) t = t.substring(0, 80);
        return t;
    }

    private Map<String, Object> toMap(OrganizationDepartment d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("name", d.getName());
        m.put("organizationId", d.getOrganization().getId());
        m.put("active", d.isActive());
        return m;
    }
}
