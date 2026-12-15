package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.dto.ApiDtos;
import ma.ensat.hirelink.model.ApplicationStatus;
import ma.ensat.hirelink.model.Membership;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.model.BillingInvoice;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.repository.AuditLogRepository;
import ma.ensat.hirelink.repository.AiUsageLogRepository;
import ma.ensat.hirelink.service.AuditService;
import ma.ensat.hirelink.service.AiCreditService;
import ma.ensat.hirelink.service.JobOfferService;
import ma.ensat.hirelink.service.SessionService;
import ma.ensat.hirelink.service.BillingCatalogService;
import ma.ensat.hirelink.service.CompanyVerificationService;
import ma.ensat.hirelink.service.EventNotifier;
import ma.ensat.hirelink.service.OrganizationService;
import ma.ensat.hirelink.service.PaymentService;
import ma.ensat.hirelink.repository.ApplicationRepository;
import ma.ensat.hirelink.repository.BillingInvoiceRepository;
import ma.ensat.hirelink.repository.JobOfferRepository;
import ma.ensat.hirelink.repository.MembershipRepository;
import ma.ensat.hirelink.repository.OrganizationRepository;
import ma.ensat.hirelink.repository.UserRepository;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMINISTRATEUR')")
@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "Administration", description = "Pilotage de la plateforme : utilisateurs, organisations, contenu et statistiques.")
public class AdminController {

    private final UserRepository userRepository;
    private final JobOfferRepository jobOfferRepository;
    private final ApplicationRepository applicationRepository;
    private final OrganizationRepository organizationRepository;
    private final MembershipRepository membershipRepository;
    private final BillingCatalogService billingCatalogService;
    private final CompanyVerificationService companyVerificationService;
    private final BillingInvoiceRepository billingInvoiceRepository;
    private final EventNotifier eventNotifier;
    private final OrganizationService organizationService;
    private final AuditService audit;
    private final SessionService sessionService;
    private final AuditLogRepository auditLogRepository;
    private final AiUsageLogRepository aiUsageLogRepository;
    private final AiCreditService aiCreditService;
    private final JobOfferService jobOfferService;
    private final PaymentService paymentService;
    private final ma.ensat.hirelink.service.AdminInsightsService insights;
    private final ma.ensat.hirelink.service.AdminOrganizationService orgAdmin;
    private final ma.ensat.hirelink.service.AdminDossierService dossierService;
    private final ma.ensat.hirelink.service.HttpLlmProvider llmProvider;

    public AdminController(
            UserRepository userRepository,
            JobOfferRepository jobOfferRepository,
            ApplicationRepository applicationRepository,
            OrganizationRepository organizationRepository,
            MembershipRepository membershipRepository,
            BillingCatalogService billingCatalogService,
            CompanyVerificationService companyVerificationService,
            BillingInvoiceRepository billingInvoiceRepository,
            EventNotifier eventNotifier,
            OrganizationService organizationService,
            AuditService audit,
            SessionService sessionService,
            AuditLogRepository auditLogRepository,
            AiUsageLogRepository aiUsageLogRepository,
            AiCreditService aiCreditService,
            JobOfferService jobOfferService,
            PaymentService paymentService,
            ma.ensat.hirelink.service.AdminInsightsService insights,
            ma.ensat.hirelink.service.AdminOrganizationService orgAdmin,
            ma.ensat.hirelink.service.AdminDossierService dossierService,
            ma.ensat.hirelink.service.HttpLlmProvider llmProvider
    ) {
        this.llmProvider = llmProvider;
        this.insights = insights;
        this.orgAdmin = orgAdmin;
        this.dossierService = dossierService;
        this.audit = audit;
        this.sessionService = sessionService;
        this.auditLogRepository = auditLogRepository;
        this.aiUsageLogRepository = aiUsageLogRepository;
        this.aiCreditService = aiCreditService;
        this.jobOfferService = jobOfferService;
        this.paymentService = paymentService;
        this.organizationService = organizationService;
        this.eventNotifier = eventNotifier;
        this.userRepository = userRepository;
        this.jobOfferRepository = jobOfferRepository;
        this.applicationRepository = applicationRepository;
        this.organizationRepository = organizationRepository;
        this.membershipRepository = membershipRepository;
        this.billingCatalogService = billingCatalogService;
        this.companyVerificationService = companyVerificationService;
        this.billingInvoiceRepository = billingInvoiceRepository;
    }

    @Operation(summary = "Stats")
    @GetMapping("/stats")
    public ApiDtos.AdminStats stats(@AuthenticationPrincipal User user) {
        requireAdmin(user);
        return new ApiDtos.AdminStats(
                userRepository.count(),
                userRepository.countByRole(Role.CANDIDAT),
                userRepository.countByRole(Role.RECRUTEUR),
                jobOfferRepository.count(),
                applicationRepository.count(),
                jobOfferRepository.countByPublishedTrue()
        );
    }

    @Operation(summary = "Charts", description = "Répartition des candidatures et encaissements mensuels. months = nombre de mois retournés (1 à 24).")
    @GetMapping("/charts")
    public Map<String, Object> charts(@AuthenticationPrincipal User user,
                                      @RequestParam(defaultValue = "12") String months) {
        requireAdmin(user);
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (ApplicationStatus status : ApplicationStatus.values()) {
            byStatus.put(status.name(), applicationRepository.countByStatus(status));
        }
        int span = ma.ensat.hirelink.service.InvoiceFilters.count(months, 12, "nombre de mois");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("applicationsByStatus", byStatus);
        body.put("months", span);
        body.put("revenueByMonth", paymentService.revenueByMonth(span));
        return body;
    }

