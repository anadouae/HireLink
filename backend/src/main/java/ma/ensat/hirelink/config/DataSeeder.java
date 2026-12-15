package ma.ensat.hirelink.config;

import ma.ensat.hirelink.model.*;
import ma.ensat.hirelink.repository.*;
import ma.ensat.hirelink.service.CompanyVerificationService;
import ma.ensat.hirelink.service.OrganizationService;
import ma.ensat.hirelink.service.SkillMatchingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Jeu de données opérationnel Maroc — comptes utilisables + pipeline rempli.
 * Pas de placeholders « Offre enrichie #n ».
 */
@Configuration
public class DataSeeder {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    @Value("${hirelink.seed.force-reset:false}")
    private boolean forceReset;

    @Value("${hirelink.seed.enabled:false}")
    private boolean seedEnabled;

    @Value("${hirelink.bootstrap.admin-email:}")
    private String bootstrapAdminEmail;

    @Value("${hirelink.bootstrap.admin-password:}")
    private String bootstrapAdminPassword;

    /** Évite de recalculer ~35 fois le même hachage BCrypt (coût 12) pendant l'amorçage des comptes de démonstration. */
    private static PasswordEncoder memoizing(PasswordEncoder real) {
        java.util.Map<String, String> cache = new java.util.HashMap<>();
        return new PasswordEncoder() {
            @Override public String encode(CharSequence raw) { return cache.computeIfAbsent(raw.toString(), k -> real.encode(k)); }
            @Override public boolean matches(CharSequence raw, String enc) { return real.matches(raw, enc); }
            @Override public boolean upgradeEncoding(String enc) { return real.upgradeEncoding(enc); }
        };
    }

    // Avant les comptes de test des formules (Order 100) : sur une base neuve, le seed
    // opérationnel doit voir une table users vide, sinon il se croit déjà amorcé.
    @Bean
    @org.springframework.core.annotation.Order(50)
    CommandLineRunner seedData(
            UserRepository users,
            JobOfferRepository offers,
            ApplicationRepository applications,
            RefusalReasonRepository refusalReasons,
            OrganizationService organizationService,
            OrganizationRepository organizations,
            MembershipRepository memberships,
            ApplicationStatusHistoryRepository history,
            InAppNotificationRepository notifications,
            ScorecardCriterionRepository criteria,
            ScorecardEntryRepository scoreEntries,
            AiUsageLogRepository aiLogs,
            PasswordEncoder realEncoder,
            SkillMatchingService matching,
            CompanyVerificationService companyVerificationService,
            ma.ensat.hirelink.service.OrgLogoStorage orgLogoStorage,
            ma.ensat.hirelink.repository.CompanyFollowRepository follows,
            ma.ensat.hirelink.repository.CatalogListingRepository catalogListings,
            ma.ensat.hirelink.service.CatalogListingIndexer catalogIndexer,
            ma.ensat.hirelink.service.VerificationService verificationService
    ) {
        return args -> {
            if (!seedEnabled) {
                log.info("Amorçage de données désactivé (hirelink.seed.enabled=false).");
                return;
            }

            PasswordEncoder encoder = memoizing(realEncoder);
            seedRefusalCatalog(refusalReasons);
            bootstrapAdmin(users, realEncoder);

            if (forceReset) {
                log.warn("hirelink.seed.force-reset=true — purge puis rechargement des données");
                scoreEntries.deleteAll();
                criteria.deleteAll();
                aiLogs.deleteAll();
                notifications.deleteAll();
                history.deleteAll();
                applications.deleteAll();
                follows.deleteAll();
                memberships.deleteAll();
                offers.deleteAll();
                organizations.deleteAll();
                users.deleteAll();
            }

            if (users.count() == 0) {
                seedOperational(
                        users, offers, applications, organizationService,
                        history, notifications,
                        criteria, scoreEntries, aiLogs, encoder, matching,
                        organizations, verificationService
                );
            } else {
                log.info("Seed OK — {} users, {} offres, {} candidatures, {} motifs",
                        users.count(), offers.count(), applications.count(), refusalReasons.count());
            }
            ensureOrgs(users, organizationService);
            ensureAtlasProfile(users, organizationService, organizations, orgLogoStorage);
            ensureMarketplace(users, offers, organizationService, encoder, organizations, verificationService);
            backfillOfferTerms(offers);
            enrichCompanies(organizations, companyVerificationService);
            ensureFollows(users, organizations, follows);
            logAccounts();
            // Après seed effectif uniquement si projection vide (idempotent, pas à chaque boot).
            ensureCatalogBootstrap(offers, catalogListings, catalogIndexer);
        };
    }

    /**
     * Initialise catalog_listings une seule fois quand la projection est vide alors que des offres
     * internes existent (cas install neuve / seed). N'importe pas les fixtures externes ; le rebuild
     * Si le catalogue a déjà des lignes, aucun travail.
     */
    private void ensureCatalogBootstrap(
            JobOfferRepository offers,
            ma.ensat.hirelink.repository.CatalogListingRepository catalogListings,
            ma.ensat.hirelink.service.CatalogListingIndexer catalogIndexer) {
        long listingCount = catalogListings.count();
        if (listingCount > 0) {
            log.info("Catalogue déjà peuplé ({} lignes) — pas de reconstruction automatique.", listingCount);
            return;
        }
        long offerCount = offers.count();
        if (offerCount == 0) {
            log.info("Catalogue vide et aucune offre — rien à indexer.");
            return;
        }
        int n = catalogIndexer.rebuild();
        log.info("Catalogue initialisé après seed : {} listings (à partir de {} offres sources).", n, offerCount);
    }

    /**
     * Quelques abonnements de démonstration : sans eux, le compteur d'abonnés d'une entreprise reste à 0
     * et la vitrine du suivi semble morte. Idempotent, une seule écriture au premier amorçage.
     */
    private void ensureFollows(UserRepository users, OrganizationRepository organizations,
                               ma.ensat.hirelink.repository.CompanyFollowRepository follows) {
        if (follows.count() > 0) return;
        java.util.List<User> candidates = users.findAll().stream()
                .filter(u -> u.getRole() == Role.CANDIDAT)
                // Les comptes de presentation (@hirelink.ma) passent en premier : le jour ou le professeur
                // ouvre candidat@hirelink.ma, l'onglet « Suivies » doit deja contenir quelque chose.
                .sorted(java.util.Comparator
                        .comparing((User u) -> u.getEmail() != null && u.getEmail().endsWith("@hirelink.ma") ? 0 : 1)
                        .thenComparing(User::getId))
                .limit(3)
                .toList();
        java.util.List<ma.ensat.hirelink.model.Organization> orgs = organizations.findAll().stream()
                .filter(o -> o.getName() != null && !o.getName().isBlank())
                .sorted(java.util.Comparator.comparing(ma.ensat.hirelink.model.Organization::getId))
                .limit(candidates.isEmpty() ? 0 : 3)
                .toList();
        for (int i = 0; i < orgs.size(); i++) {
            User candidate = candidates.get(i % candidates.size());
            ma.ensat.hirelink.model.CompanyFollow f = new ma.ensat.hirelink.model.CompanyFollow();
            f.setCandidateUserId(candidate.getId());
            f.setOrganizationId(orgs.get(i).getId());
            follows.save(f);
        }
        if (!orgs.isEmpty()) log.info("Suivi d'entreprise : {} abonnement(s) de démonstration semé(s).", orgs.size());
    }

