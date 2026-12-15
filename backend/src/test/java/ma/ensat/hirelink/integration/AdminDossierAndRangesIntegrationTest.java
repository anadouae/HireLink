package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.model.Application;
import ma.ensat.hirelink.model.ApplicationStatus;
import ma.ensat.hirelink.model.BillingInvoice;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.PrepPack;
import ma.ensat.hirelink.model.PrepReservation;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.ApplicationRepository;
import ma.ensat.hirelink.repository.BillingInvoiceRepository;
import ma.ensat.hirelink.repository.JobOfferRepository;
import ma.ensat.hirelink.repository.OrganizationRepository;
import ma.ensat.hirelink.repository.PrepPackRepository;
import ma.ensat.hirelink.repository.PrepReservationRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.security.ClientInfo;
import ma.ensat.hirelink.security.JwtService;
import ma.ensat.hirelink.service.AdminDossierService;
import ma.ensat.hirelink.service.BillingCatalogService;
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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fiche détail d'un compte (A4), facturation d'une entreprise (A3), encaissements séparés (A2)
 * et filtre de date des offres (A7) : les chiffres lus par l'administration viennent du serveur.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminDossierAndRangesIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Africa/Casablanca");

    @Autowired TestRestTemplate http;
    @Autowired UserRepository users;
    @Autowired OrganizationService organizations;
    @Autowired OrganizationRepository organisations;
    @Autowired BillingCatalogService billing;
    @Autowired BillingInvoiceRepository invoices;
    @Autowired ApplicationRepository applications;
    @Autowired JobOfferRepository offers;
    @Autowired PrepPackRepository packs;
    @Autowired PrepReservationRepository reservations;
    @Autowired AdminDossierService dossierService;
    @Autowired SessionService sessions;
    @Autowired JwtService jwt;

    private String token(User user) {
        return jwt.generate(user, sessions.create(user, new ClientInfo("127.0.0.1", "itest")).session().getId().toString());
    }

    private User compte(Role role, String nom) {
        User user = new User();
        user.setEmail(role.name().toLowerCase() + "-" + Long.toHexString(System.nanoTime()) + "@test.hirelink.local");
        user.setFullName(nom);
        user.setFirstName(nom);
        user.setRole(role);
        user.setPlanTier(role == Role.CANDIDAT ? PlanTier.GRATUIT : PlanTier.ESSENTIEL);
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

    private HttpEntity<Object> json(String token, Object body) {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(token);
        h.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, h);
    }

    private ResponseEntity<Map> get(String token, String path) {
        return http.exchange(path, HttpMethod.GET, auth(token), Map.class);
    }

    private ResponseEntity<String> getText(String token, String path) {
        return http.exchange(path, HttpMethod.GET, auth(token), String.class);
    }

    /** /admin/offers rend une liste, pas une page : le corps se lit tel quel. */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> list(String token, String path) {
        ResponseEntity<List> res = http.exchange(path, HttpMethod.GET, auth(token), List.class);
        assertEquals(HttpStatus.OK, res.getStatusCode(), () -> String.valueOf(res.getBody()));
        return (List<Map<String, Object>>) res.getBody();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> rows(Object page) {
        return (List<Map<String, Object>>) asMap(page).get("rows");
    }

    private double num(Object value) {
        return value instanceof Number n ? n.doubleValue() : 0.0;
    }

    private Map<String, Object> dossier(String token, long id) {
        ResponseEntity<Map> res = get(token, "/api/v1/admin/users/" + id + "/dossier");
        assertEquals(HttpStatus.OK, res.getStatusCode(), () -> String.valueOf(res.getBody()));
        return res.getBody();
    }

    /** Un pack payé aujourd'hui, créé hors catalogue officiel : aucune dépendance aux données de démo. */
    private BillingInvoice packPaye(User debtor, String code, String label, int ttc) {
        return billing.issuePackInvoice(debtor, code, label, ttc, "CAP-ADM-" + code, "Pack de test");
    }

    @Test
    void laFicheDetailEstReserveeALAdministration() {
        User admin = compte(Role.ADMINISTRATEUR, "Admin Fiche");
        User candidate = compte(Role.CANDIDAT, "Salma Fiche");
        packPaye(candidate, "ADMDOC", "Pack fiche détail", 299);
        String adminToken = token(admin);
        String path = "/api/v1/admin/users/" + candidate.getId() + "/dossier";

        assertEquals(HttpStatus.FORBIDDEN, get(token(candidate), path).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, get(token(compte(Role.RECRUTEUR, "Recruteur Fiche")), path).getStatusCode());

        // Le service garde sa propre règle : il ne peut pas être appelé « par inadvertance » hors admin.
        ResponseStatusException refus = assertThrows(ResponseStatusException.class,
                () -> dossierService.dossier(candidate, candidate.getId()));
        assertEquals(HttpStatus.FORBIDDEN, refus.getStatusCode());
        assertEquals("Réservé à l'administration.", refus.getReason());
        assertEquals(HttpStatus.NOT_FOUND, get(adminToken, "/api/v1/admin/users/999999999/dossier").getStatusCode());

        Map<String, Object> sheet = dossier(adminToken, candidate.getId());
        Map<String, Object> identity = asMap(sheet.get("identity"));
        assertEquals(candidate.getId().longValue(), ((Number) identity.get("id")).longValue());
        assertEquals("Salma Fiche", identity.get("fullName"));
        assertEquals("Candidat", identity.get("roleLabel"));
        assertEquals(Boolean.TRUE, identity.get("active"));
        assertEquals("Actif", identity.get("statusLabel"));
        assertEquals("/admin/invoices?debtorId=" + candidate.getId(), identity.get("invoiceFiltersUrl"));
        assertTrue(String.valueOf(identity.get("createdAtText")).matches("\\d{2}/\\d{2}/\\d{4} \\d{2}:\\d{2}"),
                "la date de la fiche est en jj/mm/aaaa, pas un instant brut");

        Map<String, Object> block = asMap(sheet.get("billing"));
        assertEquals("user", block.get("party"));
        assertEquals(candidate.getId().longValue(), ((Number) block.get("partyId")).longValue());
        assertEquals("GRATUIT", block.get("planTier"));
        assertEquals(1.0, num(block.get("invoiceCount")));
        assertEquals(299.0, num(block.get("paidTtc")), "le total encaissé vient du serveur");
        assertEquals(0.0, num(block.get("dueTtc")));
        assertEquals("Sans abonnement payant", block.get("statusLabel"));
        assertEquals(1.0, num(asMap(sheet.get("counts")).get("invoices")));

        // Aucune donnée bancaire ni secret : la fiche se lit devant un auditeur.
        String brut = getText(adminToken, path).getBody();
        assertFalse(brut.contains("cardLast4"));
        assertFalse(brut.contains("cardBrand"));
        assertFalse(brut.contains("transactionRef"));
        assertFalse(brut.contains("passwordHash"));
        assertFalse(brut.contains("$2a$"));
    }

    @Test
    void laFicheListeCandidaturesPacksEtDecisionsRecues() {
        User admin = compte(Role.ADMINISTRATEUR, "Admin Dossier");
        String adminToken = token(admin);
        User owner = compte(Role.RECRUTEUR, "Nadia Dossier");
        Organization org = organizations.createOwned(owner, "Atlas Dossier " + owner.getId(), null);
        User candidate = compte(Role.CANDIDAT, "Imane Dossier");

        JobOffer offer = new JobOffer();
        offer.setTitle("Ingénieur dossier " + owner.getId());
        offer.setDescription("Conception d'applications web pour la plateforme HireLink, poste à Rabat.");
        offer.setContractType("CDI");
        offer.setLocation("Rabat");
        offer.setPublished(true);
        offer.setRecruiter(owner);
        offer.setOrganization(org);
        offer = offers.saveAndFlush(offer);

        Application app = new Application();
        app.setCandidate(candidate);
        app.setJobOffer(offer);
        app.setStatus(ApplicationStatus.SUBMITTED);
        app.setCvSource("PROFILE");
        applications.saveAndFlush(app);

        PrepPack pack = new PrepPack();
        pack.setCode("ADMRSV" + Long.toHexString(System.nanoTime()));
        pack.setLabel("Pack dossier test");
        pack.setPriceTtcMad(599);
        pack.setActive(true);
        pack = packs.saveAndFlush(pack);
        PrepReservation r = new PrepReservation();
        r.setCandidate(candidate);
        r.setPack(pack);
        r.setStatus("PENDING");
        r.setPaymentStatus("UNPAID");
        r.setAmountTtc(pack.getPriceTtcMad());
        reservations.saveAndFlush(r);

        // Décision prise « sur » le candidat : elle doit apparaître dans SON historique, sans qu'il en soit l'auteur.
        ResponseEntity<Map> suspendu = http.exchange("/api/v1/admin/users/" + candidate.getId() + "/active",
                HttpMethod.PATCH, json(adminToken, Map.of("active", false)), Map.class);
        assertEquals(HttpStatus.OK, suspendu.getStatusCode(), () -> String.valueOf(suspendu.getBody()));

        Map<String, Object> sheet = dossier(adminToken, candidate.getId());
        List<Map<String, Object>> apps = asList(sheet.get("applications"));
        assertEquals(1, apps.size());
        assertEquals(offer.getId().longValue(), ((Number) apps.get(0).get("offerId")).longValue());
        assertEquals("Ingénieur dossier " + owner.getId(), apps.get(0).get("offerTitle"));
        assertEquals(org.getName(), apps.get(0).get("organization"));
        assertEquals("SUBMITTED", apps.get(0).get("status"));
        assertTrue(String.valueOf(apps.get(0).get("submittedAtText")).matches("\\d{2}/\\d{2}/\\d{4} \\d{2}:\\d{2}"));

        List<Map<String, Object>> reserved = asList(sheet.get("reservations"));
        assertEquals(1, reserved.size());
        assertEquals("Pack dossier test", reserved.get(0).get("packLabel"));
        assertEquals(599.0, num(reserved.get(0).get("amountTtc")));
        assertEquals("", reserved.get(0).get("trainer"), "sans formateur attribué la fiche ne devine rien");

        Map<String, Object> counts = asMap(sheet.get("counts"));
        assertEquals(1.0, num(counts.get("applications")));
        assertEquals(1.0, num(counts.get("reservations")));

        List<Map<String, Object>> history = asList(sheet.get("history"));
        assertTrue(history.stream().anyMatch(h -> "USER_SUSPENDED".equals(h.get("action"))
                        && Boolean.FALSE.equals(h.get("self"))),
                "l'historique montre aussi ce qui a été décidé sur le compte");
        assertFalse(history.isEmpty());

        // La fiche de l'administrateur garde, elle, la trace de ses propres lectures.
        List<Map<String, Object>> adminHistory = asList(dossier(adminToken, admin.getId()).get("history"));
        assertTrue(adminHistory.stream().anyMatch(h -> "USER_DOSSIER_READ".equals(h.get("action"))
                && String.valueOf(h.get("detail")).contains(candidate.getEmail()) && Boolean.TRUE.equals(h.get("self"))));
    }

    @Test
    void leBlocFacturationEtLaListeFiltrableDisentLaMemeChose() {
        User admin = compte(Role.ADMINISTRATEUR, "Admin Facturation");
        String adminToken = token(admin);
        User owner = compte(Role.RECRUTEUR, "Karim Facturation");
        Organization org = organizations.createOwned(owner, "Atlas Facturation " + owner.getId(), null);
        org.setPlanTier(PlanTier.PROFESSIONNEL);
        org.setSubscriptionEndsAt(Instant.now().plus(20, ChronoUnit.DAYS));
        organisations.saveAndFlush(org);
        User candidate = compte(Role.CANDIDAT, "Sofia Facturation");
        packPaye(candidate, "ADMBLK", "Pack bloc facturation", 249);

        BillingInvoice entreprise = billing.issuePending(org, owner, PlanTier.PROFESSIONNEL, "month");
        entreprise.setStatus("PAYEE");
        entreprise.setPaidAt(Instant.now());
        invoices.saveAndFlush(entreprise);

        // A3 : la fiche entreprise porte sa formule, son échéance et ses totaux réels.
        Map<String, Object> fiche = asMap(get(adminToken, "/api/v1/admin/organizations/" + org.getId()).getBody());
        Map<String, Object> block = asMap(fiche.get("billing"));
        assertEquals("organization", block.get("party"));
        assertEquals(org.getId().longValue(), ((Number) block.get("partyId")).longValue());
        assertEquals("PROFESSIONNEL", block.get("planTier"));
        assertEquals(Boolean.TRUE, block.get("paidPlan"));
        assertEquals(Boolean.FALSE, block.get("cancelAtPeriodEnd"));
        assertTrue(String.valueOf(block.get("statusLabel")).startsWith("Actif jusqu'au "));
        assertTrue(String.valueOf(block.get("renewsAtText")).matches("\\d{2}/\\d{2}/\\d{4}"),
                "l'échéance est lisible, pas un instant brut");
        assertEquals(1.0, num(block.get("invoiceCount")));

        Map<String, Object> liste = asMap(get(adminToken, "/api/v1/admin/invoices?organizationId=" + org.getId()).getBody());
        assertEquals(num(block.get("invoiceCount")), num(liste.get("count")), "le bloc et la liste ont le même périmètre");
        assertEquals(num(block.get("paidTtc")), num(liste.get("paidTtc")));
        assertEquals(num(block.get("dueTtc")), num(liste.get("dueTtc")));
        assertTrue(rows(liste).stream().allMatch(row -> org.getName().equals(row.get("organization"))),
                "aucune facture d'une autre entreprise ne passe par le filtre");

        // A4 : même cohérence pour un compte, via debtorId.
        Map<String, Object> dossierBloc = asMap(dossier(adminToken, candidate.getId()).get("billing"));
        Map<String, Object> dossierListe = asMap(get(adminToken, "/api/v1/admin/invoices?debtorId=" + candidate.getId()).getBody());
        assertEquals(num(dossierBloc.get("invoiceCount")), num(dossierListe.get("count")));
        assertEquals(num(dossierBloc.get("paidTtc")), num(dossierListe.get("paidTtc")));
        assertEquals("Pack bloc facturation", rows(dossierListe).get(0).get("planLabel"));
        assertFalse(rows(liste).stream().anyMatch(row -> "PACK_ADMBLK".equals(row.get("planCode"))),
                "le pack d'un candidat sans entreprise reste hors de la fiche entreprise");
    }

    @Test
    void lesEncaissementsSeparabonnementsEtPacks() {
        User admin = compte(Role.ADMINISTRATEUR, "Admin Courbe");
        String adminToken = token(admin);
        User owner = compte(Role.RECRUTEUR, "Reda Courbe");
        Organization org = organizations.createOwned(owner, "Atlas Courbe " + owner.getId(), null);
        User candidate = compte(Role.CANDIDAT, "Nour Courbe");
        packPaye(candidate, "ADMCUR", "Pack courbe", 300);
        BillingInvoice sub = billing.issuePending(org, owner, PlanTier.PROFESSIONNEL, "month");
        sub.setStatus("PAYEE");
        sub.setPaidAt(Instant.now());
        invoices.saveAndFlush(sub);

        Map<String, Object> body = asMap(get(adminToken, "/api/v1/admin/charts?months=6").getBody());
        assertEquals(6.0, num(body.get("months")), "la période demandée est rendue au front");
        List<Map<String, Object>> months = asList(body.get("revenueByMonth"));
        assertEquals(6, months.size());
        String courant = YearMonth.now(ZONE).toString();
        Map<String, Object> ceMois = months.stream().filter(m -> courant.equals(m.get("month")))
                .findFirst().orElseThrow();
        assertTrue(num(ceMois.get("packTtc")) >= 300.0, "les packs comptent désormais dans les encaissements");
        for (Map<String, Object> m : months) {
            assertEquals(num(m.get("totalTtc")), num(m.get("subscriptionTtc")) + num(m.get("packTtc")), 0.01,
                    "abonnements + packs = total du mois");
        }
        assertEquals(courant, months.get(months.size() - 1).get("month"), "la courbe se termine au mois en cours");
        assertFalse(months.stream().anyMatch(m -> String.valueOf(m.get("month")).equals(YearMonth.now(ZONE).plusMonths(1).toString())));

        // Le serveur borne la période : le front n'invente ni minimum ni maximum.
        ResponseEntity<String> trop = getText(adminToken, "/api/v1/admin/charts?months=25");
        assertEquals(HttpStatus.BAD_REQUEST, trop.getStatusCode());
        assertTrue(trop.getBody().contains("entre 1 et 24"));
        assertEquals(HttpStatus.BAD_REQUEST, getText(adminToken, "/api/v1/admin/charts?months=abc").getStatusCode());
        assertEquals(1, asList(get(adminToken, "/api/v1/admin/charts?months=1").getBody().get("revenueByMonth")).size());
    }

    @Test
    void lesOffresSeFiltrentParDateDeCreation() {
        User admin = compte(Role.ADMINISTRATEUR, "Admin Offres");
        String adminToken = token(admin);
        User owner = compte(Role.RECRUTEUR, "Hamza Offres");
        JobOffer offer = new JobOffer();
        offer.setTitle("Développeur période " + owner.getId());
        offer.setDescription("Développement de la plateforme HireLink en Spring Boot, poste à Casablanca.");
        offer.setContractType("CDI");
        offer.setLocation("Casablanca");
        offer.setPublished(true);
        offer.setRecruiter(owner);
        offer = offers.saveAndFlush(offer);
        long id = offer.getId();

        LocalDate aujourdHui = LocalDate.now(ZONE);
        List<Map<String, Object>> toutes = list(adminToken, "/api/v1/admin/offers");
        assertTrue(toutes.stream().anyMatch(o -> id == ((Number) o.get("id")).longValue()), "sans borne, toutes les offres");
        assertTrue(toutes.stream().filter(o -> id == ((Number) o.get("id")).longValue())
                .allMatch(o -> !String.valueOf(o.get("createdAt")).isBlank()), "la colonne « Créée le » porte une vraie date");

        List<Map<String, Object>> ceJour = list(adminToken,
                "/api/v1/admin/offers?from=" + aujourdHui + "&to=" + aujourdHui);
        assertTrue(ceJour.stream().anyMatch(o -> id == ((Number) o.get("id")).longValue()), "la borne haute est inclusive");
        assertFalse(list(adminToken, "/api/v1/admin/offers?to=" + aujourdHui.minusDays(1))
                .stream().anyMatch(o -> id == ((Number) o.get("id")).longValue()), "la veille exclut l'annonce du jour");
        assertFalse(list(adminToken, "/api/v1/admin/offers?from=" + aujourdHui.plusDays(1))
                .stream().anyMatch(o -> id == ((Number) o.get("id")).longValue()), "le lendemain exclut l'annonce du jour");

        ResponseEntity<String> invalide = getText(adminToken, "/api/v1/admin/offers?from=13/05/2026");
        assertEquals(HttpStatus.BAD_REQUEST, invalide.getStatusCode());
        assertTrue(invalide.getBody().contains("Date de début invalide."));
        assertEquals(HttpStatus.FORBIDDEN, get(token(compte(Role.CANDIDAT, "Curieux Offres")), "/api/v1/admin/offers").getStatusCode());
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> asList(Object value) {
        return (List<Map<String, Object>>) value;
    }
}