    /** Tableau de bord : revenus, répartition des formules, comptes, inscriptions et actions en attente. */
    @Operation(summary = "Overview")
    @GetMapping("/overview")
    public Map<String, Object> overview(@AuthenticationPrincipal User user,
                                        @RequestParam(defaultValue = "week") String granularity) {
        requireAdmin(user);
        return insights.overview(granularity);
    }

    @Operation(summary = "Users")
    @GetMapping("/users")
    public List<Map<String, Object>> users(@AuthenticationPrincipal User user) {
        requireAdmin(user);
        Map<Long, ma.ensat.hirelink.model.Membership> memberOf = new java.util.HashMap<>();
        for (ma.ensat.hirelink.model.Membership m : membershipRepository.findAllActiveWithOrganization()) {
            memberOf.merge(m.getUser().getId(), m, (a, b) -> a.getOrgRole().ordinal() <= b.getOrgRole().ordinal() ? a : b);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (User u : userRepository.findAll()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", u.getId());
            row.put("email", u.getEmail());
            row.put("fullName", u.getFullName());
            row.put("role", u.getRole().name());
            row.put("active", u.isActive());
            row.put("demo", u.isDemo());
            row.put("mustSetPassword", u.isMustSetPassword());
            row.put("emailVerified", u.isEmailVerified());
            ma.ensat.hirelink.model.Membership m = memberOf.get(u.getId());
            row.put("orgRole", m == null ? null : m.getOrgRole().name());
            row.put("orgId", m == null ? null : m.getOrganization().getId());
            row.put("orgName", m == null ? null : m.getOrganization().getName());
            row.put("createdAt", u.getCreatedAt() == null ? "" : u.getCreatedAt().toString());
            rows.add(row);
        }
        return rows;
    }

    @Operation(summary = "Toggle active")
    @PatchMapping("/users/{id}/active")
    public Map<String, Object> toggleActive(
            @AuthenticationPrincipal User admin,
            @PathVariable Long id,
            @RequestBody Map<String, Boolean> body
    ) {
        requireAdmin(admin);
        User u = userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Compte introuvable"));
        boolean active = Boolean.TRUE.equals(body.get("active"));
        if (!active && u.getId().equals(admin.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vous ne pouvez pas désactiver votre propre compte");
        }
        u.setActive(active);
        userRepository.save(u);
        if (!active) {
            sessionService.revokeAll(u.getId(), "ACCOUNT_SUSPENDED", null);
        }
        audit.ok(active ? "USER_REACTIVATED" : "USER_SUSPENDED", admin, "USER", u.getId(), u.getEmail());
        return Map.of("id", u.getId(), "active", u.isActive());
    }

    /**
     * Fiche détail d'un compte : identité, statut, formule, candidatures, packs réservés,
     * historique. Les factures elles-mêmes restent dans « /admin/invoices?debtorId= » pour y mettre des filtres.
     */
    @Operation(summary = "Dossier d'un compte", description = "Réservé à l'administration : aucune donnée bancaire ni document personnel.")
    @GetMapping("/users/{id}/dossier")
    @Transactional(readOnly = true)
    public Map<String, Object> userDossier(@AuthenticationPrincipal User admin, @PathVariable Long id) {
        requireAdmin(admin);
        User target = userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Compte introuvable"));
        Map<String, Object> dossier = dossierService.dossier(admin, id);
        audit.ok("USER_DOSSIER_READ", admin, "USER", target.getId(), target.getEmail());
        return dossier;
    }


    /**
     * Journal d'audit filtré côté serveur : actions (liste séparée par des virgules), période du/au
     * (jours locaux, fin incluse), recherche sur le compte ou le détail, résultat. Paginé.
     */
    @Operation(summary = "Audit log")
    @GetMapping("/audit")
    public Map<String, Object> auditLog(
            @AuthenticationPrincipal User user,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String actions,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String result,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size
    ) {
        requireAdmin(user);
        int safe = Math.min(100, Math.max(1, size));
        var pageable = org.springframework.data.domain.PageRequest.of(Math.max(0, page), safe);
        var rows = searchAudit(action, actions, from, to, q, result, pageable);
        List<Map<String, Object>> out = new ArrayList<>();
        for (var a : rows.getContent()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", a.getId());
            m.put("at", a.getCreatedAt().toString());
            m.put("actor", a.getActorEmail());
            m.put("actorRole", a.getActorRole());
            m.put("action", a.getAction());
            m.put("target", a.getTargetType() == null ? null : a.getTargetType() + ":" + a.getTargetId());
            m.put("ip", a.getIp());
            m.put("success", a.isSuccess());
            m.put("detail", a.getDetail());
            out.add(m);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("rows", out);
        body.put("total", rows.getTotalElements());
        body.put("page", rows.getNumber());
        body.put("size", safe);
        body.put("pages", rows.getTotalPages());
        return body;
    }

    private org.springframework.data.domain.Page<ma.ensat.hirelink.model.AuditLog> searchAudit(
            String action, String actions, String from, String to, String q, String result,
            org.springframework.data.domain.Pageable pageable) {
        java.util.Set<String> codes = new java.util.LinkedHashSet<>();
        if (action != null && !action.isBlank()) codes.add(action.trim());
        if (actions != null && !actions.isBlank()) {
            for (String c : actions.split(",")) if (!c.isBlank()) codes.add(c.trim());
        }
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase() + "%";
        Boolean success = "ok".equalsIgnoreCase(result) ? Boolean.TRUE : "fail".equalsIgnoreCase(result) ? Boolean.FALSE : null;
        return auditLogRepository.search(codes.isEmpty(), codes.isEmpty() ? List.of("-") : codes,
                AdminDates.dayStart(from), AdminDates.dayEndExclusive(to), like, success, pageable);
    }

    @Operation(summary = "Organizations")
    @GetMapping("/organizations")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> organizations(@AuthenticationPrincipal User user) {
        requireAdmin(user);
        // Une requête par table, pas une par entreprise : la liste reste rapide avec beaucoup d'entreprises.
        Map<Long, List<Membership>> membersByOrg = new java.util.HashMap<>();
        for (Membership m : membershipRepository.findAllActiveWithOrganization()) {
            membersByOrg.computeIfAbsent(m.getOrganization().getId(), k -> new ArrayList<>()).add(m);
        }
        Map<Long, Integer> offersByRecruiter = new java.util.HashMap<>();
        for (JobOffer o : jobOfferRepository.findAllWithRecruiter()) {
            if (o.getRecruiter() != null) offersByRecruiter.merge(o.getRecruiter().getId(), 1, Integer::sum);
        }
        return organizationRepository.findAllWithOwner().stream()
                .map(org -> orgSummary(org, membersByOrg.getOrDefault(org.getId(), List.of()), offersByRecruiter))
                .toList();
    }

    @Operation(summary = "Organization")
    @GetMapping("/organizations/{id}")
    @Transactional(readOnly = true)
    public Map<String, Object> organization(@AuthenticationPrincipal User user, @PathVariable Long id) {
        requireAdmin(user);
        Organization org = organizationRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Entreprise introuvable"));
        Map<String, Object> body = orgSummary(org);
        List<Map<String, Object>> members = new ArrayList<>();
        for (Membership m : membershipRepository.findByOrganizationIdAndActiveTrue(org.getId())) {
            User member = m.getUser();
            members.add(Map.of(
                    "userId", member.getId(),
                    "fullName", member.getFullName(),
                    "email", member.getEmail(),
                    "role", m.getOrgRole().name(),
                    "active", member.isActive()
            ));
        }
        body.put("members", members);
        body.put("billing", paymentService.orgBilling(org));
        return body;
    }

    @Operation(summary = "Update organization")
    @PatchMapping("/organizations/{id}")
    @Transactional
    public Map<String, Object> updateOrganization(
            @AuthenticationPrincipal User admin,
            @PathVariable Long id,
            @RequestBody Map<String, Object> body
    ) {
        requireAdmin(admin);
        Organization org = organizationRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Entreprise introuvable"));
        if (body.containsKey("verified")) {
            // Le badge se décide par le dossier de vérification. L'administration peut seulement le retirer.
            if (Boolean.TRUE.equals(body.get("verified"))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "La vérification se décide par le dossier du centre de vérification. Vous pouvez seulement retirer un badge.");
            }
            boolean verified = false;
            companyVerificationService.revokeByAdmin(org);
            audit.ok("ORG_VERIFICATION_REMOVED", admin, "ORGANIZATION", org.getId(), org.getName());
            for (Membership m : membershipRepository.findByOrganizationIdAndActiveTrue(org.getId())) {
                if (m.getUser().getRole() == Role.RECRUTEUR) {
                    m.getUser().setCompanyVerified(verified);
                    m.getUser().setVerificationStatus(org.getVerificationStatus());
                    m.getUser().setCompany(org.getName());
                    m.getUser().setCompanyIce(org.getIce());
                }
            }
            for (Membership m : membershipRepository.findByOrganizationIdAndActiveTrue(org.getId())) {
                eventNotifier.organizationDecision(org, verified, m.getUser().getId());
            }
        }
        if (body.get("planTier") != null) {
            PlanTier requested = parseTier(String.valueOf(body.get("planTier")));
            if (requested != org.getPlanTier()) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Une formule payante s’active après le paiement de la facture par le créateur de l’espace. L’administration ne modifie pas la formule.");
            }
        }
        organizationRepository.save(org);
        return orgSummary(org);
    }

    /** Relance le contrôle (e-mail du créateur) d'une entreprise sans dossier ; un dossier existant fait foi. */
    @Operation(summary = "Recheck organization")
    @PostMapping("/organizations/{id}/recheck")
    @Transactional
    public Map<String, Object> recheckOrganization(@AuthenticationPrincipal User admin, @PathVariable Long id) {
        requireAdmin(admin);
        Organization org = organizationRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Entreprise introuvable"));
        org = organizationService.recheckByAdmin(org);
        for (Membership m : membershipRepository.findByOrganizationIdAndActiveTrue(org.getId())) {
            if (m.getUser().getRole() == Role.RECRUTEUR) {
                m.getUser().setCompanyVerified(org.isVerified());
                m.getUser().setVerificationStatus(org.getVerificationStatus());
            }
        }
        audit.ok("ORG_VERIFICATION_RECHECKED", admin, "ORGANIZATION", org.getId(), org.getName() + (org.isVerified() ? " · vérifiée" : " · non vérifiée"));
        return orgSummary(org);
    }

    /** Désactive (active=false) ou réactive (active=true) une entreprise. */
    @Operation(summary = "Set organization active")
    @PatchMapping("/organizations/{id}/active")
    @Transactional
    public Map<String, Object> setOrganizationActive(
            @AuthenticationPrincipal User admin,
            @PathVariable Long id,
            @RequestBody Map<String, Boolean> body
    ) {
        requireAdmin(admin);
        boolean active = Boolean.TRUE.equals(body.get("active"));
        Organization org = active ? orgAdmin.reactivate(admin, id) : orgAdmin.deactivate(admin, id);
        return orgSummary(organizationRepository.findById(org.getId()).orElse(org));
    }

    /** Retire une entreprise : plus d'accès ni d'offres en ligne ; factures et historique conservés. */
    @Operation(summary = "Remove organization")
    @DeleteMapping("/organizations/{id}")
    public Map<String, Object> removeOrganization(@AuthenticationPrincipal User admin, @PathVariable Long id) {
        requireAdmin(admin);
        Organization org = orgAdmin.remove(admin, id);
        return Map.of("id", org.getId(), "removed", true);
    }

    @Operation(summary = "Lister les factures", description = "Mêmes filtres que les espaces privés : période, statut, type, formule, compte, entreprise, recherche, tri, pagination.")
    @GetMapping("/invoices")
    @Transactional(readOnly = true)
    public Map<String, Object> invoices(
            @AuthenticationPrincipal User user,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String plan,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String page,
            @RequestParam(required = false) String size,
            @RequestParam(required = false) String debtorId,
            @RequestParam(required = false) String organizationId,
            @RequestParam(required = false) String audience
    ) {
        requireAdmin(user);
        return paymentService.listAll(ma.ensat.hirelink.service.InvoiceFilters.of(
                from, to, status, type, plan, q, sort, page, size, debtorId, organizationId, audience));
    }

    @Operation(summary = "Invoice pdf")
    @GetMapping("/invoices/{id}/pdf")
    public org.springframework.http.ResponseEntity<byte[]> invoicePdf(@AuthenticationPrincipal User admin, @PathVariable Long id) {
        requireAdmin(admin);
        byte[] body = paymentService.pdf(admin, id);
        return org.springframework.http.ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"facture-" + id + ".pdf\"")
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .body(body);
    }