    private void seedRefusalCatalog(RefusalReasonRepository repo) {
        String[][] current = {
                {"REF01", "Profil non conforme aux exigences."},
                {"REF02", "Expérience insuffisante."},
                {"REF03", "Compétences techniques insuffisantes."},
                {"REF04", "Candidature incomplète."},
                {"REF05", "Poste déjà pourvu."},
                {"REF06", "Autre."}
        };
        String[] retired = {"PROFILE_MISMATCH", "EXPERIENCE_LEVEL", "LANGUAGE_GAP", "LOCATION_UNAVAILABLE", "SALARY_EXPECTATION", "PROCESS_WITHDRAW_ORG", "OTHER_CATALOG"};
        for (String[] r : current) {
            RefusalReason rr = repo.findByCode(r[0]).orElseGet(RefusalReason::new);
            rr.setCode(r[0]);
            rr.setLabel(r[1]);
            rr.setActive(true);
            repo.save(rr);
        }
        for (String code : retired) {
            repo.findByCode(code).ifPresent(rr -> {
                rr.setActive(false);
                repo.save(rr);
            });
        }
    }

    private void ensureOrgs(UserRepository users, OrganizationService organizationService) {
        users.findByEmailIgnoreCase("n.bennani@atlasdigital.ma").ifPresent(r -> {
            Organization org = organizationService.ensureForRecruiter(r);
            r.setPlanTier(PlanTier.ACCES);
            r.setAssignedOrgId(org.getId());
            users.save(r);
        });
        // Compte de démo « recruteur@hirelink.ma » : Salma Berrada, Recruteur chez Atlas Digital
        // (sinon 403 « Aucune organisation (R02) »). Les bases déjà amorcées sont remises en cohérence.
        users.findByEmailIgnoreCase("recruteur@hirelink.ma").ifPresent(alias -> {
            Organization org = users.findByEmailIgnoreCase("n.bennani@atlasdigital.ma")
                    .map(organizationService::ensureForRecruiter)
                    .orElseGet(() -> organizationService.ensureForRecruiter(alias));
            if (alias.getFullName() == null || alias.getFullName().contains("(alias)")) {
                alias.setFullName(DEMO_RECRUITER_NAME);
            }
            organizationService.joinOrganization(alias, org, OrgRole.RECRUTEUR);
            alias.setAssignedOrgId(org.getId());
            users.save(alias);
        });
    }

    /**
     * Fiche de démonstration d'Atlas Digital (entreprise fictive) : présentation et logo local
     * (resources/seed/atlas-digital-logo.png). Ne remplace jamais une valeur saisie par l'Owner.
     */
    private void ensureAtlasProfile(UserRepository users, OrganizationService organizationService,
                                    OrganizationRepository organizations,
                                    ma.ensat.hirelink.service.OrgLogoStorage storage) {
        users.findByEmailIgnoreCase("n.bennani@atlasdigital.ma").ifPresent(owner -> {
            Organization org = organizationService.ensureForRecruiter(owner);
            boolean changed = false;
            if (org.getPresentation() == null || org.getPresentation().isBlank()) {
                org.setPresentation("Atlas Digital conçoit des produits web et mobiles pour les PME et les "
                        + "administrations du Nord du Maroc, depuis Tétouan et Tanger Tech. Notre équipe d'une "
                        + "trentaine de personnes travaille en Java / Spring, React et data. Nous recrutons des "
                        + "profils juniors comme confirmés, avec un parcours en trois étapes : échange avec la RH, "
                        + "entretien technique, rencontre avec l'équipe. Chaque candidature reçoit une réponse "
                        + "dans le délai affiché sur l'offre.");
                changed = true;
            }
            if (org.getEmployeeRange() == null || org.getEmployeeRange().isBlank()) {
                org.setEmployeeRange("11-50");
                changed = true;
            }
            if (org.getLogoUrl() == null || org.getLogoUrl().isBlank()) {
                try (var in = DataSeeder.class.getResourceAsStream("/seed/atlas-digital-logo.png")) {
                    if (in != null) {
                        String stored = storage.save(org.getId(), "atlas-digital-logo.png", in.readAllBytes());
                        org.setLogoUrl("/api/v1/media/org-logos/" + stored);
                        changed = true;
                    }
                } catch (Exception e) {
                    log.warn("Logo de démonstration Atlas Digital non installé : {}", e.getMessage());
                }
            }
            if (changed) organizations.save(org);
        });
    }

    private void enrichCompanies(OrganizationRepository organizations, CompanyVerificationService verification) {
        for (Organization org : organizations.findAll()) {
            verification.enrichProfile(org);
            if (org.isVerified() && (org.getVerificationMethod() == null || org.getVerificationMethod().isBlank())) {
                org.setVerificationMethod("AUTO_REGISTRY");
            }
            if (org.isVerified() && "PENDING".equals(org.getVerificationStatus())) {
                org.setVerificationStatus("REGISTRY_MATCH"); // cohérence badge « vérifiée » / statut
            }
            organizations.save(org);
        }
    }

