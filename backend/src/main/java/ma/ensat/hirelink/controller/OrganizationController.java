package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.*;
import ma.ensat.hirelink.service.CompanyVerificationService;
import ma.ensat.hirelink.service.OrgLogoStorage;
import ma.ensat.hirelink.service.OrganizationService;
import ma.ensat.hirelink.service.OrganizationEventService;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.time.Instant;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/organizations")
@Tag(name = "Organisations", description = "Entreprise du recruteur, vérification et équipe.")
public class OrganizationController {

    private final OrganizationService organizationService;
    private final CompanyVerificationService companyVerificationService;
    private final OrgLogoStorage orgLogoStorage;
    private final OrganizationEventService organizationEventService;
    private final ma.ensat.hirelink.service.OrganizationNoteService organizationNoteService;
    private final ma.ensat.hirelink.service.OrganizationInvitationService organizationInvitationService;
    private final ma.ensat.hirelink.service.JobOfferService jobOfferService;
    private final ma.ensat.hirelink.service.CompanyFollowService companyFollowService;
    private final ma.ensat.hirelink.service.PlanPolicyService planPolicyService;
    private final ma.ensat.hirelink.service.OrganizationDepartmentService departmentService;

    public OrganizationController(
            OrganizationService organizationService,
            CompanyVerificationService companyVerificationService,
            OrgLogoStorage orgLogoStorage,
            OrganizationEventService organizationEventService,
            ma.ensat.hirelink.service.OrganizationNoteService organizationNoteService,
            ma.ensat.hirelink.service.OrganizationInvitationService organizationInvitationService,
            ma.ensat.hirelink.service.JobOfferService jobOfferService,
            ma.ensat.hirelink.service.CompanyFollowService companyFollowService,
            ma.ensat.hirelink.service.PlanPolicyService planPolicyService,
            ma.ensat.hirelink.service.OrganizationDepartmentService departmentService
    ) {
        this.organizationService = organizationService;
        this.companyVerificationService = companyVerificationService;
        this.orgLogoStorage = orgLogoStorage;
        this.organizationEventService = organizationEventService;
        this.organizationNoteService = organizationNoteService;
        this.organizationInvitationService = organizationInvitationService;
        this.jobOfferService = jobOfferService;
        this.companyFollowService = companyFollowService;
        this.planPolicyService = planPolicyService;
        this.departmentService = departmentService;
    }

    public record InviteRequest(@jakarta.validation.constraints.Size(max = 254) String email, @jakarta.validation.constraints.Size(max = 30) String orgRole, Long departmentId) {}

    public record EventRequest(
            @jakarta.validation.constraints.Size(max = 180) String title,
            @jakarta.validation.constraints.Size(max = 2000) String description,
            Instant startsAt,
            Integer durationMinutes,
            @jakarta.validation.constraints.Size(max = 120) String location,
            @jakarta.validation.constraints.Size(max = 500) String videoUrl,
            @jakarta.validation.constraints.Size(max = 32) String category
    ) {}

    public record OrgUpdate(
            @jakarta.validation.constraints.Size(max = 160) String name,
            @jakarta.validation.constraints.Size(max = 32) String ice,
            @jakarta.validation.constraints.Size(max = 200) String website,
            @jakarta.validation.constraints.Size(max = 80) String sector,
            @jakarta.validation.constraints.Size(max = 100) String city,
            @jakarta.validation.constraints.Size(max = 4000) String presentation,
            @jakarta.validation.constraints.Size(max = 30) String employeeRange,
            @jakarta.validation.constraints.Size(max = 300) String logoUrl
    ) {}

    @Operation(summary = "List public")
    @GetMapping("/public")
    public List<Map<String, Object>> listPublic() {
        return organizationService.listPublic();
    }

