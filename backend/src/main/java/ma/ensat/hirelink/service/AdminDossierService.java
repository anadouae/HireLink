package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.Application;
import ma.ensat.hirelink.model.AuditLog;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.Membership;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.PrepReservation;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.ApplicationRepository;
import ma.ensat.hirelink.repository.AuditLogRepository;
import ma.ensat.hirelink.repository.MembershipRepository;
import ma.ensat.hirelink.repository.PrepReservationRepository;
import ma.ensat.hirelink.repository.UserRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fiche détail d'un compte pour l'administration : identité, statut, formule, candidatures,
 * packs réservés et historique. Les totaux viennent du même périmètre que « /admin/invoices?debtorId= »,
 * donc la fiche et la liste filtrable ne peuvent pas se contredire.
 */
@Service
public class AdminDossierService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final int HISTORY_LIMIT = 30;

    private final UserRepository users;
    private final ApplicationRepository applications;
    private final MembershipRepository memberships;
    private final PrepReservationRepository reservations;
    private final AuditLogRepository auditLogs;
    private final PaymentService payments;

    public AdminDossierService(UserRepository users, ApplicationRepository applications,
                               MembershipRepository memberships, PrepReservationRepository reservations,
                               AuditLogRepository auditLogs, PaymentService payments) {
        this.users = users;
        this.applications = applications;
        this.memberships = memberships;
        this.reservations = reservations;
        this.auditLogs = auditLogs;
        this.payments = payments;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> dossier(User admin, Long userId) {
        if (admin == null || admin.getRole() != Role.ADMINISTRATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé à l'administration.");
        }
        User target = users.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Compte introuvable"));
        List<Application> apps = applications.findByCandidateIdOrderBySubmittedAtDescIdDesc(target.getId());
        List<PrepReservation> packs = reservations.findByCandidateIdOrderByCreatedAtDesc(target.getId());
        Membership primary = primaryMembership(target.getId());
        Organization org = primary == null ? null : primary.getOrganization();
        Map<String, Object> billing = payments.userBilling(target);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("identity", identity(target, primary, org));
        out.put("billing", billing);
        out.put("organizationBilling", org == null ? null : payments.orgBilling(org));
        out.put("applications", appRows(apps));
        out.put("reservations", reservationRows(packs));
        out.put("history", historyRows(target.getId()));
        out.put("counts", counts(apps.size(), packs.size(), billing));
        return out;
    }

    private static Map<String, Object> counts(int apps, int packs, Map<String, Object> billing) {
        Object invoices = billing.get("invoiceCount");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("applications", apps);
        out.put("reservations", packs);
        out.put("invoices", invoices instanceof Number n ? n.intValue() : 0);
        return out;
    }

    private Map<String, Object> identity(User target, Membership primary, Organization org) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", target.getId());
        row.put("fullName", target.getFullName());
        row.put("email", target.getEmail());
        row.put("role", target.getRole().name());
        row.put("roleLabel", roleLabel(target.getRole()));
        row.put("active", target.isActive());
        row.put("demo", target.isDemo());
        row.put("statusLabel", target.isActive() ? "Actif" : "Désactivé");
        row.put("emailVerified", target.isEmailVerified());
        row.put("mustSetPassword", target.isMustSetPassword());
        row.put("city", target.getCity() == null ? "" : target.getCity());
        row.put("phone", target.getPhone() == null ? "" : target.getPhone());
        row.put("createdAt", target.getCreatedAt() == null ? "" : target.getCreatedAt().toString());
        row.put("createdAtText", text(target.getCreatedAt()));
        row.put("orgId", org == null ? null : org.getId());
        row.put("orgName", org == null ? "" : org.getName());
        row.put("orgRole", primary == null ? null : primary.getOrgRole().name());
        row.put("orgRoleLabel", primary == null ? "" : primary.getOrgRole().libelleFr());
        row.put("invoiceFiltersUrl", "/admin/invoices?debtorId=" + target.getId());
        return row;
    }

    private List<Map<String, Object>> appRows(List<Application> apps) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Application a : apps) {
            JobOffer offer = a.getJobOffer();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", a.getId());
            row.put("offerId", offer == null ? null : offer.getId());
            row.put("offerTitle", offer == null ? "Offre supprimée" : offer.getTitle());
            row.put("organization", offer == null || offer.getOrganization() == null
                    ? "compte individuel" : offer.getOrganization().getName());
            row.put("status", a.getStatus() == null ? "" : a.getStatus().name());
            row.put("submittedAt", a.getSubmittedAt() == null ? "" : a.getSubmittedAt().toString());
            row.put("submittedAtText", text(a.getSubmittedAt()));
            rows.add(row);
        }
        return rows;
    }

    /** Packs réservés : aucun document ni coordinateur bancaire n'est exposé ici. */
    private List<Map<String, Object>> reservationRows(List<PrepReservation> packs) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (PrepReservation r : packs) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", r.getId());
            row.put("packCode", r.getPack() == null ? "" : r.getPack().getCode());
            row.put("packLabel", r.getPack() == null ? "Pack" : r.getPack().getLabel());
            row.put("status", r.getStatus());
            row.put("paymentStatus", r.getPaymentStatus());
            row.put("amountTtc", r.getAmountTtc());
            row.put("trainer", r.getTrainer() == null ? "" : r.getTrainer().getFullName());
            row.put("createdAt", r.getCreatedAt() == null ? "" : r.getCreatedAt().toString());
            row.put("createdAtText", text(r.getCreatedAt()));
            row.put("scheduledAtText", text(r.getScheduledAt()));
            row.put("sessionsDone", r.getSessionsDone());
            row.put("paymentRef", r.getPaymentRef() == null ? "" : r.getPaymentRef());
            rows.add(row);
        }
        return rows;
    }

    private List<Map<String, Object>> historyRows(Long userId) {
        List<AuditLog> logs = auditLogs.historyOf(userId, String.valueOf(userId), PageRequest.of(0, HISTORY_LIMIT));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (AuditLog a : logs) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", a.getId());
            row.put("action", a.getAction());
            row.put("actor", a.getActorEmail() == null ? "système" : a.getActorEmail());
            row.put("self", userId.equals(a.getActorUserId()));
            row.put("detail", a.getDetail() == null ? "" : a.getDetail());
            row.put("success", a.isSuccess());
            row.put("createdAtText", text(a.getCreatedAt()));
            rows.add(row);
        }
        return rows;
    }

    /** L'appartenance affichée est celle du rôle le plus élevé, comme dans la liste des comptes. */
    private Membership primaryMembership(Long userId) {
        Membership best = null;
        for (Membership m : memberships.findByUserIdAndActiveTrue(userId)) {
            if (m.getOrganization() == null) continue;
            if (best == null || m.getOrgRole().ordinal() < best.getOrgRole().ordinal()) best = m;
        }
        return best;
    }

    private static String roleLabel(Role role) {
        if (role == null) return "";
        switch (role) {
            case CANDIDAT: return "Candidat";
            case RECRUTEUR: return "Recruteur";
            case ADMINISTRATEUR: return "Administrateur";
            case FORMATEUR: return "Formateur";
            default: return role.name();
        }
    }

    private static String text(java.time.Instant instant) {
        if (instant == null) return "";
        return DAY.format(instant.atZone(BusinessTime.ZONE));
    }
}