    private void seedOperational(
            UserRepository users,
            JobOfferRepository offers,
            ApplicationRepository applications,
            OrganizationService organizationService,
            ApplicationStatusHistoryRepository history,
            InAppNotificationRepository notifications,
            ScorecardCriterionRepository criteria,
            ScorecardEntryRepository scoreEntries,
            AiUsageLogRepository aiLogs,
            PasswordEncoder encoder,
            SkillMatchingService matching,
            OrganizationRepository organizations,
            ma.ensat.hirelink.service.VerificationService verificationService
    ) {
        Instant now = Instant.now();

        // —— Plateforme ——
        User admin = user(users, encoder, "admin@hirelink.ma", "Youssef Cherkaoui",
                Role.ADMINISTRATEUR, "Admin123!", null, null);
        admin.setProfileComplete(true);
        users.save(admin);

        // —— Entreprise : Atlas Digital (Tétouan / Tanger Tech) ——
        User nadia = user(users, encoder, "n.bennani@atlasdigital.ma", "Nadia Bennani",
                Role.RECRUTEUR, "Recruteur123!", null, "Atlas Digital");
        nadia.setCompanyIce("001544289000035");
        nadia.setCompanyVerified(true);
        nadia.setProfileComplete(true);
        nadia.setPlanTier(PlanTier.ACCES);
        users.save(nadia);

        User karim = user(users, encoder, "k.benali@atlasdigital.ma", "Karim Benali",
                Role.RECRUTEUR, "Recruteur123!", null, "Atlas Digital");
        karim.setCompanyIce("001544289000035");
        karim.setCompanyVerified(true);
        karim.setProfileComplete(true);
        karim.setPlanTier(PlanTier.ACCES);
        users.save(karim);

        User hm = user(users, encoder, "m.alaoui@atlasdigital.ma", "Mehdi Alaoui",
                Role.RECRUTEUR, "Recruteur123!", null, "Atlas Digital");
        hm.setCompanyIce("001544289000035");
        hm.setCompanyVerified(true);
        hm.setProfileComplete(true);
        hm.setPlanTier(PlanTier.ACCES);
        users.save(hm);

        Organization atlas = organizationService.ensureForRecruiter(nadia);
        // ensureForRecruiter a déjà nommé l'org depuis company + ICE
        nadia.setAssignedOrgId(atlas.getId());
        users.save(nadia);
        try {
            organizationService.invite(nadia, karim.getEmail(), OrgRole.RECRUTEUR, false);
        } catch (Exception ignored) {}
        try {
            organizationService.invite(nadia, hm.getEmail(), OrgRole.RECRUTEUR, false);
        } catch (Exception ignored) {}
        karim.setAssignedOrgId(atlas.getId());
        hm.setAssignedOrgId(atlas.getId());
        users.save(karim);
        users.save(hm);
        for (User recruiter : List.of(nadia, karim, hm)) {
            verificationService.seedApprovedRecruiterCase(recruiter, atlas);
        }

        // —— Candidats ——
        User sara = candidate(users, encoder, "s.elamrani@gmail.com", "Sara El Amrani",
                "Java,Spring Boot,MySQL,REST,Git,React,Docker,Anglais (B2),Français (C1)",
                "Développeuse Full-Stack Java / Spring",
                "Tétouan,Tanger,Hybride", "CDI,Stage", "Junior", PlanTier.ESSENTIEL);
        User youssef = candidate(users, encoder, "y.idrissi@outlook.com", "Youssef Idrissi",
                "Python,SQL,ETL,Pandas,Power BI,Airflow,Anglais (B1)",
                "Data Analyst / Data Engineer",
                "Tanger,Casablanca,Hybride", "CDI", "Confirmé", PlanTier.PERFORMANCE);
        User amina = candidate(users, encoder, "a.tazi@gmail.com", "Amina Tazi",
                "Selenium,JUnit,Postman,Cypress,API testing,Java,Anglais (B2),Français (Natif)",
                "Ingénieure QA / Automatisation",
                "Rabat,Remote Maroc", "CDI,Alternance", "Junior", PlanTier.ESSENTIEL);
        User omar = candidate(users, encoder, "o.fassi@gmail.com", "Omar Fassi",
                "Figma,UX Research,UI,Design system,Prototypage,Anglais (C1)",
                "Product Designer UX/UI",
                "Rabat,Casablanca,Remote", "CDI", "Confirmé", PlanTier.ESSENTIEL);
        User imane = candidate(users, encoder, "i.chraibi@gmail.com", "Imane Chraibi",
                "Docker,Kubernetes,Linux,CI/CD,GitLab,AWS,Anglais (B1)",
                "Ingénieure DevOps",
                "Casablanca,Hybride", "CDI", "Junior", PlanTier.ESSENTIEL);

        // rétrocompat : alias emails historiques pointent aussi (comptes miroir pour le guide)
        mirrorAlias(users, encoder, "candidat@hirelink.ma", sara.getFullName(), sara);
        mirrorAlias(users, encoder, "recruteur@hirelink.ma", DEMO_RECRUITER_NAME, nadia);
        users.findByEmailIgnoreCase("recruteur@hirelink.ma")
                .ifPresent(alias -> verificationService.seedApprovedRecruiterCase(alias, atlas));

        // —— Offres ——
        JobOffer oJava = offer(offers, nadia,
                "Développeur Full-Stack Java — produit ATS",
                """
                Atlas Digital recrute un(e) développeur(se) Full-Stack pour renforcer l'équipe produit \
                basée à Tétouan Tech. Vous concevrez des APIs Spring Boot, des écrans React et \
                participerez aux revues de code. Stack : Java 21, Spring Boot 3, MySQL, Git.
                Rémunération selon profil. SLA de réponse candidats : 5 jours ouvrés.
                """.stripIndent().replace("\n", " ").trim(),
                "Java,Spring Boot,MySQL,REST,Git",
                "Tétouan · Hybride", "CDI", 5, true, now.minus(18, ChronoUnit.DAYS));
        paid(offers, oJava, 12000, 16000, PayPeriod.MONTH, PayBasis.GROSS);
        terms(offers, oJava, WorkMode.HYBRID, ExperienceLevel.INTERMEDIATE, EducationLevel.BAC_5, 2,
                "Assurance santé, Tickets restaurant, Télétravail partiel, Formation continue");

        JobOffer oData = offer(offers, nadia,
                "Data Analyst — matching & reporting recrutement",
                """
                Au sein du pôle data, vous améliorerez les indicateurs de matching compétences / offre \
                et les tableaux de bord SLA. Environnement Python, SQL, Pandas ; collaboration étroite \
                avec les Product Owners de Tanger.
                """.stripIndent().replace("\n", " ").trim(),
                "Python,SQL,ETL,Pandas,Power BI",
                "Tanger · Présentiel 3j/semaine", "CDI", 7, true, now.minus(12, ChronoUnit.DAYS));
        paid(offers, oData, 10000, 13000, PayPeriod.MONTH, PayBasis.GROSS);
        terms(offers, oData, WorkMode.HYBRID, ExperienceLevel.JUNIOR, EducationLevel.BAC_5, 1, "Assurance santé, Transport");

        JobOffer oQa = offer(offers, karim,
                "Ingénieur QA — automatisation pipeline recrutement",
                """
                Vous automatisez les parcours critique candidat / recruteur (Selenium, Cypress, Postman) \
                et sécurisez les non-régressions API avant chaque mise en production.
                """.stripIndent().replace("\n", " ").trim(),
                "Selenium,JUnit,Postman,Cypress,API testing",
                "Tétouan", "CDI", 4, true, now.minus(9, ChronoUnit.DAYS));
        terms(offers, oQa, WorkMode.REMOTE, ExperienceLevel.JUNIOR, EducationLevel.BAC_5, 1, "Matériel fourni, Horaires flexibles");
        negotiable(offers, oQa);

        JobOffer oUx = offer(offers, nadia,
                "Product Designer UX — parcours candidat & recruteur",
                """
                Conception des parcours d'authentification, de candidature guidée et de pipeline Kanban. \
                Maquettes Figma, design system, tests utilisateurs auprès de PME du Nord.
                """.stripIndent().replace("\n", " ").trim(),
                "Figma,UX Research,UI,Design system",
                "Rabat · Remote possible", "CDI", 5, true, now.minus(6, ChronoUnit.DAYS));
        paid(offers, oUx, 9000, 12000, PayPeriod.MONTH, PayBasis.GROSS);
        terms(offers, oUx, WorkMode.HYBRID, ExperienceLevel.INTERMEDIATE, EducationLevel.BAC_5, 1, "Assurance santé, Primes annuelles");

        JobOffer oDevops = offer(offers, karim,
                "Ingénieur DevOps junior — CI/CD & staging",
                """
                Mise en place des pipelines GitLab CI, conteneurisation Docker et supervision des \
                environnements de staging HireLink. Première expérience cloud appréciée.
                """.stripIndent().replace("\n", " ").trim(),
                "Docker,Linux,CI/CD,Git,Kubernetes",
                "Casablanca · Hybride", "CDI", 6, true, now.minus(4, ChronoUnit.DAYS));
        paid(offers, oDevops, 8000, 10000, PayPeriod.MONTH, PayBasis.GROSS);
        terms(offers, oDevops, WorkMode.HYBRID, ExperienceLevel.JUNIOR, EducationLevel.BAC_5, 1, "Assurance santé, Tickets restaurant");

        JobOffer oDraft = offer(offers, nadia,
                "Chargé(e) de recrutement IT — Nord du Maroc",
                """
                Sourcing développeurs et data, screening téléphonique, respect des SLA de réponse. \
                Offre en préparation (non publiée).
                """.stripIndent().replace("\n", " ").trim(),
                "Recrutement,ATS,Communication,IT",
                "Tétouan", "CDI", 5, false, now.minus(2, ChronoUnit.DAYS));

        JobOffer oPfe = offer(offers, karim,
                "Stage PFE — moteur de recommandation de profils",
                """
                Au sein de l'équipe data d'Atlas Digital, vous concevez un moteur qui rapproche les compétences \
                des candidats de celles des offres. Encadrement par un data analyst senior, revues hebdomadaires.
                """.stripIndent().replace("\n", " ").trim(),
                "Python,Pandas,SQL,Machine Learning,Anglais (B2)",
                "Tétouan · Hybride", "PFE", 6, true, now.minus(3, ChronoUnit.DAYS));
        paid(offers, oPfe, 3000, 3000, PayPeriod.MONTH, PayBasis.NET);
        oPfe.setSalaryMax(null);
        oPfe.setDurationMonths(6);
        oPfe.setAgreementRequired(true);
        oPfe.setHiringPossible(true);
        terms(offers, oPfe, WorkMode.HYBRID, ExperienceLevel.NONE, EducationLevel.BAC_5, 1, "Transport, Tickets restaurant, Matériel fourni");
        oPfe.setStartAsap(false);
        oPfe.setStartDate(java.time.LocalDate.now().plusDays(75));
        offers.save(oPfe);

        JobOffer oFree = offer(offers, nadia,
                "Mission freelance — intégration d'une API de paiement",
                """
                Mission de deux mois pour intégrer une API de paiement dans notre module de facturation \
                (Spring Boot, tests d'intégration, documentation).
                """.stripIndent().replace("\n", " ").trim(),
                "Java,Spring Boot,REST,Git,Français (Natif)",
                "Tétouan", "Freelance", 4, true, now.minus(2, ChronoUnit.DAYS));
        paid(offers, oFree, 2500, 3200, PayPeriod.DAY, PayBasis.GROSS);
        terms(offers, oFree, WorkMode.REMOTE, ExperienceLevel.SENIOR, null, 1, "Horaires flexibles");
        oFree.setDurationMonths(2);
        offers.save(oFree);

        // Compétences appréciées (bonus) : pèsent moins que les compétences demandées dans le score.
        nice(offers, oJava, "React,Docker,Anglais (B1)");
        nice(offers, oData, "Airflow,Anglais (B2)");
        nice(offers, oQa, "Java,Git");
        nice(offers, oUx, "Prototypage,Anglais (B1)");
        nice(offers, oDevops, "AWS,GitLab");
        nice(offers, oPfe, "Git");

        // Scorecard sur l'offre Java
        ScorecardCriterion cTech = criterion(criteria, oJava.getId(), "Maîtrise Java / Spring", 3, false);
        ScorecardCriterion cCom = criterion(criteria, oJava.getId(), "Communication & teamwork", 2, false);
        ScorecardCriterion cCult = criterion(criteria, oJava.getId(), "Culture produit / ownership", 2, true);

        // —— Candidatures ——
        Application a1 = apply(applications, matching, sara, oJava, ApplicationStatus.INTERVIEW,
                now.minus(10, ChronoUnit.DAYS),
                "Bonjour,\n\nDiplômée de l'ENSA Tétouan, j'ai réalisé un PFE sur un ATS Spring Boot. "
                        + "Je souhaite rejoindre Atlas Digital pour contribuer au produit recrutement.\n\nCordialement,\nSara El Amrani",
                "CV_Sara_ElAmrani.pdf", "PROFILE");
        a1.setInterviewType("VISIO");
        a1.setInterviewAt(now.plus(3, ChronoUnit.DAYS));
        a1.setInterviewLocation("Google Meet");
        a1.setInterviewNotes("Entretien technique 45 min + culture culture");
        a1.setInterviewKind("TECHNICAL");
        a1.setInterviewTimeZone("Africa/Casablanca");
        a1.setInterviewDurationMinutes(45);
        a1.setInterviewVideoUrl("https://meet.google.com/atl-java-demo");
        a1.setAssignedHmUserId(hm.getId());
        a1.setAdvanceNote("Bon niveau Spring — à confirmer sur étude de cas");
        applications.save(a1);

        Application a2 = apply(applications, matching, sara, oData, ApplicationStatus.SCREENING,
                now.minus(5, ChronoUnit.DAYS),
                "Intérêt pour le volet data / matching après mon stage analytics.",
                "CV_Sara_ElAmrani.pdf", "PROFILE");

        Application a3 = apply(applications, matching, sara, oUx, ApplicationStatus.SUBMITTED,
                now.minus(2, ChronoUnit.DAYS),
                "Appétence UX en complément du full-stack ; portfolio Figma joint.",
                "CV_Sara_ElAmrani.pdf", "UPLOAD");

        Application a4 = apply(applications, matching, youssef, oData, ApplicationStatus.SHORTLISTED,
                now.minus(8, ChronoUnit.DAYS),
                "3 ans d'expérience data retail à Tanger Free Zone. À l'aise sur ETL et Power BI.",
                "CV_Youssef_Idrissi.pdf", "PROFILE");
        a4.setAssignedHmUserId(hm.getId());
        applications.save(a4);

        Application a5 = apply(applications, matching, youssef, oDevops, ApplicationStatus.SUBMITTED,
                now.minus(3, ChronoUnit.DAYS),
                "Souhait de basculer progressivement vers l'ops data / CI.",
                "CV_Youssef_Idrissi.pdf", "PROFILE");

        Application a6 = apply(applications, matching, amina, oQa, ApplicationStatus.INTERVIEW,
                now.minus(7, ChronoUnit.DAYS),
                "Alternance QA terminée chez un éditeur Rabat ; Cypress & Postman au quotidien.",
                "CV_Amina_Tazi.pdf", "PROFILE");
        a6.setInterviewType("VISIO");
        a6.setInterviewAt(now.plus(1, ChronoUnit.DAYS));
        a6.setInterviewVideoUrl("https://meet.google.com/hlk-qa-rh");
        a6.setInterviewKind("HR");
        a6.setInterviewTimeZone("Africa/Casablanca");
        a6.setInterviewDurationMinutes(30);
        a6.setAssignedHmUserId(hm.getId());
        applications.save(a6);

        Application a7 = apply(applications, matching, amina, oJava, ApplicationStatus.REJECTED,
                now.minus(14, ChronoUnit.DAYS),
                "Candidature exploratoire côté développement.",
                "CV_Amina_Tazi.pdf", "PROFILE");
        a7.setRejectionReason("Compétences techniques insuffisamment alignées sur le poste");
        a7.setRefusalReasonCode("PROFILE_MISMATCH");
        applications.save(a7);

        Application a8 = apply(applications, matching, omar, oUx, ApplicationStatus.SCREENING,
                now.minus(4, ChronoUnit.DAYS),
                "Designer produit 4 ans, missions fintech Casablanca. Portfolio : omarfassi.design",
                "CV_Omar_Fassi.pdf", "UPLOAD");

        Application a9 = apply(applications, matching, imane, oDevops, ApplicationStatus.SUBMITTED,
                now.minus(1, ChronoUnit.DAYS),
                "Stage DevOps GitLab CI / Docker chez un intégrateur Casa.",
                "CV_Imane_Chraibi.pdf", "PROFILE");

        Application a10 = apply(applications, matching, imane, oPfe, ApplicationStatus.INTERVIEW,
                now.minus(12, ChronoUnit.DAYS),
                "PFE de fin d'études sur la recommandation de contenus : le sujet correspond à mon parcours.",
                "CV_Imane_Chraibi.pdf", "PROFILE");
        a10.setAdvanceNote("Excellent entretien technique, dossier retenu pour la phase entretien.");
        applications.save(a10);
        Application a11 = apply(applications, matching, omar, oFree, ApplicationStatus.INTERVIEW,
                now.minus(20, ChronoUnit.DAYS),
                "Disponible dès maintenant pour une mission de deux mois, déjà intégré des API de paiement.",
                "CV_Omar_Fassi.pdf", "UPLOAD");
        a11.setAdvanceNote("Entretien conclu, dossier en phase entretien.");
        applications.save(a11);

        // Timeline
        hist(history, a1.getId(), null, "SUBMITTED", sara.getId(), now.minus(10, ChronoUnit.DAYS), null);
        hist(history, a1.getId(), "SUBMITTED", "SCREENING", nadia.getId(), now.minus(8, ChronoUnit.DAYS),
                "{\"note\":\"CV aligné Java/Spring\"}");
        hist(history, a1.getId(), "SCREENING", "SHORTLISTED", karim.getId(), now.minus(6, ChronoUnit.DAYS), null);
        hist(history, a1.getId(), "SHORTLISTED", "INTERVIEW", hm.getId(), now.minus(4, ChronoUnit.DAYS),
                "{\"type\":\"VISIO\"}");

        hist(history, a10.getId(), null, "SUBMITTED", imane.getId(), now.minus(12, ChronoUnit.DAYS), null);
        hist(history, a10.getId(), "SUBMITTED", "SCREENING", karim.getId(), now.minus(10, ChronoUnit.DAYS), null);
        hist(history, a10.getId(), "SCREENING", "SHORTLISTED", karim.getId(), now.minus(8, ChronoUnit.DAYS), null);
        hist(history, a10.getId(), "SHORTLISTED", "INTERVIEW", hm.getId(), now.minus(6, ChronoUnit.DAYS), "{\"type\":\"VISIO\"}");
        hist(history, a11.getId(), null, "SUBMITTED", omar.getId(), now.minus(20, ChronoUnit.DAYS), null);
        hist(history, a11.getId(), "SUBMITTED", "SCREENING", nadia.getId(), now.minus(18, ChronoUnit.DAYS), null);
        hist(history, a11.getId(), "SCREENING", "SHORTLISTED", nadia.getId(), now.minus(16, ChronoUnit.DAYS), null);
        hist(history, a11.getId(), "SHORTLISTED", "INTERVIEW", nadia.getId(), now.minus(14, ChronoUnit.DAYS), "{\"type\":\"VISIO\"}");

        hist(history, a4.getId(), null, "SUBMITTED", youssef.getId(), now.minus(8, ChronoUnit.DAYS), null);
        hist(history, a4.getId(), "SUBMITTED", "SCREENING", nadia.getId(), now.minus(6, ChronoUnit.DAYS), null);
        hist(history, a4.getId(), "SCREENING", "SHORTLISTED", hm.getId(), now.minus(3, ChronoUnit.DAYS), null);

        hist(history, a7.getId(), null, "SUBMITTED", amina.getId(), now.minus(14, ChronoUnit.DAYS), null);
        hist(history, a7.getId(), "SUBMITTED", "REJECTED", nadia.getId(), now.minus(11, ChronoUnit.DAYS),
                "{\"code\":\"PROFILE_MISMATCH\"}");

        // Scorecards sur entretien Sara
        score(scoreEntries, a1.getId(), cTech.getId(), hm.getId(), 4, "Solide sur Spring Boot et REST");
        score(scoreEntries, a1.getId(), cCom.getId(), hm.getId(), 5, "Clair et structuré");
        score(scoreEntries, a1.getId(), cCult.getId(), nadia.getId(), 4, "Bonne compréhension produit ATS");

        // Notifications
        notif(notifications, sara.getId(), "Entretien planifié",
                "Visio prévue pour Développeur Full-Stack Java — Atlas Digital.", "INTERVIEW", false);
        notif(notifications, sara.getId(), "Candidature reçue",
                "Votre candidature Product Designer a bien été enregistrée.", "APPLICATION", true);
        notif(notifications, nadia.getId(), "Nouvelle candidature",
                "Imane Chraibi a postulé sur Ingénieur DevOps junior.", "APPLICATION", false);
        notif(notifications, youssef.getId(), "Dossier shortlisté",
                "Votre profil Data Analyst est en shortlist chez Atlas Digital.", "PIPELINE", false);
        notif(notifications, imane.getId(), "Votre candidature avance",
                "« Stage PFE — moteur de recommandation de profils » est maintenant en étape « Entretien ».", "STATUS", false);
        notif(notifications, omar.getId(), "Votre candidature avance",
                "« Mission freelance — intégration d'une API de paiement » est maintenant en étape « Entretien ».", "STATUS", true);
        notif(notifications, amina.getId(), "Décision sur une candidature",
                "Votre candidature Développeur Full-Stack n'a pas été retenue (motif catalogue).", "DECISION", true);

        // AI usage
        AiUsageLog ai1 = new AiUsageLog();
        ai1.setUserId(sara.getId());
        ai1.setOrganizationId(null);
        ai1.setFeature("PREPARE_INTERVIEW");
        ai1.setProvider("local");
        ai1.setModel("heuristic-v1");
        ai1.setCharsIn(420);
        ai1.setCharsOut(980);
        ai1.setCreditsSpent(1);
        ai1.setSuccess(true);
        aiLogs.save(ai1);

        AiUsageLog ai2 = new AiUsageLog();
        ai2.setUserId(nadia.getId());
        ai2.setOrganizationId(atlas.getId());
        ai2.setFeature("DRAFT_REFUSAL");
        ai2.setProvider("local");
        ai2.setModel("heuristic-v1");
        ai2.setCharsIn(210);
        ai2.setCharsOut(540);
        ai2.setCreditsSpent(1);
        ai2.setSuccess(true);
        aiLogs.save(ai2);

        log.info("Données opérationnelles chargées — org={}, offres={}, apps={}",
                atlas.getName(), offers.count(), applications.count());
    }

