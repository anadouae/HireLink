package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.model.Application;
import ma.ensat.hirelink.model.ApplicationStatus;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.OrgRole;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.ApplicationRepository;
import ma.ensat.hirelink.repository.JobOfferRepository;
import ma.ensat.hirelink.repository.OrganizationRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.security.ClientInfo;
import ma.ensat.hirelink.security.JwtService;
import ma.ensat.hirelink.service.OrganizationService;
import ma.ensat.hirelink.service.SessionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 4 — C4 et C8 : la liste « Mes candidatures » arrive dans un ordre serveur déterministe,
 * et l'abonnement lu par le titulaire vient du serveur (mêmes libellés que la fiche d'administration).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CandidateApplicationsOrderAndSubscriptionIntegrationTest {

    @Autowired TestRestTemplate http;
    @Autowired UserRepository users;
    @Autowired ApplicationRepository applications;
    @Autowired JobOfferRepository offers;
    @Autowired OrganizationRepository organisations;
    @Autowired OrganizationService organizations;
    @Autowired SessionService sessions;
    @Autowired JwtService jwt;

    private String token(User user) {
        return jwt.generate(user, sessions.create(user, new ClientInfo("127.0.0.1", "itest")).session().getId().toString());
    }

    private User compte(Role role, String nom, PlanTier tier) {
        User user = new User();
        user.setEmail(role.name().toLowerCase() + "-" + Long.toHexString(System.nanoTime()) + "@test.hirelink.local");
        user.setFullName(nom);
        user.setFirstName(nom);
        user.setRole(role);
        user.setPlanTier(tier);
        user.setEmailVerified(true);
        user.setProfileComplete(true);
        user.setPasswordHash("$2a$10$integrationtestnopasswordhashunused000000000000000000");
        return users.save(user);
    }

    private HttpEntity<Void> auth(String token) {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(token);
        return new HttpEntity<>(h);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> list(String token, String path) {
        ResponseEntity<List> res = http.exchange(path, HttpMethod.GET, auth(token), List.class);
        assertEquals(HttpStatus.OK, res.getStatusCode(), () -> String.valueOf(res.getBody()));
        return (List<Map<String, Object>>) res.getBody();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(String token, String path) {
        ResponseEntity<Map> res = http.exchange(path, HttpMethod.GET, auth(token), Map.class);
        assertEquals(HttpStatus.OK, res.getStatusCode(), () -> String.valueOf(res.getBody()));
        return res.getBody();
    }

    private JobOffer offre(User recruteur, String titre) {
        JobOffer offer = new JobOffer();
        offer.setTitle(titre);
        offer.setDescription("Développement de la plateforme HireLink en Spring Boot, poste à Rabat.");
        offer.setContractType("CDI");
        offer.setLocation("Rabat");
        offer.setPublished(true);
        offer.setRecruiter(recruteur);
        return offers.saveAndFlush(offer);
    }

    private Application candidature(User candidate, JobOffer offer, Instant submittedAt) {
        Application app = new Application();
        app.setCandidate(candidate);
        app.setJobOffer(offer);
        app.setStatus(ApplicationStatus.SUBMITTED);
        app.setCvSource("PROFILE");
        app.setSubmittedAt(submittedAt);
        return applications.saveAndFlush(app);
    }

    @Test
    void mesCandidaturesViennentDansUnOrdreServeurDeterministe() {
        User owner = compte(Role.RECRUTEUR, "Leila Tri", PlanTier.ESSENTIEL);
        JobOffer a = offre(owner, "Offre tri A " + owner.getId());
        JobOffer b = offre(owner, "Offre tri B " + owner.getId());
        JobOffer c = offre(owner, "Offre tri C " + owner.getId());
        JobOffer d = offre(owner, "Offre tri D " + owner.getId());
        User candidate = compte(Role.CANDIDAT, "Ibtissam Tri", PlanTier.GRATUIT);
        Instant maintenant = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        Application vieille = candidature(candidate, a, maintenant.minus(9, ChronoUnit.DAYS));
        Application recente = candidature(candidate, b, maintenant.minus(2, ChronoUnit.DAYS));
        // Deux envois au même instant : l'identifiant doit départager, sinon l'ordre change à chaque lecture.
        Application jour1 = candidature(candidate, c, maintenant);
        Application jour2 = candidature(candidate, d, maintenant);

        List<Long> ids = list(token(candidate), "/api/v1/applications/mine").stream()
                .map(row -> ((Number) row.get("id")).longValue())
                .toList();

        List<Long> attendu = List.of(jour2.getId(), jour1.getId(), recente.getId(), vieille.getId());
        assertEquals(attendu, ids, "la plus récente en tête, l'identifiant départage les envois simultanés");
        assertEquals(ids, list(token(candidate), "/api/v1/applications/mine").stream()
                .map(row -> ((Number) row.get("id")).longValue()).toList(), "le même appel rend le même ordre");
    }

    @Test
    void labonnementDuCandidatSeLitDepuisLeServeurEtSeResilie() {
        User candidate = compte(Role.CANDIDAT, "Salma Abonnement", PlanTier.GRATUIT);
        String tok = token(candidate);

        Map<String, Object> gratuit = map(tok, "/api/v1/billing/subscription");
        assertEquals("user", gratuit.get("party"));
        assertEquals(candidate.getId().longValue(), ((Number) gratuit.get("partyId")).longValue());
        assertEquals("GRATUIT", gratuit.get("planTier"));
        assertEquals(Boolean.FALSE, gratuit.get("paidPlan"));
        assertEquals(Boolean.FALSE, gratuit.get("canCancel"), "rien à résilier sans abonnement payant");
        assertEquals("Sans abonnement payant", gratuit.get("statusLabel"));
        assertEquals("", gratuit.get("renewsAtText"));

        candidate.setPlanTier(PlanTier.PERFORMANCE);
        Instant fin = Instant.now().plus(20, ChronoUnit.DAYS);
        candidate.setSubscriptionEndsAt(fin);
        candidate = users.saveAndFlush(candidate);

        Map<String, Object> paye = map(tok, "/api/v1/billing/subscription");
        assertEquals(Boolean.TRUE, paye.get("paidPlan"));
        assertEquals(Boolean.TRUE, paye.get("canCancel"));
        assertEquals(Boolean.FALSE, paye.get("cancelAtPeriodEnd"));
        assertTrue(String.valueOf(paye.get("statusLabel")).startsWith("Actif jusqu'au "),
                "la date de fin est annoncée avant toute résiliation");
        assertTrue(String.valueOf(paye.get("renewsAtText")).matches("\\d{2}/\\d{2}/\\d{4}"),
                "JJ/MM/AAAA, jamais un instant brut");

        ResponseEntity<Map> resilie = http.exchange("/api/v1/billing/subscription",
                HttpMethod.DELETE, auth(tok), Map.class);
        assertEquals(HttpStatus.OK, resilie.getStatusCode(), () -> String.valueOf(resilie.getBody()));
        String message = String.valueOf(resilie.getBody().get("message"));
        String date = String.valueOf(resilie.getBody().get("accessUntilText"));
        assertTrue(message.contains("jusqu'au " + date), "le message reprend la date lisible");
        assertFalse(message.matches("(?s).*\\d{4}-\\d{2}-\\d{2}T.*"), "aucun timestamp ISO dans une phrase destinée à un humain");
        assertTrue(date.matches("\\d{2}/\\d{2}/\\d{4}"));

        Map<String, Object> apres = map(tok, "/api/v1/billing/subscription");
        assertEquals(Boolean.TRUE, apres.get("cancelAtPeriodEnd"));
        assertEquals(Boolean.FALSE, apres.get("canCancel"), "déjà résilié : plus aucune action proposée");
        assertTrue(String.valueOf(apres.get("statusLabel")).startsWith("Résilié · accès jusqu'au "));
        assertTrue(fin.isAfter(Instant.now()), "la résiliation laisse l'accès ouvert jusqu'à la date payée");
    }

    @Test
    void labonnementDuRecruteurEstCeluiDeSonEntreprise() {
        User owner = compte(Role.RECRUTEUR, "Karim Abonnement", PlanTier.ESSENTIEL);
        Organization org = organizations.createOwned(owner, "Atlas Abonnement " + owner.getId(), null);
        org.setPlanTier(PlanTier.PROFESSIONNEL);
        org.setSubscriptionEndsAt(Instant.now().plus(12, ChronoUnit.DAYS));
        organisations.saveAndFlush(org);
        User member = compte(Role.RECRUTEUR, "Nadia Membre", PlanTier.ESSENTIEL);
        organizations.joinOrganization(member, org, OrgRole.RECRUTEUR);

        Map<String, Object> bloc = map(token(owner), "/api/v1/billing/subscription");
        assertEquals("organization", bloc.get("party"));
        assertEquals(org.getId().longValue(), ((Number) bloc.get("partyId")).longValue());
        assertEquals("PROFESSIONNEL", bloc.get("planTier"), "le recruteur lit la formule de son entreprise");
        assertEquals(Boolean.TRUE, bloc.get("canCancel"), "seul le créateur peut résilier");
        assertTrue(String.valueOf(bloc.get("statusLabel")).startsWith("Actif jusqu'au "));

        Map<String, Object> membre = map(token(member), "/api/v1/billing/subscription");
        assertEquals(org.getId().longValue(), ((Number) membre.get("partyId")).longValue());
        assertEquals(Boolean.FALSE, membre.get("canCancel"), "l'interface ne propose pas ce que le serveur refuserait");
    }

    @Test
    void labsenceDabonnementEstUnEtatLisible() {
        User recruteurSansOrg = compte(Role.RECRUTEUR, "Youssef Sans Entreprise", PlanTier.ESSENTIEL);
        ResponseEntity<String> res = http.exchange("/api/v1/billing/subscription",
                HttpMethod.GET, auth(token(recruteurSansOrg)), String.class);
        assertEquals(HttpStatus.FORBIDDEN, res.getStatusCode(), () -> String.valueOf(res.getBody()));
        assertTrue(String.valueOf(res.getBody()).contains("organisation"),
                "le recruteur sans entreprise reçoit une explication, pas une erreur technique");
    }
}