    /**
     * La fiche publique est adressée par le nom de l'entreprise : c'est la seule clé que voit un candidat.
     * Elle réunit en un appel les repères de l'organisation et les offres réellement en ligne, au lieu de
     * faire télécharger toute la vitrine au navigateur.
     */
    @Operation(summary = "Public company sheet")
    @GetMapping("/public/company")
    public Map<String, Object> publicCompanySheet(@RequestParam(required = false) String name) {
        String wanted = name == null ? "" : name.trim();
        List<ma.ensat.hirelink.dto.ApiDtos.JobOfferResponse> offers = wanted.isEmpty()
                ? List.of()
                : jobOfferService.listPublic(null).stream()
                        .filter(o -> wanted.equalsIgnoreCase(companyLabel(o)))
                        .toList();
        Map<String, Object> organization = wanted.isEmpty()
                ? null
                : organizationService.listPublic().stream()
                        .filter(row -> wanted.equalsIgnoreCase(String.valueOf(row.get("name"))))
                        .findFirst().orElse(null);
        Map<String, Object> sheet = new LinkedHashMap<>();
        sheet.put("name", organization != null ? organization.get("name") : wanted);
        sheet.put("organization", organization);
        sheet.put("offers", offers);
        return sheet;
    }

    private static String companyLabel(ma.ensat.hirelink.dto.ApiDtos.JobOfferResponse o) {
        String company = o.companyName();
        return company == null || company.isBlank() ? String.valueOf(o.recruiterName()) : company;
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Mine")
    @GetMapping("/mine")
    public Map<String, Object> mine(@AuthenticationPrincipal User user) {
        Organization org = organizationService.ensureForRecruiter(user);
        Membership me = organizationService.requireMembership(user);
        return toBody(org, me);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Members")
    @GetMapping("/mine/members")
    public List<Map<String, Object>> members(@AuthenticationPrincipal User user) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Membership m : organizationService.listMembers(user)) {
            boolean waiting = !m.isActive() && m.getSuspendedAt() == null;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", m.getUser().getId());
            row.put("email", m.getUser().getEmail());
            row.put("fullName", m.getUser().getFullName());
            row.put("orgRole", m.getOrgRole().name());
            row.put("roleLabel", OrganizationService.roleDisplayLabel(m));
            row.put("status", m.isActive() ? "ACTIF" : (waiting ? "ATTENTE" : "PAUSE"));
            row.put("pending", waiting);
            row.put("suspended", !m.isActive() && !waiting);
            row.put("canAct", m.getOrgRole() != OrgRole.OWNER && !m.getUser().getId().equals(user.getId()));
            row.put("departmentId", m.getDepartment() == null ? null : m.getDepartment().getId());
            row.put("departmentName", m.getDepartment() == null ? null : m.getDepartment().getName());
            out.add(row);
        }
        return out;
    }

    public record MemberDepartmentRequest(Long departmentId) {}

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Assign member department")
    @PatchMapping("/mine/members/{userId}/department")
    public Map<String, Object> assignMemberDepartment(@AuthenticationPrincipal User user,
                                                      @PathVariable Long userId,
                                                      @RequestBody(required = false) MemberDepartmentRequest body) {
        Long departmentId = body == null ? null : body.departmentId();
        Membership m = organizationService.assignMemberDepartment(user, userId, departmentId);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("userId", m.getUser().getId());
        row.put("departmentId", m.getDepartment() == null ? null : m.getDepartment().getId());
        row.put("departmentName", m.getDepartment() == null ? null : m.getDepartment().getName());
        return row;
    }