    private void ensureMarketplace(
            UserRepository users,
            JobOfferRepository offers,
            OrganizationService organizationService,
            PasswordEncoder encoder,
            OrganizationRepository organizations,
            ma.ensat.hirelink.service.VerificationService verificationService
    ) {
        if (users.findByEmailIgnoreCase("recrutement.ocpgroup@hirelink.ma").isPresent()) return;
        Instant now = Instant.now();
        String[][] rows = {
                {"OCP Group", "002100000000011", "Casablanca", "Ingénieur procédés junior", "CDI", "Sur site", "Procédés,Chimie,Excel", "7", "Suivi des unités de production et des indicateurs qualité à Jorf Lasfar et au siège."},
                {"OCP Group", "002100000000011", "Khouribga", "Stage géologie", "Stage", "Sur site", "Géologie,Cartographie", "10", "Cartographie de sondages et mise à jour des modèles de gisement."},
                {"Maroc Telecom", "002100000000022", "Rabat", "Ingénieur réseaux", "CDI", "Hybride", "Réseaux,Linux,Cisco", "5", "Exploitation du cœur de réseau et des liaisons fibre."},
                {"Maroc Telecom", "002100000000022", "Casablanca", "Développeur d'applications", "CDI", "Hybride", "Java,Spring Boot,SQL", "7", "Services numériques grand public et outils internes."},
                {"Attijariwafa bank", "002100000000033", "Casablanca", "Analyste crédit entreprises", "CDI", "Sur site", "Finance,Excel,Analyse", "5", "Instruction des dossiers de financement PME."},
                {"Attijariwafa bank", "002100000000033", "Rabat", "Chargé de clientèle", "Premier emploi", "Sur site", "Relation client,Banque", "5", "Accueil, conseil et suivi du portefeuille particuliers."},
                {"Royal Air Maroc", "002100000000044", "Casablanca", "Agent d'escale", "CDI", "Sur site", "Accueil,Anglais,Français", "7", "Enregistrement, embarquement et information passagers à Mohammed V."},
                {"Royal Air Maroc", "002100000000044", "Casablanca", "Stage marketing digital", "Stage", "Hybride", "SEO,Réseaux sociaux", "10", "Campagnes de la saison été et suivi des audiences."},
                {"Renault Group Maroc", "002100000000055", "Tanger", "Ingénieur qualité usine", "CDI", "Sur site", "Qualité,Automobile,ISO", "5", "Contrôle des postes de la ligne de montage à Melloussa."},
                {"Renault Group Maroc", "002100000000055", "Tanger", "Stage logistique", "Stage", "Sur site", "Logistique,Excel", "10", "Flux pièces et ordonnancement des approvisionnements."},
                {"Stellantis", "002100000000066", "Kénitra", "Ingénieur process", "CDI", "Sur site", "Process,Lean,Automobile", "7", "Amélioration des temps de cycle sur l'usine de Kénitra."},
                {"Stellantis", "002100000000066", "Kénitra", "Alternance achats", "Alternance", "Sur site", "Achats,Négociation", "10", "Suivi des fournisseurs locaux de pièces."},
                {"inwi", "002100000000077", "Casablanca", "Développeur mobile", "CDI", "Hybride", "Kotlin,Swift,API", "7", "Parcours client de l'application inwi."},
                {"inwi", "002100000000077", "Rabat", "Ingénieur radio", "CDI", "Sur site", "Télécoms,4G,5G", "7", "Planification radio et qualité de service."},
                {"Intelcia", "002100000000088", "Rabat", "Superviseur centre de contact", "CDI", "Sur site", "Management,Relation client", "5", "Pilotage d'une équipe de conseillers francophones."},
                {"Intelcia", "002100000000088", "Casablanca", "Chargé de recrutement", "CDI", "Hybride", "Recrutement,Entretien", "5", "Volume de recrutement pour les comptes clients."},
                {"Capgemini Maroc", "002100000000099", "Casablanca", "Consultant Java", "CDI", "Hybride", "Java,Spring Boot,SQL", "7", "Missions chez des banques et opérateurs."},
                {"Capgemini Maroc", "002100000000099", "Rabat", "Business analyst", "CDI", "Hybride", "Recueil,UML,Agile", "7", "Cadrage des besoins et rédaction des user stories."},
                {"CGI Maroc", "002100000000101", "Casablanca", "Développeur .NET", "CDI", "Hybride", "C#,.NET,SQL", "7", "Applications métier pour le secteur public et privé."},
                {"CGI Maroc", "002100000000101", "Casablanca", "Testeur logiciel", "Premier emploi", "Hybride", "Postman,JUnit,SQL", "7", "Campagnes de tests fonctionnels et API."},
                {"HPS", "002100000000112", "Casablanca", "Ingénieur paiement", "CDI", "Sur site", "Java,Paiement,SQL", "7", "Évolutions de la plateforme PowerCARD."},
                {"HPS", "002100000000112", "Casablanca", "Product owner", "CDI", "Hybride", "Produit,Agile,Backlog", "7", "Priorisation du backlog d'un module monétique."},
                {"Bank of Africa", "002100000000123", "Casablanca", "Contrôleur de gestion", "CDI", "Sur site", "Finance,Excel,Reporting", "5", "Suivi budgétaire des réseaux d'agences."},
                {"Bank of Africa", "002100000000123", "Fès", "Chargé de conformité", "CDI", "Sur site", "Conformité,Droit", "7", "Contrôles LAB et revue des dossiers agence."},
                {"Marjane", "002100000000134", "Casablanca", "Chef de rayon", "CDI", "Sur site", "Commerce,Management", "5", "Animation du rayon et résultats du magasin."},
                {"Marjane", "002100000000134", "Marrakech", "Stage commerce", "Stage", "Sur site", "Vente,Merchandising", "10", "Mise en rayon et suivi des promotions."},
                {"Decathlon Maroc", "002100000000145", "Casablanca", "Responsable univers", "CDI", "Sur site", "Commerce,Sport,Management", "7", "Pilotage d'un univers sport et de l'équipe magasin."},
                {"Decathlon Maroc", "002100000000145", "Tanger", "Stage vente", "Stage", "Sur site", "Vente,Accueil", "10", "Conseil client sur le magasin de Tanger."},
                {"Cosumar", "002100000000156", "Casablanca", "Ingénieur qualité agroalimentaire", "CDI", "Sur site", "Qualité,HACCP,Agroalimentaire", "7", "Plans de contrôle des sucreries."},
                {"Cosumar", "002100000000156", "Kénitra", "Stage agronomie", "Stage", "Sur site", "Agronomie,Excel", "10", "Suivi des parcelles betteravières."},
                {"Managem", "002100000000167", "Marrakech", "Ingénieur mines", "CDI", "Sur site", "Mines,Géologie,Sécurité", "7", "Exploitation et sécurité d'un site minier."},
                {"Managem", "002100000000167", "Ouarzazate", "Géologue junior", "Premier emploi", "Sur site", "Géologie,Cartographie", "10", "Levés de terrain et échantillonnage."},
                {"ONCF", "002100000000178", "Rabat", "Ingénieur ferroviaire", "CDI", "Sur site", "Ferroviaire,Maintenance", "7", "Maintenance du matériel roulant et des voies."},
                {"ONCF", "002100000000178", "Casablanca", "Stage exploitation", "Stage", "Sur site", "Transport,Excel", "10", "Suivi de la régularité des trains voyageurs."},
                {"Tanger Med", "002100000000189", "Tanger", "Coordinateur logistique", "CDI", "Sur site", "Logistique,Port,Excel", "5", "Coordination des flux entre terminal et transporteurs."},
                {"Tanger Med", "002100000000189", "Tanger", "Stage commerce portuaire", "Stage", "Sur site", "Commerce,Anglais", "10", "Appui aux comptes armateurs."},
                {"Accor", "002100000000190", "Marrakech", "Réceptionniste", "CDI", "Sur site", "Accueil,Français,Anglais", "5", "Accueil des clients d'un hôtel du centre de Marrakech."},
                {"Accor", "002100000000190", "Agadir", "Revenue manager junior", "Premier emploi", "Sur site", "Excel,Yield,Hôtellerie", "7", "Tarifs et occupation de l'établissement."},
                {"Centrale Danone", "002100000000201", "Casablanca", "Ingénieur qualité laitier", "CDI", "Sur site", "Qualité,Agroalimentaire,HACCP", "7", "Contrôles laboratoire et libération des lots."},
                {"Centrale Danone", "002100000000201", "Casablanca", "Chargé de marketing", "CDI", "Hybride", "Marketing,Excel", "7", "Plans d'animation des marques laitières."},
                {"LabelVie", "002100000000212", "Casablanca", "Acheteur alimentaire", "CDI", "Sur site", "Achats,Négociation", "5", "Négociation des familles épicerie et frais."},
                {"Wafa Assurance", "002100000000223", "Casablanca", "Gestionnaire sinistres", "CDI", "Sur site", "Assurance,Relation client", "5", "Instruction des dossiers auto et habitation."},
                {"Wafa Assurance", "002100000000223", "Casablanca", "Actuaire junior", "Premier emploi", "Hybride", "Statistiques,Excel,Python", "7", "Provisionnement et études de portefeuille."},
                {"Alstom Maroc", "002100000000234", "Casablanca", "Ingénieur systèmes ferroviaires", "CDI", "Hybride", "Systèmes,Ferroviaire", "7", "Intégration des sous-systèmes de signalisation."},
                {"Alstom Maroc", "002100000000234", "Rabat", "Stage ingénieur", "Stage", "Sur site", "Ingénierie,Excel", "10", "Appui aux essais d'un projet de matériel roulant."}
        };
        java.util.Map<String, User> owners = new java.util.HashMap<>();
        int i = 0;
        for (String[] row : rows) {
            User owner = owners.get(row[0]);
            if (owner == null) {
                String slug = foldSlug(row[0]);
                owner = user(users, encoder, "recrutement." + slug + "@hirelink.ma", "Recrutement " + row[0],
                        Role.RECRUTEUR, "Recruteur123!", null, row[0]);
                owner.setCompanyIce(row[1]);
                owner.setCompanyVerified(true);
                owner.setCompanyPresentation(row[0] + " recrute au Maroc via HireLink. Les délais de réponse sont affichés sur chaque offre.");
                owner.setPreferredLocations(row[2]);
                owner.setProfileComplete(true);
                owner.setPlanTier(PlanTier.ACCES);
                users.save(owner);
                Organization org = organizationService.ensureForRecruiter(owner);
                owner.setAssignedOrgId(org.getId());
                users.save(owner);
                owners.put(row[0], owner);
                verificationService.seedApprovedRecruiterCase(owner, org);
            }
            String contract = "Premier emploi".equals(row[4]) ? "CDI" : row[4];
            JobOffer posted = offer(offers, owner, row[3], row[8], row[6], row[2] + " · " + row[5], contract,
                    Integer.parseInt(row[7]), true, now.minus(i + 2L, ChronoUnit.HOURS));
            marketplaceTerms(offers, posted, row[5], i);
            i++;
        }
        log.info("Catalogue entreprises chargé — {} offres au total", offers.count());
    }