    /* ---------------------------------------------------------------- offres */

    /** Toutes les offres de la plateforme, avec leur état et le nombre de dossiers. Période = jours locaux, fin incluse. */
    @Operation(summary = "Offers", description = "from / to (AAAA-MM-JJ) filtrent la date de création de l'annonce ; sans borne, toutes les offres.")
    @GetMapping("/offers")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> offers(@AuthenticationPrincipal User admin,
                                            @RequestParam(required = false) String from,
                                            @RequestParam(required = false) String to) {
        requireAdmin(admin);
        Instant fromAt = AdminDates.dayStart(from);
        Instant toAt = AdminDates.dayEndExclusive(to);
        Map<Long, Integer> apps = applicationsByOffer();
        Map<Long, String> orgNames = orgNamesByRecruiter();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (JobOffer o : jobOfferRepository.findAdminRange(fromAt, toAt)) {
            rows.add(offerRow(o, apps.getOrDefault(o.getId(), 0), orgNames));
        }
        rows.sort((a, b) -> Long.compare(((Number) b.get("id")).longValue(), ((Number) a.get("id")).longValue()));
        return rows;
    }

    @Operation(summary = "Suspend offer")
    @PostMapping("/offers/{id}/suspend")
    public ApiDtos.JobOfferResponse suspendOffer(
            @AuthenticationPrincipal User admin,
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body
    ) {
        requireAdmin(admin);
        ApiDtos.JobOfferResponse dto = jobOfferService.adminSuspend(admin, id, body == null ? null : body.get("reason"));
        audit.ok("OFFER_SUSPENDED", admin, "OFFER", id, dto.title() + " · " + (body == null ? "" : body.get("reason")));
        return dto;
    }

