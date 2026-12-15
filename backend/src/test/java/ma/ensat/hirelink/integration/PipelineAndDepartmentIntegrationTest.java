package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.dto.ApiDtos;
import ma.ensat.hirelink.model.*;
import ma.ensat.hirelink.repository.*;
import ma.ensat.hirelink.service.ApplicationService;
import ma.ensat.hirelink.service.OfferPipelineService;
import ma.ensat.hirelink.service.OrganizationDepartmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Schéma temporaire HIRELINK_TEST_DB_MAIN + create-drop via application de test. */
@SpringBootTest
class PipelineAndDepartmentIntegrationTest {

    @Autowired OfferPipelineService pipeline;
    @Autowired OrganizationDepartmentService departments;
    @Autowired ApplicationService applications;
    @Autowired UserRepository users;
    @Autowired OrganizationRepository orgs;
    @Autowired MembershipRepository memberships;
    @Autowired JobOfferRepository offers;
    @Autowired ApplicationRepository apps;
    @Autowired OfferPipelineStageRepository stages;
    @Autowired OrganizationDepartmentRepository deptRepo;
    @Autowired ApplicationStatusHistoryRepository history;
    @Autowired JdbcTemplate jdbc;

    User ownerA;
    User ownerB;
    User candidate;
    Organization orgA;
    Organization orgB;
    JobOffer offerA;

    private void wipe(String table) {
        try { jdbc.update("DELETE FROM " + table); }
        catch (org.springframework.jdbc.BadSqlGrammarException ignored) { /* table absente selon le schéma create-drop */ }
    }

    @BeforeEach
    void setUp() {
        // Ordre FK strict (contexte Spring partagé avec d'autres IT).
        wipe("application_status_history");
        wipe("applications");
        wipe("offer_pipeline_stages");
        wipe("job_offers");
        wipe("memberships");
        wipe("organization_departments");
        wipe("payment_transactions");
        wipe("billing_invoices");
        wipe("organization_invitations");
        wipe("organization_events");
        wipe("organization_notes");
        wipe("candidate_cvs");
        wipe("profile_versions");
        wipe("user_sessions");
        wipe("prep_sessions");
        wipe("prep_refunds");
        wipe("prep_earnings");
        wipe("prep_waitlist");
        wipe("prep_reservations");
        wipe("organizations");
        wipe("users");

        ownerA = users.save(user("owner-a@test.ma", "Owner A", Role.RECRUTEUR));
        ownerB = users.save(user("owner-b@test.ma", "Owner B", Role.RECRUTEUR));
        candidate = users.save(user("cand-t04@test.ma", "Cand T04", Role.CANDIDAT));
        candidate.setCvStorageName("profile/cv.pdf");
        candidate.setCvFileName("cv.pdf");
        candidate = users.save(candidate);

        orgA = orgs.save(org("Entreprise A"));
        orgB = orgs.save(org("Entreprise B"));
        memberships.save(member(ownerA, orgA, OrgRole.OWNER));
        memberships.save(member(ownerB, orgB, OrgRole.OWNER));
        ownerA.setAssignedOrgId(orgA.getId());
        ownerB.setAssignedOrgId(orgB.getId());
        users.save(ownerA);
        users.save(ownerB);

        offerA = new JobOffer();
        offerA.setTitle("Dev Spring");
        offerA.setDescription("Offre pour tester le pipeline personnalisable HireLink.");
        offerA.setRequiredSkills("Java, Spring");
        offerA.setContractType("CDI");
        offerA.setLocation("Rabat");
        offerA.setPublished(true);
        offerA.setRecruiter(ownerA);
        offerA.setOrganization(orgA);
        offerA = offers.save(offerA);
    }