    /**
     * Le catalogue a été semé avant l'apparition des conditions d'offre : rémunération, mode de travail,
     * date limite et avantages sont restés vides, alors que la carte publique les affiche. On les comble
     * une fois pour les offres du catalogue qui n'ont rien ; une offre saisie par un recruteur passe
     * toujours par {@code OfferTermsService} et n'a donc jamais ce marqueur.
     */
    private void backfillOfferTerms(JobOfferRepository offers) {
        List<JobOffer> bare = offers.findAll().stream()
                .filter(o -> o.getCompensationType() == null)
                .toList();
        if (bare.isEmpty()) return;
        int i = 0;
        for (JobOffer o : bare) {
            marketplaceTerms(offers, o, modeLabelOf(o.getLocation()), i++);
        }
        log.info("Conditions comblées sur {} offre(s) du catalogue", bare.size());
    }

    /** Le lieu du catalogue porte déjà le mode (« Tétouan · Hybride ») : on le relit au lieu de l'inventer. */
    private static String modeLabelOf(String location) {
        if (location == null) return "Sur site";
        int dot = location.lastIndexOf('·');
        String tail = (dot < 0 ? location : location.substring(dot + 1)).trim();
        if (tail.startsWith("Hybride")) return "Hybride";
        if (tail.startsWith("Remote") || tail.startsWith("Télétravail")) return "Remote";
        return "Sur site";
    }