    public record DepartmentRequest(@jakarta.validation.constraints.Size(max = 80) String name) {}

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Departments")
    @GetMapping("/mine/departments")
    public List<Map<String, Object>> departments(@AuthenticationPrincipal User user) {
        return departmentService.listMine(user);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Create department")
    @PostMapping("/mine/departments")
    public Map<String, Object> createDepartment(@AuthenticationPrincipal User user,
                                                @RequestBody DepartmentRequest body) {
        return departmentService.create(user, body == null ? null : body.name());
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Rename department")
    @PutMapping("/mine/departments/{id}")
    public Map<String, Object> renameDepartment(@AuthenticationPrincipal User user,
                                                @PathVariable Long id,
                                                @RequestBody DepartmentRequest body) {
        return departmentService.rename(user, id, body == null ? null : body.name());
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Delete department")
    @DeleteMapping("/mine/departments/{id}")
    public Map<String, Object> deleteDepartment(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return departmentService.deactivate(user, id);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Events")
    @GetMapping("/mine/events")
    public List<Map<String, Object>> events(@AuthenticationPrincipal User user) {
        return organizationEventService.list(user).stream().map(this::eventBody).toList();
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Create event")
    @PostMapping("/mine/events")
    public Map<String, Object> createEvent(@AuthenticationPrincipal User user,
                                            @jakarta.validation.Valid @RequestBody EventRequest body) {
        return eventBody(organizationEventService.create(user, body.title(), body.description(), body.startsAt(),
                body.durationMinutes(), body.location(), body.videoUrl(), body.category()));
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Update event")
    @PutMapping("/mine/events/{id}")
    public Map<String, Object> updateEvent(@AuthenticationPrincipal User user, @PathVariable Long id,
                                            @jakarta.validation.Valid @RequestBody EventRequest body) {
        return eventBody(organizationEventService.update(user, id, body.title(), body.description(), body.startsAt(),
                body.durationMinutes(), body.location(), body.videoUrl(), body.category()));
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Delete event")
    @DeleteMapping("/mine/events/{id}")
    public Map<String, Object> deleteEvent(@AuthenticationPrincipal User user, @PathVariable Long id) {
        organizationEventService.delete(user, id);
        return Map.of("status", "DELETED", "id", id);
    }

    public record NoteRequest(Long id, @jakarta.validation.constraints.Size(max = 120) String title,
                              @jakarta.validation.constraints.Size(max = 8000) String content,
                              String inkColor, String noteColor,
                              @jakarta.validation.constraints.Size(max = 120000) String drawingData,
                              Integer positionX, Integer positionY) {}

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Notes")
    @GetMapping("/mine/notes")
    public List<Map<String, Object>> notes(@AuthenticationPrincipal User user) {
        return organizationNoteService.list(user).stream().map(this::noteBody).toList();
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Save note")
    @PostMapping("/mine/notes")
    public Map<String, Object> saveNote(@AuthenticationPrincipal User user,
                                         @jakarta.validation.Valid @RequestBody NoteRequest body) {
        return noteBody(organizationNoteService.save(user, body.id(), body.title(), body.content(),
                body.inkColor(), body.noteColor(), body.drawingData(), body.positionX(), body.positionY()));
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Delete note")
    @DeleteMapping("/mine/notes/{id}")
    public Map<String, Object> deleteNote(@AuthenticationPrincipal User user, @PathVariable Long id) {
        organizationNoteService.delete(user, id);
        return Map.of("status", "DELETED", "id", id);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Invite")
    @PostMapping("/mine/invite")
    public Map<String, Object> invite(@AuthenticationPrincipal User user, @jakarta.validation.Valid @RequestBody InviteRequest body) {
        OrgRole role = OrgRole.RECRUTEUR;
        if (body.orgRole() != null && body.orgRole().equalsIgnoreCase("HIRING_MANAGER")) {
            role = OrgRole.HIRING_MANAGER;
        }
        return organizationInvitationService.create(user, body.email(), role, body.departmentId());
    }

    @Operation(summary = "Invitation details")
    @GetMapping("/invitations/{token}")
    public Map<String, Object> invitationDetails(@PathVariable String token) {
        return organizationInvitationService.details(token);
    }

    public record AcceptInvitationRequest(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 200) String password) {}

    @Operation(summary = "Accept invitation")
    @PostMapping("/invitations/{token}/accept")
    public Map<String, Object> acceptInvitation(@PathVariable String token,
                                                 @jakarta.validation.Valid @RequestBody AcceptInvitationRequest body) {
        organizationInvitationService.accept(token, body.password());
        return Map.of("status", "ACCEPTED", "message", "Invitation acceptée. Vous pouvez maintenant vous connecter.");
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Update mine")
    @PutMapping("/mine")
    public Map<String, Object> updateMine(@AuthenticationPrincipal User user, @jakarta.validation.Valid @RequestBody OrgUpdate body) {
        Organization org = organizationService.updateMine(
                user,
                body.name(),
                body.ice(),
                body.website(),
                body.sector(),
                body.city(),
                body.presentation(),
                body.employeeRange(),
                body.logoUrl()
        );
        Membership me = organizationService.requireMembership(user);
        return toBody(org, me);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Upload logo")
    @PostMapping(value = "/mine/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadLogo(
            @AuthenticationPrincipal User user,
            @RequestPart("file") MultipartFile file
    ) {
        Organization org = organizationService.ensureForRecruiter(user);
        try {
            String stored = orgLogoStorage.save(org.getId(), file.getOriginalFilename(), file.getBytes());
            String publicUrl = "/api/v1/media/org-logos/" + stored;
            org = organizationService.setLogoUrl(user, publicUrl);
            Membership me = organizationService.requireMembership(user);
            return toBody(org, me);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Upload du logo impossible");
        }
    }

    public record IceCheckRequest(
            @jakarta.validation.constraints.Size(max = 32) String ice,
            @jakarta.validation.constraints.Size(max = 160) String name
    ) {}

    /** Verification 1 (format) + tentative d'identite — sans pretendere a une API OMPIC gratuite. */
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Check ice")
    @PostMapping("/mine/ice/check")
    public Map<String, Object> checkIce(
            @AuthenticationPrincipal User user,
            @jakarta.validation.Valid @RequestBody IceCheckRequest body
    ) {
        Membership m = organizationService.requireMembership(user);
        return companyVerificationService.inspectIce(
                user,
                m.getOrganization(),
                body.ice(),
                body.name()
        );
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Recheck")
    @PostMapping("/mine/verify")
    public Map<String, Object> recheck(@AuthenticationPrincipal User user) {
        Organization org = organizationService.recheck(user);
        Membership me = organizationService.requireMembership(user);
        Map<String, Object> body = toBody(org, me);
        if (org.isVerified()) {
            body.put("message", "Entreprise vérifiée : le badge « Entreprise vérifiée » apparaît sur vos offres et votre fiche.");
        } else {
            body.put("message", "Votre entreprise n’est pas encore vérifiée. Vous pouvez publier vos offres avec la mention « Entreprise non vérifiée » ; le badge s’obtient en faisant valider votre dossier de vérification.");
        }
        return body;
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Remove")
    @DeleteMapping("/mine/members/{userId}")
    public Map<String, Object> remove(@AuthenticationPrincipal User user, @PathVariable Long userId) {
        organizationService.removeMember(user, userId);
        return Map.of("status", "REMOVED", "userId", userId);
    }

    public record MemberRoleRequest(@jakarta.validation.constraints.Size(max = 30) String orgRole) {}

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Change member role")
    @PatchMapping("/mine/members/{userId}/role")
    public Map<String, Object> changeMemberRole(@AuthenticationPrincipal User user, @PathVariable Long userId,
                                                @jakarta.validation.Valid @RequestBody MemberRoleRequest body) {
        Membership m = organizationService.changeMemberRole(user, userId, parseRole(body.orgRole()));
        return Map.of("userId", userId, "orgRole", m.getOrgRole().name(), "roleLabel", m.getOrgRole().libelleFr());
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Suspend member")
    @PatchMapping("/mine/members/{userId}/suspend")
    public Map<String, Object> suspendMember(@AuthenticationPrincipal User user, @PathVariable Long userId) {
        organizationService.suspendMember(user, userId);
        return Map.of("userId", userId, "suspended", true);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Reinstate member")
    @PatchMapping("/mine/members/{userId}/reinstate")
    public Map<String, Object> reinstateMember(@AuthenticationPrincipal User user, @PathVariable Long userId) {
        organizationService.reinstateMember(user, userId);
        return Map.of("userId", userId, "suspended", false);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('RECRUTEUR')")
    @Operation(summary = "Transfer ownership")
    @PatchMapping("/mine/members/{userId}/ownership")
    public Map<String, Object> transferOwnership(@AuthenticationPrincipal User user, @PathVariable Long userId) {
        Membership m = organizationService.transferOwnership(user, userId);
        return Map.of("userId", userId, "orgRole", m.getOrgRole().name(), "roleLabel", m.getOrgRole().libelleFr());
    }

    /** Rôle d'espace envoyé par le front : RECRUTEUR ou HIRING_MANAGER, jamais OWNER (il se transfère). */
    private static OrgRole parseRole(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rôle manquant");
        }
        try {
            return OrgRole.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rôle inconnu : " + raw);
        }
    }

    private Map<String, Object> toBody(Organization org, Membership me) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", org.getId());
        m.put("name", org.getName());
        m.put("ice", org.getIce());
        m.put("verified", org.isVerified());
        m.put("verificationStatus", org.getVerificationStatus() == null ? "" : org.getVerificationStatus());
        m.put("verificationMethod", org.getVerificationMethod() == null ? "" : org.getVerificationMethod());
        m.put("statusLabel", companyVerificationService.statusLabel(org.getVerificationStatus(), org.isVerified()));
        m.put("planTier", ma.ensat.hirelink.model.PlanTier.normalize(org.getPlanTier(), ma.ensat.hirelink.model.Role.RECRUTEUR).name());
        ma.ensat.hirelink.model.PlanTier tier = org.getPlanTier() != null ? org.getPlanTier() : ma.ensat.hirelink.model.PlanTier.ACCES;
        int maxMembers = tier.seatLimit();
        int memberCount = organizationService.seatCount(org);
        m.put("maxMembers", maxMembers);
        m.put("memberCount", memberCount);
        m.put("seatsRemaining", Math.max(0, maxMembers - memberCount));
        Map<String, Object> quota = planPolicyService.quotaSnapshot(org);
        m.put("activeOffers", quota.get("activeOffers"));
        m.put("activeOfferLimit", quota.get("activeOfferLimit"));
        m.put("offersUnlimited", quota.get("offersUnlimited"));
        m.put("monthlyPublishLimit", quota.get("monthlyPublishLimit"));
        m.put("offersPublishedThisMonth", quota.get("offersPublishedThisMonth"));
        m.put("planLabel", quota.get("planLabel"));
        // Un total, jamais des identités : les abonnés d'une entreprise restent anonymes.
        m.put("followerCount", companyFollowService.count(org.getId()));
        m.put("myRole", me.getOrgRole().name());
        m.put("roleLabel", OrganizationService.roleDisplayLabel(me));
        m.put("myDepartmentId", me.getDepartment() == null ? null : me.getDepartment().getId());
        m.put("myDepartmentName", me.getDepartment() == null ? null : me.getDepartment().getName());
        m.put("canTreatAllDepartments", me.getOrgRole() == OrgRole.OWNER
                || (me.getOrgRole() == OrgRole.RECRUTEUR && me.getDepartment() == null));
        m.put("website", org.getWebsite() == null ? "" : org.getWebsite());
        m.put("logoUrl", org.getLogoUrl() == null ? "" : org.getLogoUrl());
        m.put("sector", org.getSector() == null ? "" : org.getSector());
        m.put("city", org.getCity() == null ? "" : org.getCity());
        m.put("employees", org.getEmployeeRange() == null ? "" : org.getEmployeeRange());
        m.put("presentation", org.getPresentation() == null ? "" : org.getPresentation());
        boolean profileComplete = organizationService.recruiterProfileMissing(me.getUser(), org).isEmpty();
        boolean suspended = "SUSPENDED".equals(org.getVerificationStatus());
        m.put("profileComplete", profileComplete);
        m.put("suspended", suspended);
        m.put("canPublish", profileComplete && !suspended);
        m.put("iceFormatValid", org.getIceFormatValid());
        m.put("iceLegalName", org.getIceLegalName() == null ? "" : org.getIceLegalName());
        m.put("iceAddress", org.getIceAddress() == null ? "" : org.getIceAddress());
        m.put("iceSource", org.getIceSource() == null ? "" : org.getIceSource());
        m.put("iceCheckedAt", org.getIceCheckedAt() == null ? "" : org.getIceCheckedAt().toString());
        return m;
    }

    private Map<String, Object> noteBody(ma.ensat.hirelink.model.OrganizationNote n) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", n.getId()); out.put("title", n.getTitle()); out.put("content", n.getContent());
        out.put("inkColor", n.getInkColor()); out.put("noteColor", n.getNoteColor());
        out.put("drawingData", n.getDrawingData()); out.put("positionX", n.getPositionX());
        out.put("positionY", n.getPositionY()); out.put("updatedAt", n.getUpdatedAt());
        return out;
    }

    private Map<String, Object> eventBody(OrganizationEvent event) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", event.getId());
        body.put("title", event.getTitle());
        body.put("description", event.getDescription());
        body.put("startsAt", event.getStartsAt());
        body.put("durationMinutes", event.getDurationMinutes());
        body.put("location", event.getLocation());
        body.put("videoUrl", event.getVideoUrl());
        body.put("category", event.getCategory());
        body.put("createdBy", event.getCreatedBy().getFullName());
        return body;
    }
}
