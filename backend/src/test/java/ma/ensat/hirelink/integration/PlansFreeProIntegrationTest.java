package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.config.PlanSettings;
import ma.ensat.hirelink.model.Application;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.ApplicationRepository;
import ma.ensat.hirelink.repository.JobOfferRepository;
import ma.ensat.hirelink.repository.OrganizationRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.repository.VerificationCaseRepository;
import ma.ensat.hirelink.security.ClientInfo;
import ma.ensat.hirelink.security.JwtService;
import ma.ensat.hirelink.service.OrganizationService;
import ma.ensat.hirelink.service.SessionService;
import ma.ensat.hirelink.service.SponsoredVisibilityService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Formules Gratuit / Pro (30/11/2026) sur la chaîne réelle HTTP → service → base :
 * quota mensuel d'offres, mise en avant et stock de vues, score réservé au Pro, « qui a vu mes candidatures ».
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PlansFreeProIntegrationTest {

    @Autowired TestRestTemplate http;
    @Autowired UserRepository users;
    @Autowired OrganizationRepository organizations;
    @Autowired JobOfferRepository offers;
    @Autowired ApplicationRepository applications;
    @Autowired OrganizationService organizationService;
    @Autowired SessionService sessions;
    @Autowired JwtService jwt;
    @Autowired SponsoredVisibilityService sponsored;
    @Autowired VerificationCaseRepository verificationCases;
    @Autowired ma.ensat.hirelink.repository.InAppNotificationRepository notificationsRepo;

    private record Acct(Long userId, Long orgId, String token) {}

    private String token(User u) {
        return jwt.generate(u, sessions.create(u, new ClientInfo("127.0.0.1", "itest")).session().getId().toString());
    }

    private Acct company(String name, boolean pro) {
        String seed = Long.toHexString(System.nanoTime()) + (long) name.hashCode();
        User owner = new User();
        owner.setEmail("owner-" + seed + "@test.hirelink.local");
        owner.setFullName("Recruteuse " + name);
        owner.setRole(Role.RECRUTEUR);
        owner.setPlanTier(PlanTier.ESSENTIEL);
        owner.setCompany(name);
        owner.setCompanyVerified(true);
        owner.setEmailVerified(true);
        owner.setProfileComplete(true);
        owner.setPasswordHash("$2a$10$integrationtestnopasswordhashunused000000000000000000");
        users.save(owner);
        Organization org = organizationService.createOwned(owner, name, null);
        ma.ensat.hirelink.support.VerificationFixtures.approveRecruiter(verificationCases, owner.getId(), org.getId());
        if (pro) {
            org.setPlanTier(PlanTier.PROFESSIONNEL);
            org.setSubscriptionEndsAt(Instant.now().plus(30, ChronoUnit.DAYS));
            organizations.save(org);
        }
        return new Acct(owner.getId(), org.getId(), token(owner));
    }

    private Acct candidate(String label, boolean pro) {
        String seed = Long.toHexString(System.nanoTime()) + label.hashCode();
        User u = new User();
        u.setEmail("cand-" + seed + "@test.hirelink.local");
        u.setFullName("Candidat " + label);
        u.setRole(Role.CANDIDAT);
        u.setPlanTier(pro ? PlanTier.PERFORMANCE : PlanTier.GRATUIT);
        if (pro) u.setSubscriptionEndsAt(Instant.now().plus(30, ChronoUnit.DAYS));
        u.setEmailVerified(true);
        u.setProfileComplete(true);
        u.setPasswordHash("$2a$10$integrationtestnopasswordhashunused000000000000000000");
        users.save(u);
        return new Acct(u.getId(), null, token(u));
    }

    private HttpEntity<Object> auth(Acct a, Object body) {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(a.token());
        h.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, h);
    }

    private ResponseEntity<Map> publish(Acct a, String title) {
        Map<String, Object> body = Map.of(
                "title", title,
                "description", "Conception et maintien d'applications web Java Spring. Poste basé à Rabat, en hybride.",
                "contractType", "CDI",
                "published", true);
        return http.exchange("/api/v1/offers", HttpMethod.POST, auth(a, body), Map.class);
    }

    private Long publishOk(Acct a, String title) {
        ResponseEntity<Map> res = publish(a, title);
        assertEquals(HttpStatus.OK, res.getStatusCode(), () -> "publication refusée : " + res.getBody());
        return ((Number) res.getBody().get("id")).longValue();
    }

    @Test
    void freeCompanyGetsTwentyPublishedOffersPerMonthProIsUnlimited() {
        Acct free = company("Gratuit Quota", false);
        for (int i = 1; i <= PlanSettings.RECRUITER_FREE_OFFERS_PER_MONTH; i++) publishOk(free, "Offre gratuite " + i);
        ResponseEntity<Map> refused = publish(free, "Offre de trop");
        assertEquals(HttpStatus.PAYMENT_REQUIRED, refused.getStatusCode(), () -> String.valueOf(refused.getBody()));

        Acct pro = company("Pro Illimité", true);
        for (int i = 1; i <= PlanSettings.RECRUITER_FREE_OFFERS_PER_MONTH + 1; i++) publishOk(pro, "Offre pro " + i);
    }

    @Test
    void boostNeedsProAndConsumesTheMonthlyStock() {
        Acct free = company("Gratuit Boost", false);
        Long freeOffer = publishOk(free, "Offre sans boost");
        ResponseEntity<String> denied = http.exchange("/api/v1/offers/" + freeOffer + "/boost", HttpMethod.PATCH,
                auth(free, Map.of("on", true)), String.class);
        assertEquals(HttpStatus.PAYMENT_REQUIRED, denied.getStatusCode());

        Acct pro = company("Pro Boost", true);
        Long offerId = publishOk(pro, "Offre mise en avant");
        ResponseEntity<Map> on = http.exchange("/api/v1/offers/" + offerId + "/boost", HttpMethod.PATCH,
                auth(pro, Map.of("on", true)), Map.class);
        assertEquals(HttpStatus.OK, on.getStatusCode(), () -> String.valueOf(on.getBody()));
        assertEquals(Boolean.TRUE, on.getBody().get("boosted"));

        ResponseEntity<Map> stock = http.exchange("/api/v1/offers/sponsored/stock", HttpMethod.GET, auth(pro, null), Map.class);
        assertEquals(PlanSettings.SPONSORED_VIEWS_PER_MONTH, ((Number) stock.getBody().get("remaining")).intValue());

        assertEquals(Set.of(offerId), sponsored.chargeImpressions(List.of(offerId)));
        Organization org = organizations.findById(pro.orgId()).orElseThrow();
        assertEquals(PlanSettings.SPONSORED_VIEWS_PER_MONTH - 1, SponsoredVisibilityService.remaining(org));
        assertEquals(1L, offers.findById(offerId).orElseThrow().getSponsoredImpressions());

        // Stock épuisé : plus de décompte et l'offre revient au classement normal.
        org.setSponsoredViewsUsed(PlanSettings.SPONSORED_VIEWS_PER_MONTH);
        org.setSponsoredViewsPeriod(SponsoredVisibilityService.currentPeriod());
        organizations.save(org);
        assertTrue(sponsored.chargeImpressions(List.of(offerId)).isEmpty());
        ResponseEntity<List> mine = http.exchange("/api/v1/offers/mine", HttpMethod.GET, auth(pro, null), List.class);
        Map<?, ?> row = ((List<Map<?, ?>>) mine.getBody()).stream()
                .filter(r -> offerId.equals(((Number) r.get("id")).longValue())).findFirst().orElseThrow();
        assertEquals(Boolean.TRUE, row.get("boosted"), "l'interrupteur reste posé");
        assertEquals(Boolean.FALSE, row.get("sponsoredActive"), "stock épuisé : plus de mise en avant effective");
    }

    @Test
    void proCandidateGetsAnInstantAlertFreeCandidateDoesNot() {
        Acct proCand = candidate("Alerte pro", true);
        Acct freeCand = candidate("Alerte gratuit", false);
        for (Long id : List.of(proCand.userId(), freeCand.userId())) {
            User u = users.findById(id).orElseThrow();
            u.setSkills("Java, Spring Boot, SQL");
            users.save(u);
        }
        Acct rec = company("Alerte Entreprise", false);
        Map<String, Object> body = Map.of(
                "title", "Développeur Java Spring Boot",
                "description", "Développement d'API Java Spring Boot et SQL. Poste basé à Rabat, en hybride.",
                "requiredSkills", "Java, Spring Boot, SQL",
                "contractType", "CDI",
                "published", true);
        ResponseEntity<Map> res = http.exchange("/api/v1/offers", HttpMethod.POST, auth(rec, body), Map.class);
        assertEquals(HttpStatus.OK, res.getStatusCode(), () -> String.valueOf(res.getBody()));
        boolean proAlerted = notificationsRepo.findByUserIdOrderByCreatedAtDescIdDesc(proCand.userId()).stream()
                .anyMatch(n -> "JOB_ALERT".equals(n.getKind()));
        boolean freeAlerted = notificationsRepo.findByUserIdOrderByCreatedAtDescIdDesc(freeCand.userId()).stream()
                .anyMatch(n -> "JOB_ALERT".equals(n.getKind()));
        assertTrue(proAlerted, "le candidat Pro n'a pas reçu l'alerte instantanée");
        assertFalse(freeAlerted, "l'alerte instantanée est réservée au Pro");
    }

    private Application applicationOn(Long offerId, Long candidateId) {
        Application a = new Application();
        a.setJobOffer(offers.findById(offerId).orElseThrow());
        a.setCandidate(users.findById(candidateId).orElseThrow());
        a.setMatchScore(86.0);
        a.setCvSource("PROFILE");
        return applications.save(a);
    }

    private Map<?, ?> pipelineRow(Acct recruiter, Long applicationId) {
        ResponseEntity<List> res = http.exchange("/api/v1/applications/pipeline", HttpMethod.GET, auth(recruiter, null), List.class);
        assertEquals(HttpStatus.OK, res.getStatusCode());
        return ((List<Map<?, ?>>) res.getBody()).stream()
                .filter(r -> applicationId.equals(((Number) r.get("id")).longValue()))
                .findFirst().orElseThrow();
    }

    @Test
    void scoreIsRemovedServerSideForFreeCompaniesAndShownToPro() {
        Acct cand = candidate("Score", true);
        Acct free = company("Gratuit Score", false);
        Long app1 = applicationOn(publishOk(free, "Poste gratuit"), cand.userId()).getId();
        Map<?, ?> freeRow = pipelineRow(free, app1);
        assertNull(freeRow.get("matchScore"), "score envoyé à une entreprise Gratuit");
        assertEquals(Boolean.TRUE, freeRow.get("matchLocked"));
        assertEquals(Boolean.TRUE, freeRow.get("candidatePro"), "badge Pro visible pour toutes les entreprises");

        Acct pro = company("Pro Score", true);
        Long app2 = applicationOn(publishOk(pro, "Poste pro"), cand.userId()).getId();
        Map<?, ?> proRow = pipelineRow(pro, app2);
        assertEquals(Boolean.FALSE, proRow.get("matchLocked"));
    }

    @Test
    void whoViewedMyApplicationIsRecordedAndShownToProCandidatesOnly() {
        Acct rec = company("Vues Dossier", false);
        Long offerId = publishOk(rec, "Poste consulté");
        Acct freeCand = candidate("Vues gratuit", false);
        Acct proCand = candidate("Vues pro", true);
        Long freeApp = applicationOn(offerId, freeCand.userId()).getId();
        Long proApp = applicationOn(offerId, proCand.userId()).getId();

        for (Long id : List.of(freeApp, proApp)) {
            ResponseEntity<Map> opened = http.exchange("/api/v1/applications/" + id + "/opened", HttpMethod.POST, auth(rec, null), Map.class);
            assertEquals(HttpStatus.OK, opened.getStatusCode(), () -> String.valueOf(opened.getBody()));
        }
        // Une seconde ouverture rapprochée n'est pas comptée deux fois.
        http.exchange("/api/v1/applications/" + proApp + "/opened", HttpMethod.POST, auth(rec, null), Map.class);

        ResponseEntity<Map> freeViews = http.exchange("/api/v1/applications/" + freeApp + "/views", HttpMethod.GET, auth(freeCand, null), Map.class);
        assertEquals(HttpStatus.OK, freeViews.getStatusCode());
        assertEquals(Boolean.FALSE, freeViews.getBody().get("available"));

        ResponseEntity<Map> proViews = http.exchange("/api/v1/applications/" + proApp + "/views", HttpMethod.GET, auth(proCand, null), Map.class);
        assertEquals(HttpStatus.OK, proViews.getStatusCode());
        assertEquals(Boolean.TRUE, proViews.getBody().get("available"));
        List<?> viewers = (List<?>) proViews.getBody().get("viewers");
        assertEquals(1, viewers.size());
        assertEquals(1, ((Number) proViews.getBody().get("total")).intValue());

        // Un candidat ne lit pas les vues du dossier d'un autre.
        ResponseEntity<String> foreign = http.exchange("/api/v1/applications/" + freeApp + "/views", HttpMethod.GET, auth(proCand, null), String.class);
        assertTrue(foreign.getStatusCode().is4xxClientError(), () -> "status=" + foreign.getStatusCode());
    }
}