    private static String foldSlug(String value) {

        String n = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "");
        return n.length() > 24 ? n.substring(0, 24) : n;
    }

    /** Nom du compte de démo recruteur@hirelink.ma (distinct de l'Owner Nadia Bennani). */
    private static final String DEMO_RECRUITER_NAME = "Salma Berrada";

    /** Compte miroir pour ne pas casser le guide (mêmes MDP, profil lié). */
    private void mirrorAlias(UserRepository users, PasswordEncoder encoder, String email, String displayName, User source) {
        if (users.findByEmailIgnoreCase(email).isPresent()) {
            return;
        }
        User u = new User();
        u.setEmail(email);
        u.setFullName(displayName);
        u.setRole(source.getRole());
        u.setPasswordHash(source.getPasswordHash());
        u.setEmailVerified(true);
        u.setActive(true);
        u.setDemo(true);
        u.setSkills(source.getSkills());
        u.setCompany(source.getCompany());
        u.setCompanyIce(source.getCompanyIce());
        u.setCompanyVerified(source.isCompanyVerified());
        u.setProfileComplete(source.isProfileComplete());
        u.setSoughtRoles(source.getSoughtRoles());
        u.setPreferredLocations(source.getPreferredLocations());
        u.setPreferredContracts(source.getPreferredContracts());
        u.setExperienceLevel(source.getExperienceLevel());
        u.setPlanTier(source.getPlanTier());
        u.setAssignedOrgId(source.getAssignedOrgId());
        users.save(u);
    }

    private User candidate(
            UserRepository users, PasswordEncoder encoder,
            String email, String name, String skills, String sought,
            String locs, String contracts, String level, PlanTier tier
    ) {
        User c = user(users, encoder, email, name, Role.CANDIDAT, "Candidat123!", skills, null);
        c.setSoughtRoles(sought);
        c.setPreferredLocations(locs);
        c.setPreferredContracts(contracts);
        c.setExperienceLevel(level);
        c.setProfileComplete(true);
        c.setPlanTier(tier);
        if (tier == PlanTier.PERFORMANCE) {
            // Sans échéance, la fiche admin affiche « Non renseignée » et les droits Pro ne finissent jamais.
            c.setSubscriptionEndsAt(Instant.now().plus(365, ChronoUnit.DAYS));
        }
        return users.save(c);
    }

    private static User user(
            UserRepository repo, PasswordEncoder encoder,
            String email, String name, Role role, String rawPassword,
            String skills, String company
    ) {
        User u = new User();
        u.setEmail(email);
        u.setFullName(name);
        u.setRole(role);
        u.setMustSetPassword(false);
        u.setEmailVerified(true);
        u.setActive(true);
        u.setDemo(true);
        u.setSkills(skills);
        u.setCompany(company);
        if (rawPassword != null) {
            u.setPasswordHash(encoder.encode(rawPassword));
        }
        return repo.save(u);
    }

    private static void paid(JobOfferRepository repo, JobOffer o, int min, int max, PayPeriod period, PayBasis basis) {
        o.setCompensationType(CompensationType.PAID);
        o.setSalaryMin(min);
        o.setSalaryMax(max);
        o.setSalaryPeriod(period);
        o.setSalaryBasis(basis);
        o.setCurrency("MAD");
        repo.save(o);
    }

    private static void nice(JobOfferRepository repo, JobOffer o, String skills) {
        o.setNiceToHaveSkills(skills);
        repo.save(o);
    }

    private static void negotiable(JobOfferRepository repo, JobOffer o) {
        o.setCompensationType(CompensationType.NEGOTIABLE);
        repo.save(o);
    }

    private static void terms(JobOfferRepository repo, JobOffer o, WorkMode mode, ExperienceLevel experience,
                              EducationLevel education, int positions, String benefits) {
        o.setWorkMode(mode);
        o.setExperienceLevel(experience);
        o.setEducationLevel(education);
        o.setPositions(positions);
        o.setBenefits(benefits);
        o.setStartAsap(true);
        o.setDeadline(java.time.LocalDate.now().plusDays(45));
        if (o.getContractType().equals("CDI")) o.setProbationMonths(3);
        repo.save(o);
    }

    /** Conditions plausibles pour les offres du catalogue : stage gratifié avec convention, CDI avec fourchette. */
    private static void marketplaceTerms(JobOfferRepository repo, JobOffer o, String modeLabel, int i) {
        WorkMode mode = modeLabel.startsWith("Hybride") ? WorkMode.HYBRID : modeLabel.startsWith("Remote") ? WorkMode.REMOTE : WorkMode.ONSITE;
        if (o.getContractType().equals("Stage")) {
            paid(repo, o, 2000 + (i % 4) * 500, 2000 + (i % 4) * 500, PayPeriod.MONTH, PayBasis.NET);
            o.setSalaryMax(null);
            o.setDurationMonths(3 + i % 4);
            o.setAgreementRequired(true);
            o.setHiringPossible(i % 2 == 0);
            terms(repo, o, mode, ExperienceLevel.NONE, EducationLevel.BAC_4, 1, "Transport, Repas");
            o.setStartAsap(false);
            o.setStartDate(java.time.LocalDate.now().plusDays(60));
            repo.save(o);
            return;
        }
        if (i % 3 == 2) {
            negotiable(repo, o);
        } else {
            paid(repo, o, 6000 + (i % 5) * 1000, 9000 + (i % 5) * 1000, PayPeriod.MONTH, PayBasis.GROSS);
        }
        terms(repo, o, mode, i % 2 == 0 ? ExperienceLevel.JUNIOR : ExperienceLevel.INTERMEDIATE, EducationLevel.BAC_5, 1 + i % 3,
                "Assurance santé, Tickets restaurant");
    }

    private static JobOffer offer(
            JobOfferRepository repo, User recruiter,
            String title, String description, String skills,
            String location, String contract, int sla, boolean published, Instant createdAt
    ) {
        JobOffer o = new JobOffer();
        o.setRecruiter(recruiter);
        o.setTitle(title);
        o.setDescription(description);
        o.setRequiredSkills(skills);
        o.setLocation(location);
        o.setContractType(contract);
        o.setPublished(published);
        o.setCreatedAt(createdAt);
        return repo.save(o);
    }

    private static Application apply(
            ApplicationRepository repo, SkillMatchingService matching,
            User candidate, JobOffer offer, ApplicationStatus status, Instant submittedAt,
            String cover, String cvName, String cvSource
    ) {
        Application a = new Application();
        a.setCandidate(candidate);
        a.setJobOffer(offer);
        a.setStatus(status);
        a.setMatchScore(matching.evaluate(candidate, offer).score());
        a.setCoverLetter(cover);
        a.setCvFileName(cvName);
        a.setCvSource(cvSource);
        a.setSubmittedAt(submittedAt);
        a.setUpdatedAt(submittedAt);
        return repo.save(a);
    }

    private static void hist(
            ApplicationStatusHistoryRepository repo,
            Long appId, String from, String to, Long actor, Instant at, String payload
    ) {
        ApplicationStatusHistory h = new ApplicationStatusHistory();
        h.setApplicationId(appId);
        h.setFromStatus(from);
        h.setToStatus(to);
        h.setActorUserId(actor);
        h.setPayloadJson(payload);
        h.setCreatedAt(at);
        repo.save(h);
    }

    private static ScorecardCriterion criterion(
            ScorecardCriterionRepository repo, Long offerId, String label, int weight, boolean veto
    ) {
        ScorecardCriterion c = new ScorecardCriterion();
        c.setJobOfferId(offerId);
        c.setLabel(label);
        c.setWeight(weight);
        c.setVeto(veto);
        return repo.save(c);
    }

    private static void score(
            ScorecardEntryRepository repo, Long appId, Long criterionId, Long evaluator, int sc, String comment
    ) {
        ScorecardEntry e = new ScorecardEntry();
        e.setApplicationId(appId);
        e.setCriterionId(criterionId);
        e.setEvaluatorUserId(evaluator);
        e.setScore(sc);
        e.setComment(comment);
        repo.save(e);
    }

    private static void notif(
            InAppNotificationRepository repo, Long userId, String title, String body, String kind, boolean read
    ) {
        InAppNotification n = new InAppNotification();
        n.setUserId(userId);
        n.setTitle(title);
        n.setBody(body);
        n.setKind(kind);
        n.setReadFlag(read);
        repo.save(n);
    }

    /** Production : crée le premier administrateur depuis l'environnement s'il n'en existe pas (mot de passe conforme à la politique). */
    private void bootstrapAdmin(UserRepository users, PasswordEncoder encoder) {
        if (bootstrapAdminEmail == null || bootstrapAdminEmail.isBlank() || users.existsByRole(Role.ADMINISTRATEUR)) return;
        ma.ensat.hirelink.security.PasswordPolicy.validate(bootstrapAdminPassword, bootstrapAdminEmail, "Administrateur");
        User admin = new User();
        admin.setEmail(bootstrapAdminEmail.trim().toLowerCase());
        admin.setFullName("Administrateur");
        admin.setRole(Role.ADMINISTRATEUR);
        admin.setPasswordHash(encoder.encode(bootstrapAdminPassword));
        admin.setEmailVerified(true);
        admin.setProfileComplete(true);
        users.save(admin);
        log.info("Administrateur initial créé : {} (la double authentification sera exigée à la première connexion)", admin.getEmail());
    }

    private void logAccounts() {
        log.info("══════════════════════════════════════════════════");
        log.info(" HireLink — comptes de démonstration (mots de passe : voir docs/GUIDE_INSTALLATION_ET_TEST.md)");
        log.info("  admin@hirelink.ma · n.bennani@atlasdigital.ma (Créateur) · k.benali@atlasdigital.ma");
        log.info("  m.alaoui@atlasdigital.ma · candidat@hirelink.ma · recruteur@hirelink.ma (Salma Berrada, Recruteur)");
        log.info("══════════════════════════════════════════════════");
    }
}
