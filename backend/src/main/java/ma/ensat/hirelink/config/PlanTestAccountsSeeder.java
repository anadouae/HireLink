package ma.ensat.hirelink.config;

import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.OrganizationRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.service.OrganizationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Données de démonstration des formules Gratuit / Pro. Aucun expert n'est créé : les experts et leurs
 * avis sont de vraies données, saisies via le parcours d'inscription puis vérifiées par l'administrateur.
 * Actif avec {@code hirelink.demo.enabled=true} (désactivé par défaut en production). Idempotent :
 * un compte existant n'est jamais recréé ni dupliqué ; seule sa formule de test est remise en place.
 */
@Component
@Order(100)
public class PlanTestAccountsSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PlanTestAccountsSeeder.class);

    public static final String PRO_RECRUITER = "pro.recruteur@hirelink.test";
    public static final String FREE_RECRUITER = "gratuit.recruteur@hirelink.test";
    public static final String PRO_CANDIDATE = "pro.candidat@hirelink.test";
    public static final String FREE_CANDIDATE = "gratuit.candidat@hirelink.test";
    public static final String PASSWORD = "TestPro2026!";


    private final boolean enabled;
    private final UserRepository users;
    private final OrganizationRepository organizations;
    private final OrganizationService organizationService;
    private final ma.ensat.hirelink.service.VerificationService verificationService;
    private final PasswordEncoder encoder;

    public PlanTestAccountsSeeder(
            @Value("${hirelink.demo.enabled:false}") boolean enabled,
            UserRepository users, OrganizationRepository organizations, OrganizationService organizationService,
            ma.ensat.hirelink.service.VerificationService verificationService,
            PasswordEncoder encoder) {
        this.enabled = enabled;
        this.users = users;
        this.organizations = organizations;
        this.organizationService = organizationService;
        this.verificationService = verificationService;
        this.encoder = encoder;
    }

    public boolean isEnabled() { return enabled; }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) return;
        try {
            seed();
        } catch (RuntimeException e) {
            // Les données de démonstration ne doivent jamais empêcher le démarrage (ex. migration V036 non appliquée).
            log.warn("Mode démonstration : comptes de test non créés ({}). Vérifiez que V036 est appliquée.", e.getMessage());
        }
    }

    public void seed() {
        recruiter(PRO_RECRUITER, "Rania Tahiri", "Nova Talents", PlanTier.PROFESSIONNEL);
        recruiter(FREE_RECRUITER, "Hamza Lahlou", "Atlas Startup", PlanTier.ESSENTIEL);
        User pro = candidate(PRO_CANDIDATE, "Salma Bennis", PlanTier.PERFORMANCE);
        if (pro.getSubscriptionEndsAt() == null || pro.getSubscriptionEndsAt().isBefore(Instant.now())) {
            pro.setSubscriptionEndsAt(Instant.now().plus(30, ChronoUnit.DAYS));
        }
        pro.setCancelAtPeriodEnd(false);
        users.save(pro);
        candidate(FREE_CANDIDATE, "Mehdi Kettani", PlanTier.GRATUIT);
        log.info("Mode démonstration : comptes de test créés ou vérifiés. Identifiants : docs/COMPTES_DE_TEST.md");
    }

    /** Métadonnées des comptes de démonstration, sans mot de passe. Liste vide si le mode démo est inactif. */
    public List<Map<String, Object>> demoAccounts() {
        List<Map<String, Object>> out = new ArrayList<>();
        if (!enabled) return out;
        add(out, "Recruteur HireLink Pro", "Entreprise", PRO_RECRUITER);
        add(out, "Recruteur Gratuit", "Entreprise", FREE_RECRUITER);
        add(out, "Candidat Pro", "Candidat", PRO_CANDIDATE);
        add(out, "Candidat Gratuit", "Candidat", FREE_CANDIDATE);
        return out;
    }

    private void add(List<Map<String, Object>> out, String label, String role, String email) {
        if (users.findByEmailIgnoreCase(email).isEmpty()) return;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("label", label);
        m.put("role", role);
        m.put("email", email);
        out.add(m);
    }

    private User base(String email, String name, Role role, String password) {
        User u = users.findByEmailIgnoreCase(email).orElseGet(() -> {
            User created = new User();
            created.setEmail(email);
            created.setFullName(name);
            created.setRole(role);
            created.setMustSetPassword(false);
            created.setEmailVerified(true);
            created.setActive(true);
            created.setProfileComplete(true);
            created.setDemo(true);
            created.setPasswordHash(encoder.encode(password));
            return users.save(created);
        });
        if (!u.isDemo()) {
            // Les comptes de test créés avant V047 doivent aussi porter le badge « Démo ».
            u.setDemo(true);
            u = users.save(u);
        }
        return u;
    }

    private void recruiter(String email, String name, String company, PlanTier tier) {
        User r = base(email, name, Role.RECRUTEUR, PASSWORD);
        if (r.getCompany() == null) r.setCompany(company);
        r.setPlanTier(tier);
        users.save(r);
        Organization org = organizationService.ensureForRecruiter(r);
        Organization fresh = organizations.findById(org.getId()).orElse(org);
        fresh.setPlanTier(tier);
        if (tier == PlanTier.PROFESSIONNEL
                && (fresh.getSubscriptionEndsAt() == null || fresh.getSubscriptionEndsAt().isBefore(Instant.now()))) {
            fresh.setSubscriptionEndsAt(Instant.now().plus(30, ChronoUnit.DAYS));
        }
        organizations.save(fresh);
        r.setAssignedOrgId(fresh.getId());
        users.save(r);
        // Les comptes de démonstration doivent pouvoir publier dès le premier lancement.
        try {
            organizationService.recheck(r);
        } catch (RuntimeException ex) {
            log.warn("Vérification démo {} : {}", fresh.getName(), ex.getMessage());
        }
        verificationService.seedApprovedRecruiterCase(r, fresh);
    }

    private User candidate(String email, String name, PlanTier tier) {
        User c = base(email, name, Role.CANDIDAT, PASSWORD);
        if (c.getSkills() == null || c.getSkills().isBlank()) {
            c.setSkills("Java,Spring Boot,MySQL,REST,Git,Docker,Anglais (B2),Français (C1)");
            c.setSoughtRoles("Développeur Full-Stack Java / Spring");
            c.setPreferredLocations("Casablanca,Rabat,Hybride");
            c.setPreferredContracts("CDI,Stage");
            c.setExperienceLevel("Junior");
        }
        c.setPlanTier(tier);
        return users.save(c);
    }
}
