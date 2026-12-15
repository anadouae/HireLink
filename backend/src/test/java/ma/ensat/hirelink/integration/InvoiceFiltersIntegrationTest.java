package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.model.BillingInvoice;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.BillingInvoiceRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.security.ClientInfo;
import ma.ensat.hirelink.security.JwtService;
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

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Les filtres, les totaux et la pagination des listes de factures sont calculés côté serveur. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class InvoiceFiltersIntegrationTest {

    @Autowired TestRestTemplate http;
    @Autowired UserRepository users;
    @Autowired BillingInvoiceRepository invoices;
    @Autowired BillingCatalogService billing;
    @Autowired OrganizationService organizations;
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

    private HttpEntity<Object> json(String token, Object body) {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(token);
        h.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, h);
    }

    private HttpEntity<Void> auth(String token) {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(token);
        return new HttpEntity<>(h);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> list(String token, String query) {
        ResponseEntity<Map> res = http.exchange("/api/v1/billing/invoices?" + query, HttpMethod.GET, auth(token), Map.class);
        assertEquals(HttpStatus.OK, res.getStatusCode(), () -> String.valueOf(res.getBody()));
        return res.getBody();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> rowsOf(Map<String, Object> page) {
        return (List<Map<String, Object>>) page.get("rows");
    }

    /** Le corps brut d'une réponse Map devient une liste de lignes typée : sinon le compilateur efface tout. */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> rowsOf(ResponseEntity<Map> res) {
        return rowsOf((Map<String, Object>) res.getBody());
    }

    private double dnb(Object value) {
        return value instanceof Number n ? n.doubleValue() : 0.0;
    }

    /** Un candidat avec deux packs payés (dont un ancien) et un abonnement non payé. */
    private Map<String, Object> compteAvecFactures() {
        User candidate = compte(Role.CANDIDAT, "Salma Filtres");
        String token = token(users.findById(candidate.getId()).orElseThrow());
        BillingInvoice pack = billing.issuePackInvoice(candidate, "CV", "Pack CV et LinkedIn", 299, "CAP-FILT-1", "Pack de test");
        BillingInvoice ancien = billing.issuePackInvoice(candidate, "SIM", "Pack simulation", 249, "CAP-FILT-2", "Pack de test");
        Instant avant = Instant.now().minus(60, ChronoUnit.DAYS);
        ancien.setIssuedAt(avant);
        ancien.setPaidAt(avant);
        invoices.save(ancien);
        ResponseEntity<Map> sub = http.exchange("/api/v1/billing/subscribe", HttpMethod.POST, json(token, Map.of("cycle", "month")), Map.class);
        assertEquals(HttpStatus.OK, sub.getStatusCode(), () -> String.valueOf(sub.getBody()));
        Map<String, Object> compte = new java.util.LinkedHashMap<>();
        compte.put("token", token);
        compte.put("packNumber", pack.getNumber());
        compte.put("ancienNumber", ancien.getNumber());
        return compte;
    }

    @Test
    void lesFiltresDeFacturesViennentDuServeur() {
        Map<String, Object> setup = compteAvecFactures();
        String token = String.valueOf(setup.get("token"));

        Map<String, Object> tout = list(token, "scope=mine");
        assertEquals(3, dnb(tout.get("count")), "trois factures attendues");
        assertEquals(3, rowsOf(tout).size());
        double payees = rowsOf(tout).stream().filter(r -> "PAYEE".equals(r.get("status")))
                .mapToDouble(r -> dnb(r.get("amountTtc"))).sum();
        double due = rowsOf(tout).stream().filter(r -> "NON_PAYEE".equals(r.get("status")))
                .mapToDouble(r -> dnb(r.get("amountTtc"))).sum();
        assertEquals(payees, dnb(tout.get("paidTtc")), "le total encaissé vient du serveur");
        assertEquals(due, dnb(tout.get("dueTtc")), "le reste à recevoir vient du serveur");
        assertEquals("date:desc", tout.get("sort"));

        Map<String, Object> payeesSeules = list(token, "scope=mine&status=PAYEE");
        assertEquals(2, dnb(payeesSeules.get("count")));
        assertTrue(rowsOf(payeesSeules).stream().allMatch(r -> "PAYEE".equals(r.get("status"))));

        Map<String, Object> packs = list(token, "scope=mine&type=PACK");
        assertEquals(2, dnb(packs.get("count")));
        Map<String, Object> abonnements = list(token, "scope=mine&type=SUBSCRIPTION");
        assertEquals(1, dnb(abonnements.get("count")));
        assertEquals("NON_PAYEE", rowsOf(abonnements).get(0).get("status"));

        String seuil = LocalDate.now().minus(30, ChronoUnit.DAYS).toString();
        assertEquals(2, dnb(list(token, "scope=mine&from=" + seuil).get("count")), "le pack de il y a 60 jours sort de la fenêtre");
        assertEquals(1, dnb(list(token, "scope=mine&to=" + seuil).get("count")), "la borne haute est inclusive");
        assertEquals(seuil, list(token, "scope=mine&from=" + seuil).get("from"));

        Map<String, Object> uneFormule = list(token, "scope=mine&plan=PACK_CV");
        assertEquals(1, dnb(uneFormule.get("count")));
        assertEquals("Pack CV et LinkedIn", rowsOf(uneFormule).get(0).get("planLabel"));

        Map<String, Object> recherche = list(token, "scope=mine&q=" + setup.get("ancienNumber"));
        assertEquals(1, dnb(recherche.get("count")), "la recherche porte sur le numéro de facture");

        List<Map<String, Object>> croissant = rowsOf(list(token, "scope=mine&sort=amount:asc"));
        assertTrue(dnb(croissant.get(0).get("amountTtc")) <= dnb(croissant.get(croissant.size() - 1).get("amountTtc")));
        List<Map<String, Object>> decroissant = rowsOf(list(token, "scope=mine&sort=amount:desc"));
        assertTrue(dnb(decroissant.get(0).get("amountTtc")) >= dnb(decroissant.get(decroissant.size() - 1).get("amountTtc")));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> formules = (List<Map<String, Object>>) tout.get("plans");
        assertTrue(formules.size() >= 3, "le front reçoit la liste réelle des formules et packs");
        assertTrue(formules.stream().anyMatch(p -> "PACK".equals(p.get("type")) && "PACK_CV".equals(p.get("code"))));
        assertEquals(1.0, formules.stream().filter(p -> "PACK_CV".equals(p.get("code")))
                .mapToDouble(p -> dnb(p.get("count"))).findFirst().orElse(0.0), "le compte des options vient du serveur");
    }

    @Test
    void laPaginationNeChangePasLesTotaux() {
        Map<String, Object> setup = compteAvecFactures();
        String token = String.valueOf(setup.get("token"));

        Map<String, Object> page0 = list(token, "scope=mine&size=1&page=0");
        assertEquals(1, rowsOf(page0).size());
        assertEquals(3, dnb(page0.get("count")), "le compteur porte sur le filtre entier, pas sur la page");
        assertEquals(3, dnb(page0.get("pageCount")));
        Map<String, Object> page2 = list(token, "scope=mine&size=1&page=2");
        assertEquals(2, dnb(page2.get("page")));
        assertEquals(1, rowsOf(page2).size());

        Map<String, Object> horsPlage = list(token, "scope=mine&size=1&page=40");
        assertEquals(2, dnb(horsPlage.get("page")), "une page hors de la liste retombe sur la dernière page");
        assertEquals(1, rowsOf(horsPlage).size());

        assertEquals(dnb(page0.get("paidTtc")), dnb(page2.get("paidTtc")), "les totaux sont indépendants de la page");
        assertEquals(dnb(page0.get("dueTtc")), dnb(page2.get("dueTtc")));

        List<String> numeros = rowsOf(list(token, "scope=mine&size=1&page=0")).stream()
                .map(r -> String.valueOf(r.get("number"))).toList();
        List<String> toutes = rowsOf(list(token, "scope=mine")).stream()
                .map(r -> String.valueOf(r.get("number"))).toList();
        assertTrue(toutes.containsAll(numeros));
    }

    @Test
    void lesFiltresInvalidesSontRejetesEnFrancais() {
        Map<String, Object> setup = compteAvecFactures();
        String token = String.valueOf(setup.get("token"));

        ResponseEntity<String> date = http.exchange("/api/v1/billing/invoices?scope=mine&from=2026-13-99",
                HttpMethod.GET, auth(token), String.class);
        assertEquals(HttpStatus.BAD_REQUEST, date.getStatusCode());
        assertTrue(date.getBody().contains("Date invalide"), () -> String.valueOf(date.getBody()));

        ResponseEntity<String> ordre = http.exchange("/api/v1/billing/invoices?scope=mine&from=2026-06-01&to=2026-05-01",
                HttpMethod.GET, auth(token), String.class);
        assertEquals(HttpStatus.BAD_REQUEST, ordre.getStatusCode());
        assertTrue(ordre.getBody().contains("postérieure"), () -> String.valueOf(ordre.getBody()));

        ResponseEntity<String> statut = http.exchange("/api/v1/billing/invoices?scope=mine&status=FOIREUSE",
                HttpMethod.GET, auth(token), String.class);
        assertEquals(HttpStatus.BAD_REQUEST, statut.getStatusCode());
        assertTrue(statut.getBody().contains("statut"), () -> String.valueOf(statut.getBody()));

        ResponseEntity<String> type = http.exchange("/api/v1/billing/invoices?scope=mine&type=FOIREUSE",
                HttpMethod.GET, auth(token), String.class);
        assertEquals(HttpStatus.BAD_REQUEST, type.getStatusCode());
        assertTrue(type.getBody().contains("type"), () -> String.valueOf(type.getBody()));

        ResponseEntity<String> tri = http.exchange("/api/v1/billing/invoices?scope=mine&sort=montant:hiperp",
                HttpMethod.GET, auth(token), String.class);
        assertEquals(HttpStatus.BAD_REQUEST, tri.getStatusCode());
        assertTrue(tri.getBody().contains("Tri de factures inconnu"), () -> String.valueOf(tri.getBody()));

        ResponseEntity<String> longue = http.exchange("/api/v1/billing/invoices?scope=mine&q=" + "a".repeat(90),
                HttpMethod.GET, auth(token), String.class);
        assertEquals(HttpStatus.BAD_REQUEST, longue.getStatusCode());
        assertTrue(longue.getBody().contains("Recherche trop longue"), () -> String.valueOf(longue.getBody()));

        ResponseEntity<String> taille = http.exchange("/api/v1/billing/invoices?scope=mine&size=0",
                HttpMethod.GET, auth(token), String.class);
        assertEquals(HttpStatus.BAD_REQUEST, taille.getStatusCode());
        assertTrue(taille.getBody().contains("par page"), () -> String.valueOf(taille.getBody()));

        ResponseEntity<String> page = http.exchange("/api/v1/billing/invoices?scope=mine&page=abc",
                HttpMethod.GET, auth(token), String.class);
        assertEquals(HttpStatus.BAD_REQUEST, page.getStatusCode());
        assertTrue(page.getBody().contains("pas un nombre"), () -> String.valueOf(page.getBody()));
    }

    @Test
    void leScopeEntrepriseResteReserveAuxRecruteurs() {
        Map<String, Object> setup = compteAvecFactures();
        ResponseEntity<String> refus = http.exchange("/api/v1/billing/invoices?scope=company",
                HttpMethod.GET, auth(String.valueOf(setup.get("token"))), String.class);
        assertEquals(HttpStatus.FORBIDDEN, refus.getStatusCode());
        assertTrue(refus.getBody().contains("entreprise"), () -> String.valueOf(refus.getBody()));
    }

    @Test
    void lAdminFiltreToutesLesFacturesEtVoitLesPacksDansLesRevenus() {
        Map<String, Object> setup = compteAvecFactures();
        User owner = compte(Role.RECRUTEUR, "Rania Test");
        String nomEntreprise = "AtlasFiltres" + owner.getId();
        organizations.createOwned(owner, nomEntreprise, "001122334455667");
        String ownerToken = token(users.findById(owner.getId()).orElseThrow());
        ResponseEntity<Map> prepare = http.exchange("/api/v1/billing/subscribe", HttpMethod.POST,
                json(ownerToken, Map.of("cycle", "month")), Map.class);
        assertEquals(HttpStatus.OK, prepare.getStatusCode(), () -> String.valueOf(prepare.getBody()));

        User admin = compte(Role.ADMINISTRATEUR, "Admin Filtres");
        String adminToken = token(admin);

        ResponseEntity<Map> parEntreprise = http.exchange("/api/v1/admin/invoices?q=" + nomEntreprise,
                HttpMethod.GET, auth(adminToken), Map.class);
        assertEquals(HttpStatus.OK, parEntreprise.getStatusCode(), () -> String.valueOf(parEntreprise.getBody()));
        assertTrue(dnb(parEntreprise.getBody().get("count")) >= 1, "la recherche texte atteint le nom de l'entreprise");
        assertTrue(rowsOf(parEntreprise).stream().allMatch(r -> nomEntreprise.equals(r.get("organization"))));
        ResponseEntity<Map> aboEntreprise = http.exchange("/api/v1/admin/invoices?type=SUBSCRIPTION&q=" + nomEntreprise,
                HttpMethod.GET, auth(adminToken), Map.class);
        assertEquals(HttpStatus.OK, aboEntreprise.getStatusCode());
        assertEquals("NON_PAYEE", rowsOf(aboEntreprise).get(0).get("status"));

        ResponseEntity<Map> parType = http.exchange("/api/v1/admin/invoices?type=PACK&q=" + setup.get("packNumber"),
                HttpMethod.GET, auth(adminToken), Map.class);
        assertEquals(HttpStatus.OK, parType.getStatusCode());
        assertEquals(1, dnb(parType.getBody().get("count")));
        assertEquals("PACK_CV", rowsOf(parType).get(0).get("plan"));

        ResponseEntity<Map> tous = http.exchange("/api/v1/admin/invoices", HttpMethod.GET, auth(adminToken), Map.class);
        assertEquals(HttpStatus.OK, tous.getStatusCode());
        assertTrue(dnb(tous.getBody().get("count")) >= 4, "l'administration voit les factures des deux périmètres");
        assertNotNull(tous.getBody().get("paidTtc"));
        assertNotNull(tous.getBody().get("dueTtc"));

        ResponseEntity<Map> refuse = http.exchange("/api/v1/admin/invoices", HttpMethod.GET,
                auth(String.valueOf(setup.get("token"))), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, refuse.getStatusCode(), "seul l'administration liste toutes les factures");

        ResponseEntity<Map> charts = http.exchange("/api/v1/admin/charts", HttpMethod.GET, auth(adminToken), Map.class);
        assertEquals(HttpStatus.OK, charts.getStatusCode());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> revenus = (List<Map<String, Object>>) charts.getBody().get("revenueByMonth");
        assertNotNull(revenus, "la série mensuelle des encaissements est servie");
        assertEquals(12, revenus.size());
        Map<String, Object> ceMois = revenus.get(revenus.size() - 1);
        assertEquals(YearMonth.now(ZoneId.of("Africa/Casablanca")).toString(), String.valueOf(ceMois.get("month")));
        double packTtc = dnb(ceMois.get("packTtc"));
        double souscriptionTtc = dnb(ceMois.get("subscriptionTtc"));
        assertTrue(packTtc >= 299, "les revenus des packs apparaissent dans le graphique");
        assertTrue(Math.abs(dnb(ceMois.get("totalTtc")) - (packTtc + souscriptionTtc)) < 0.02,
                "le total mensuel égale abonnements plus packs");
    }
}