    @Operation(summary = "Restore offer")
    @PostMapping("/offers/{id}/restore")
    public ApiDtos.JobOfferResponse restoreOffer(@AuthenticationPrincipal User admin, @PathVariable Long id) {
        requireAdmin(admin);
        ApiDtos.JobOfferResponse dto = jobOfferService.adminRestore(admin, id);
        audit.ok("OFFER_RESTORED", admin, "OFFER", id, dto.title());
        return dto;
    }

    @Operation(summary = "Unpublish offer")
    @PostMapping("/offers/{id}/unpublish")
    public ApiDtos.JobOfferResponse unpublishOffer(@AuthenticationPrincipal User admin, @PathVariable Long id) {
        requireAdmin(admin);
        ApiDtos.JobOfferResponse dto = jobOfferService.adminUnpublish(admin, id);
        audit.ok("OFFER_UNPUBLISHED", admin, "OFFER", id, dto.title());
        return dto;
    }

    /* ------------------------------------------------------------------ recherche */

    /** Une seule question, quatre réponses : où chercher quand on ne sait pas quelle entité on a sous les yeux. */
    @Operation(summary = "Rechercher")
    @GetMapping("/search")
    @Transactional(readOnly = true)
    public Map<String, Object> search(@AuthenticationPrincipal User admin, @RequestParam(required = false) String q) {
        requireAdmin(admin);
        String term = q == null ? "" : q.trim();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("term", term);
        if (term.length() < 2) {
            out.put("users", List.of());
            out.put("organizations", List.of());
            out.put("offers", List.of());
            out.put("applications", List.of());
            return out;
        }
        String like = "%" + term.toLowerCase() + "%";
        Map<Long, String> orgNames = orgNamesByRecruiter();

        List<Map<String, Object>> users = new ArrayList<>();
        for (User u : userRepository.findTop10ByFullNameContainingIgnoreCaseOrEmailContainingIgnoreCase(term, term)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", u.getId());
            row.put("fullName", u.getFullName());
            row.put("email", u.getEmail());
            row.put("role", u.getRole().name());
            row.put("active", u.isActive());
            row.put("demo", u.isDemo());
            users.add(row);
        }

        List<Map<String, Object>> orgs = new ArrayList<>();
        for (Organization org : organizationRepository.findTop10ByNameContainingIgnoreCaseOrIceContainingIgnoreCase(term, term)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", org.getId());
            row.put("name", org.getName());
            row.put("ice", org.getIce() == null ? "" : org.getIce());
            row.put("city", org.getCity() == null ? "" : org.getCity());
            row.put("verified", org.isVerified());
            orgs.add(row);
        }

        Map<Long, Integer> apps = applicationsByOffer();
        List<Map<String, Object>> foundOffers = new ArrayList<>();
        for (JobOffer o : jobOfferRepository.findTop10ByTitleContainingIgnoreCaseOrLocationContainingIgnoreCase(term, term)) {
            foundOffers.add(offerRow(o, apps.getOrDefault(o.getId(), 0), orgNames));
        }

        List<Map<String, Object>> foundApps = new ArrayList<>();
        for (ma.ensat.hirelink.model.Application a : applicationRepository.search(like, org.springframework.data.domain.PageRequest.of(0, 10))) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", a.getId());
            row.put("candidateId", a.getCandidate().getId());
            row.put("candidate", a.getCandidate().getFullName());
            row.put("candidateEmail", a.getCandidate().getEmail());
            row.put("offerId", a.getJobOffer().getId());
            row.put("offerTitle", a.getJobOffer().getTitle());
            row.put("status", a.getStatus().name());
            row.put("submittedAt", a.getSubmittedAt() == null ? "" : a.getSubmittedAt().toString());
            foundApps.add(row);
        }