    @Test
    void pipelineCustomStageMoveSafeDeleteAndDepartments() {
        List<Map<String, Object>> defaults = pipeline.listForOffer(ownerA, offerA.getId());
        assertEquals(4, defaults.size());

        Map<String, Object> custom = pipeline.createCustom(ownerA, offerA.getId(), "Test technique");
        Long customId = ((Number) custom.get("id")).longValue();
        pipeline.rename(ownerA, offerA.getId(), customId, "Évaluation technique");
        List<Map<String, Object>> listed = pipeline.listForOffer(ownerA, offerA.getId());
        assertTrue(listed.stream().anyMatch(s -> "Évaluation technique".equals(s.get("label"))));

        List<Long> order = listed.stream().map(s -> ((Number) s.get("id")).longValue()).toList();
        // placer l'étape custom juste après Présélection
        Long screeningId = listed.stream().filter(s -> "SCREENING".equals(s.get("systemCode")))
                .map(s -> ((Number) s.get("id")).longValue()).findFirst().orElseThrow();
        java.util.ArrayList<Long> reordered = new java.util.ArrayList<>(order);
        reordered.remove(customId);
        int idx = reordered.indexOf(screeningId);
        reordered.add(idx + 1, customId);
        pipeline.reorder(ownerA, offerA.getId(), reordered);

        OfferPipelineStage submittedStage = stages
                .findByJobOfferIdAndSystemCodeAndActiveTrue(offerA.getId(), "SUBMITTED").orElseThrow();
        Application app = new Application();
        app.setCandidate(candidate);
        app.setJobOffer(offerA);
        app.setStatus(ApplicationStatus.SUBMITTED);
        app.setPipelineStage(submittedStage);
        app.setCvSource("PROFILE");
        app = apps.save(app);

        applications.advance(ownerA, app.getId(), new ApiDtos.AdvanceRequest(
                ApplicationStatus.SCREENING, null, "note interne", true, true, true, customId));
        ApiDtos.ApplicationResponse moved = applications.mineAsCandidate(candidate).get(0);
        assertEquals(customId, moved.pipelineStageId());
        assertEquals("Évaluation technique", moved.candidateStageLabel());
        assertNull(moved.advanceNote());
        assertNull(moved.stageLabel()); // masqué côté candidat
        assertFalse(history.findByApplicationIdOrderByCreatedAtAsc(app.getId()).isEmpty());

        ResponseStatusException blocked = assertThrows(ResponseStatusException.class,
                () -> pipeline.delete(ownerA, offerA.getId(), customId, null));
        assertEquals(HttpStatus.CONFLICT, blocked.getStatusCode());

        Long submittedId = submittedStage.getId();
        pipeline.delete(ownerA, offerA.getId(), customId, submittedId);
        assertTrue(pipeline.listForOffer(ownerA, offerA.getId()).stream()
                .noneMatch(s -> customId.equals(((Number) s.get("id")).longValue())));

        Map<String, Object> it = departments.create(ownerA, "IT");
        Map<String, Object> rh = departments.create(ownerA, "RH");
        Map<String, Object> finance = departments.create(ownerA, "Finance");
        assertEquals(3, departments.listMine(ownerA).size());

        Long itId = ((Number) it.get("id")).longValue();
        offerA.setDepartment(deptRepo.findById(itId).orElseThrow());
        offers.save(offerA);
        assertEquals(itId, offers.findById(offerA.getId()).orElseThrow().getDepartment().getId());
        assertEquals("IT", it.get("name"));

        Map<String, Object> otherIt = departments.create(ownerB, "IT");
        assertNotEquals(it.get("id"), otherIt.get("id"));
        assertEquals(1, departments.listMine(ownerB).size());
        assertThrows(ResponseStatusException.class, () ->
                departments.requireForOrg(((Number) otherIt.get("id")).longValue(), orgA));
    }

    private static User user(String email, String name, Role role) {
        User u = new User();
        u.setEmail(email);
        u.setFullName(name);
        u.setFirstName(name);
        u.setRole(role);
        u.setPasswordHash("$2a$10$abcdefghijklmnopqrstuuABCDEFGHIJKLMNOPQRSTUV");
        u.setEmailVerified(true);
        u.setProfileComplete(true);
        return u;
    }

    private static Organization org(String name) {
        Organization o = new Organization();
        o.setName(name);
        o.setVerified(true);
        return o;
    }

    private static Membership member(User u, Organization o, OrgRole role) {
        Membership m = new Membership();
        m.setUser(u);
        m.setOrganization(o);
        m.setOrgRole(role);
        m.setActive(true);
        return m;
    }
}