        out.put("users", users);
        out.put("organizations", orgs);
        out.put("offers", foundOffers);
        out.put("applications", foundApps);
        return out;
    }

    /* --------------------------------------------------------------------- export */

    /** Export CSV (séparateur point-virgule, BOM UTF-8) : la copie d'écran du journal ne suffit pas à un auditeur. */
    @Operation(summary = "Export audit")
    @GetMapping(value = "/audit/export", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<String> exportAudit(
            @AuthenticationPrincipal User admin,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String actions,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String result
    ) {
        requireAdmin(admin);
        String filter = action == null || action.isBlank() ? "" : action.trim();
        List<ma.ensat.hirelink.model.AuditLog> rows = searchAudit(action, actions, from, to, q, result,
                org.springframework.data.domain.PageRequest.of(0, 2000)).getContent();
        StringBuilder csv = new StringBuilder("Date;Action;Compte;Cible;IP;Résultat;Détail\n");
        for (var a : rows) {
            csv.append(csvCell(a.getCreatedAt() == null ? "" : a.getCreatedAt().toString())).append(';')
                    .append(csvCell(a.getAction())).append(';')
                    .append(csvCell(a.getActorEmail() == null ? "" : a.getActorEmail())).append(';')
                    .append(csvCell(a.getTargetType() == null ? "" : a.getTargetType() + ":" + a.getTargetId())).append(';')
                    .append(csvCell(a.getIp() == null ? "" : a.getIp())).append(';')
                    .append(csvCell(a.isSuccess() ? "ok" : "échec")).append(';')
                    .append(csvCell(a.getDetail() == null ? "" : a.getDetail())).append('\n');
        }
        boolean period = (from != null && !from.isBlank()) || (to != null && !to.isBlank());
        audit.ok("AUDIT_EXPORTED", admin, "AUDIT_LOG", null, rows.size() + " ligne(s)"
                + (filter.isEmpty() ? "" : " · action=" + filter) + (period ? " · période " + (from == null ? "" : from) + "→" + (to == null ? "" : to) : ""));
        String name = "audit-hirelink-" + java.time.LocalDate.now(AdminDates.ZONE) + (filter.isEmpty() ? "" : "-" + filter.toLowerCase()) + ".csv";
        return ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .contentType(new org.springframework.http.MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
                .body("\uFEFF" + csv);
    }

    private static String csvCell(String raw) {
        String v = raw == null ? "" : raw.replace("\r", " ").replace("\n", " ");
        if (!v.isEmpty() && "=+-@\t".indexOf(v.charAt(0)) >= 0) v = "'" + v;
        if (v.contains(";") || v.contains("\"") || v.startsWith("'")) return '"' + v.replace("\"", "\"\"") + '"';
        return v;
    }

    private Map<Long, Integer> applicationsByOffer() {
        Map<Long, Integer> apps = new LinkedHashMap<>();
        for (Object[] row : applicationRepository.countGroupedByOffer()) {
            if (row[0] != null) apps.put(((Number) row[0]).longValue(), ((Number) row[1]).intValue());
        }
        return apps;
    }

    /** Le nom de l'entreprise vient de l'équipe active ; à défaut, de ce que le recruteur a saisi lui-même. */
    private Map<Long, String> orgNamesByRecruiter() {
        Map<Long, String> names = new LinkedHashMap<>();
        for (Membership m : membershipRepository.findAllActiveWithOrganization()) {
            names.putIfAbsent(m.getUser().getId(), m.getOrganization().getName());
        }
        return names;
    }

    private Map<String, Object> offerRow(JobOffer o, int applications, Map<Long, String> orgNames) {
        User rec = o.getRecruiter();
        String org = rec == null ? "" : orgNames.getOrDefault(rec.getId(), rec.getCompany() == null ? "" : rec.getCompany());
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", o.getId());
        row.put("title", o.getTitle());
        row.put("recruiter", rec == null ? "" : rec.getFullName());
        row.put("recruiterEmail", rec == null ? "" : rec.getEmail());
        row.put("organization", org);
        row.put("location", o.getLocation() == null ? "" : o.getLocation());
        row.put("contractType", o.getContractType() == null ? "" : o.getContractType());
        row.put("published", o.isPublished());
        row.put("suspended", o.isSuspended());
        row.put("closedAt", o.getClosedAt() == null ? "" : o.getClosedAt().toString());
        row.put("archivedAt", o.getArchivedAt() == null ? "" : o.getArchivedAt().toString());
        String reason = o.getQuarantineReason() == null ? "" : o.getQuarantineReason();
        if (reason.startsWith("SUSPENDED_BY_REPORTS")) {
            reason = "Offre suspendue. Consultez l'Aide ou contactez le support : support@hirelink.ma";
        }
        row.put("quarantineReason", reason);
        row.put("applications", applications);
        row.put("deadline", o.getDeadline() == null ? "" : o.getDeadline().toString());
        row.put("createdAt", o.getCreatedAt() == null ? "" : o.getCreatedAt().toString());
        return row;
    }

    @Operation(summary = "Lister les plans accessibles au compte connecté")
    @GetMapping("/plans")
    public List<Map<String, Object>> plans(@AuthenticationPrincipal User user) {
        requireAdmin(user);
        // Les anciennes formules restent en base pour les factures passées, mais ne sont plus listées.
        return billingCatalogService.catalog().stream().map(billingCatalogService::toPlan).toList();
    }

    @Operation(summary = "Update plan")
    @PatchMapping("/plans/{code}")
    public Map<String, Object> updatePlan(
            @AuthenticationPrincipal User admin,
            @PathVariable String code,
            @RequestBody Map<String, Object> body
    ) {
        requireAdmin(admin);
        return billingCatalogService.toPlan(billingCatalogService.update(code, body));
    }

    /**
     * Suivi des formules payantes : stock de vues sponsorisées des entreprises HireLink Pro
     * et abonnements Pro candidat (échéance, résiliation demandée, crédits IA du mois).
     */
    @Operation(summary = "Pro usage")
    @GetMapping("/pro-usage")
    @Transactional(readOnly = true)
    public Map<String, Object> proUsage(@AuthenticationPrincipal User user) {
        requireAdmin(user);
        java.time.YearMonth ym = java.time.YearMonth.now(java.time.ZoneOffset.UTC);
        java.time.Instant from = ym.atDay(1).atStartOfDay().toInstant(java.time.ZoneOffset.UTC);
        Map<Long, Integer> creditsByUser = new LinkedHashMap<>();
        for (Object[] row : aiUsageLogRepository.spentByUserSince(from)) {
            if (row[1] == null) continue;
            creditsByUser.merge(((Number) row[1]).longValue(), row[3] == null ? 0 : ((Number) row[3]).intValue(), Integer::sum);
        }

        List<Map<String, Object>> orgs = new ArrayList<>();
        for (Organization org : organizationRepository.findAll()) {
            if (!ma.ensat.hirelink.config.PlanSettings.isProOrg(org)) continue;
            List<JobOffer> mine = jobOfferRepository.findByOrganizationId(org.getId());
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", org.getId());
            r.put("name", org.getName());
            r.put("planLabel", ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_LABEL);
            r.put("monthlyAllowance", ma.ensat.hirelink.config.PlanSettings.SPONSORED_VIEWS_PER_MONTH);
            r.put("used", ma.ensat.hirelink.service.SponsoredVisibilityService.usedThisMonth(org));
            r.put("remaining", ma.ensat.hirelink.service.SponsoredVisibilityService.remaining(org));
            r.put("boostedOffers", mine.stream().filter(JobOffer::isBoosted).count());
            r.put("liveBoostedOffers", mine.stream().filter(ma.ensat.hirelink.service.SponsoredVisibilityService::isEffectivelyBoosted).count());
            r.put("offerViews", mine.stream().mapToLong(JobOffer::getViewCount).sum());
            orgs.add(r);
        }
        orgs.sort((a, b) -> Integer.compare(((Number) b.get("used")).intValue(), ((Number) a.get("used")).intValue()));

        List<Map<String, Object>> candidates = new ArrayList<>();
        for (User c : userRepository.findByRoleAndPlanTier(Role.CANDIDAT, PlanTier.PERFORMANCE)) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", c.getId());
            r.put("fullName", c.getFullName());
            r.put("email", c.getEmail());
            r.put("renewsAt", c.getSubscriptionEndsAt() == null ? "" : c.getSubscriptionEndsAt().toString());
            r.put("cancelAtPeriodEnd", c.isCancelAtPeriodEnd());
            r.put("credits", creditsByUser.getOrDefault(c.getId(), 0));
            r.put("limit", ma.ensat.hirelink.config.PlanSettings.CANDIDATE_PAID_MONTHLY_AI_CREDITS);
            candidates.add(r);
        }
        candidates.sort((a, b) -> String.valueOf(a.get("renewsAt")).compareTo(String.valueOf(b.get("renewsAt"))));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("period", ma.ensat.hirelink.service.SponsoredVisibilityService.currentPeriod());
        out.put("organizations", orgs);
        out.put("candidates", candidates);
        out.put("recruiterProWeeklyCredits", ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_WEEKLY_AI_CREDITS);
        out.put("recruiterProMonthlyBonus", ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_MONTHLY_BONUS_AI_CREDITS);
        return out;
    }

    /**
     * Consommation IA du mois en cours, par entreprise et par compte individuel.
     * Le plafond est une somme de sièges : ce qui compte est le taux d'occupation de l'enveloppe.
     */
    @Operation(summary = "Ai usage")
    @GetMapping("/ai-usage")
    @Transactional(readOnly = true)
    public Map<String, Object> aiUsage(@AuthenticationPrincipal User user) {
        requireAdmin(user);
        java.time.YearMonth ym = java.time.YearMonth.now(java.time.ZoneOffset.UTC);
        java.time.Instant from = ym.atDay(1).atStartOfDay().toInstant(java.time.ZoneOffset.UTC);

        // un compte = un total de crédits, identique à celui qu'il voit lui-même ; on le rattache
        // à l'organisation inscrite dans ses journaux, sinon à son organisation actuelle
        Map<Long, int[]> useByUser = new LinkedHashMap<>();
        Map<Long, Long> orgFromLogs = new LinkedHashMap<>();
        for (Object[] row : aiUsageLogRepository.spentByUserSince(from)) {
            Long userId = row[1] == null ? null : ((Number) row[1]).longValue();
            if (userId == null) continue;
            int[] acc = useByUser.computeIfAbsent(userId, k -> new int[2]);
            acc[0] += row[2] == null ? 0 : ((Number) row[2]).intValue();
            acc[1] += row[3] == null ? 0 : ((Number) row[3]).intValue();
            if (row[0] != null) orgFromLogs.putIfAbsent(userId, ((Number) row[0]).longValue());
        }

        Map<Long, Integer> seatsByOrg = new LinkedHashMap<>();
        for (Membership m : membershipRepository.findAllActiveWithOrganization()) {
            seatsByOrg.merge(m.getOrganization().getId(), 1, Integer::sum);
        }

        Map<Long, User> personById = new LinkedHashMap<>();
        for (User p : userRepository.findAllById(useByUser.keySet())) personById.put(p.getId(), p);

        Map<Long, Map<Long, int[]>> byOrg = new LinkedHashMap<>();
        for (Map.Entry<Long, int[]> e : useByUser.entrySet()) {
            User p = personById.get(e.getKey());
            Long orgId = orgFromLogs.get(e.getKey());
            if (orgId == null && p != null) orgId = p.getAssignedOrgId();
            byOrg.computeIfAbsent(orgId == null ? 0L : orgId, k -> new LinkedHashMap<>()).put(e.getKey(), e.getValue());
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        int quietOrgs = 0;
        int quietEnvelope = 0;
        for (Organization org : organizationRepository.findAll()) {
            Map<Long, int[]> use = byOrg.getOrDefault(org.getId(), Map.of());
            int seats = Math.max(1, seatsByOrg.getOrDefault(org.getId(), use.size()));
            int limit = billingCatalogService.require(org.getPlanTier()).getCredits() * seats;
            int credits = use.values().stream().mapToInt(v -> v[1]).sum();
            if (credits == 0) {
                quietOrgs++;
                quietEnvelope += limit;
                continue;
            }
            rows.add(usageRow(org.getName(), org.getPlanTier(), seats, use, personById, "ENTREPRISE"));
        }
        // les comptes sans entreprise rattachée (candidats) portent leur propre formule
        for (Map.Entry<Long, int[]> e : byOrg.getOrDefault(0L, Map.of()).entrySet()) {
            User p = personById.get(e.getKey());
            if (p == null) continue;
            rows.add(usageRow(p.getFullName(), aiCreditService.resolveTier(p), 1, Map.of(e.getKey(), e.getValue()), personById, "CANDIDAT"));
        }
        rows.sort((a, b) -> Integer.compare(((Number) b.get("credits")).intValue(), ((Number) a.get("credits")).intValue()));

        // Enveloppe candidats : tous les comptes candidats, pas seulement ceux qui ont consommé,
        // sinon « X sur 500 disponibles » contredit le nombre d'abonnés Pro affiché à côté.
        int candidateEnvelope = 0;
        for (User c : userRepository.findByRole(Role.CANDIDAT)) {
            candidateEnvelope += billingCatalogService.require(aiCreditService.resolveTier(c)).getCredits();
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rows", rows);
        out.put("quietOrganizations", quietOrgs);
        out.put("quietEnvelope", quietEnvelope);
        out.put("candidateEnvelope", candidateEnvelope);
        return out;
    }

    private Map<String, Object> usageRow(
            String name,
            PlanTier tier,
            int seats,
            Map<Long, int[]> use,
            Map<Long, User> personById,
            String audience
    ) {
        ma.ensat.hirelink.model.CommercialPlan plan = billingCatalogService.require(tier);
        int actions = 0;
        int credits = 0;
        List<Map<String, Object>> people = new ArrayList<>();
        for (Map.Entry<Long, int[]> e : use.entrySet()) {
            actions += e.getValue()[0];
            credits += e.getValue()[1];
            User p = personById.get(e.getKey());
            Map<String, Object> person = new LinkedHashMap<>();
            person.put("fullName", p == null ? "#" + e.getKey() : p.getFullName());
            person.put("email", p == null ? "" : p.getEmail());
            person.put("actions", e.getValue()[0]);
            person.put("credits", e.getValue()[1]);
            people.add(person);
        }
        people.sort((a, b) -> Integer.compare(((Number) b.get("credits")).intValue(), ((Number) a.get("credits")).intValue()));

        int limit = plan.getCredits() * Math.max(1, seats);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("organization", name);
        row.put("audience", audience);
        row.put("planTier", tier.name());
        row.put("planLabel", plan.getLabel());
        row.put("monthlyMad", plan.getMonthlyMad());
        row.put("seats", seats);
        row.put("limit", limit);
        row.put("limitPerSeat", plan.getCredits());
        row.put("actions", actions);
        row.put("credits", credits);
        row.put("remaining", Math.max(0, limit - credits));
        row.put("people", people);
        return row;
    }

    /** Fournisseur IA réellement configuré côté serveur. Aucune clé n'est renvoyée : seulement des booléens. */
    @Operation(summary = "Ai providers")
    @GetMapping("/ai/providers")
    public Map<String, Object> aiProviders(@AuthenticationPrincipal User admin) {
        requireAdmin(admin);
        return llmProvider.describe();
    }

    private Map<String, Object> orgSummary(Organization org) {
        List<Membership> members = membershipRepository.findByOrganizationIdAndActiveTrue(org.getId());
        Map<Long, Integer> offersByRecruiter = new java.util.HashMap<>();
        for (Membership m : members) {
            offersByRecruiter.put(m.getUser().getId(), jobOfferRepository.findByRecruiterId(m.getUser().getId()).size());
        }
        return orgSummary(org, members, offersByRecruiter);
    }

    private Map<String, Object> orgSummary(Organization org, List<Membership> members, Map<Long, Integer> offersByRecruiter) {
        int offers = 0;
        for (Membership m : members) {
            offers += offersByRecruiter.getOrDefault(m.getUser().getId(), 0);
        }
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", org.getId());
        row.put("name", org.getName());
        row.put("ice", org.getIce() == null ? "" : org.getIce());
        row.put("verified", org.isVerified());
        row.put("verificationStatus", org.getVerificationStatus() == null ? "" : org.getVerificationStatus());
        row.put("verificationMethod", org.getVerificationMethod() == null ? "" : org.getVerificationMethod());
        row.put("statusLabel", companyVerificationService.statusLabel(org.getVerificationStatus(), org.isVerified()));
        row.put("logoUrl", org.getLogoUrl() == null ? "" : org.getLogoUrl());
        row.put("website", org.getWebsite() == null ? "" : org.getWebsite());
        row.put("sector", org.getSector() == null ? "" : org.getSector());
        row.put("city", org.getCity() == null ? "" : org.getCity());
        row.put("planTier", org.getPlanTier().name());
        row.put("ownerName", org.getOwner() == null ? "" : org.getOwner().getFullName());
        row.put("ownerEmail", org.getOwner() == null ? "" : org.getOwner().getEmail());
        row.put("memberCount", members.size());
        row.put("offerCount", offers);
        row.put("createdAt", org.getCreatedAt() == null ? "" : org.getCreatedAt().toString());
        row.put("accessStatus", org.isRemoved() ? "REMOVED" : org.isAccessActive() ? "ACTIVE" : "DISABLED");
        row.put("accessLabel", ma.ensat.hirelink.service.AdminOrganizationService.accessLabel(org));
        row.put("accessChangedAt", org.getAccessChangedAt() == null ? "" : org.getAccessChangedAt().toString());
        row.put("emailDomain", org.getOwner() == null || org.getOwner().getEmail() == null || !org.getOwner().getEmail().contains("@")
                ? "" : org.getOwner().getEmail().substring(org.getOwner().getEmail().indexOf('@') + 1));
        row.put("planLabel", PlanTier.normalize(org.getPlanTier(), Role.RECRUTEUR).displayLabel());
        return row;
    }

    private PlanTier parseTier(String raw) {
        try {
            return PlanTier.valueOf(raw.trim().toUpperCase());
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Plan inconnu");
        }
    }

    private void requireAdmin(User user) {
        if (user == null || user.getRole() != Role.ADMINISTRATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin uniquement");
        }
    }
}

