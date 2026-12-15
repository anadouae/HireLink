package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.model.Membership;
import ma.ensat.hirelink.model.OrgRole;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.PrepPack;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.Trainer;
import ma.ensat.hirelink.model.TrainerPack;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.model.VerificationCase;
import ma.ensat.hirelink.model.VerificationEvidence;
import ma.ensat.hirelink.model.VerificationSpecialty;
import ma.ensat.hirelink.repository.MembershipRepository;
import ma.ensat.hirelink.repository.OrganizationRepository;
import ma.ensat.hirelink.repository.PrepPackRepository;
import ma.ensat.hirelink.repository.TrainerPackRepository;
import ma.ensat.hirelink.repository.TrainerRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.repository.VerificationCaseRepository;
import ma.ensat.hirelink.repository.VerificationEvidenceRepository;
import ma.ensat.hirelink.repository.VerificationSpecialtyRepository;
import ma.ensat.hirelink.service.CompanyVerificationService;
import ma.ensat.hirelink.service.ExpertService;
import ma.ensat.hirelink.service.OrganizationService;
import ma.ensat.hirelink.service.PrepService;
import ma.ensat.hirelink.service.VerificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Anomalies critiques de la vague 2, rejouées après correctif : une seule voie d'approbation,
 * preuves obligatoires validées et non expirées, exigences recruteur distinctes, suspension non
 * contournable, fichiers examinés protégés, historique relié, visibilité limitée aux spécialités
 * approuvées et progression alignée sur la soumission. Roule dans la transaction du test.
 */
@SpringBootTest
@Transactional
class VerificationGatesIntegrationTest {

    @Autowired VerificationService verification;
    @Autowired ExpertService experts;
    @Autowired PrepService prep;
    @Autowired OrganizationService orgService;
    @Autowired CompanyVerificationService companyVerification;
    @Autowired UserRepository users;
    @Autowired OrganizationRepository organizations;
    @Autowired MembershipRepository memberships;
    @Autowired TrainerRepository trainers;
    @Autowired VerificationCaseRepository cases;
    @Autowired VerificationEvidenceRepository evidence;
    @Autowired VerificationSpecialtyRepository specialties;
    @Autowired PrepPackRepository packs;
    @Autowired TrainerPackRepository trainerPacks;
    @Autowired ma.ensat.hirelink.repository.ExpertProofRepository expertProofs;

    private static final Map<String, Object> ALL_CHECKS =
            Map.of("identity", true, "qualification", true, "experience", true);

    private User user(Role role, String name) {
        User u = new User();
        u.setEmail(role.name().toLowerCase() + "-" + Long.toHexString(System.nanoTime()) + "@gate.hirelink.local");
        u.setFullName(name);
        u.setFirstName(name);
        u.setRole(role);
        u.setPlanTier(PlanTier.GRATUIT);
        u.setEmailVerified(true);
        u.setProfileComplete(true);
        u.setPasswordHash("$2a$10$integrationtestnopasswordhashunused000000000000000000");
        return users.save(u);
    }

    private User admin() {
        return user(Role.ADMINISTRATEUR, "Admin Gates");
    }

    private Organization organization(User owner, String name, String ice) {
        Organization o = new Organization();
        o.setName(name);
        o.setIce(ice);
        o.setOwner(owner);
        return organizations.save(o);
    }

    /** Organisation réellement rattachée à son créateur : nécessaire aux relances (ensureForRecruiter). */
    private Organization ownedOrganization(User owner, String name, String ice) {
        Organization o = organization(owner, name, ice);
        Membership m = new Membership();
        m.setOrganization(o);
        m.setUser(owner);
        m.setOrgRole(OrgRole.OWNER);
        m.setActive(true);
        memberships.save(m);
        return o;
    }

    private VerificationCase recruiterCase(User recruiter, Organization org) {
        VerificationCase c = verification.ensureCase(recruiter);
        c.setOrganizationId(org.getId());
        return cases.save(c);
    }

    /** Un document réel (PDF valide) : le centre n'accepte plus un simple lien comme preuve. */
    private static MultipartFile doc(String label) {
        return ma.ensat.hirelink.support.TestDocuments.evidence(label);
    }

    private VerificationEvidence proof(User owner, String kind, String label, String scope) {
        Map<String, Object> view = verification.addEvidence(owner, kind, label, "Preuve " + label, scope, null,
                null, doc(label));
        return evidence.findById(((Number) view.get("id")).longValue()).orElseThrow();
    }

    private VerificationEvidence proof(User owner, String kind, String label, String scope, String specialtyCode) {
        Map<String, Object> view = verification.addEvidence(owner, kind, label, "Preuve " + label, scope,
                specialtyCode, null, doc(label));
        return evidence.findById(((Number) view.get("id")).longValue()).orElseThrow();
    }

    private int percent(Map<String, Object> overview) {
        return ((Number) ((Map<?, ?>) overview.get("progress")).get("percent")).intValue();
    }

    private Trainer trainer(User expertUser, String bio, String domains) {
        Trainer t = new Trainer();
        t.setUser(expertUser);
        t.setFullName(expertUser.getFullName());
        t.setEmail(expertUser.getEmail());
        t.setBio(bio);
        t.setDomains(domains);
        t.setStatus("ACTIVE");
        t.setActive(true);
        t.setPublished(false);
        t.setVerificationStatus("PENDING");
        return trainers.save(t);
    }

    private HttpStatus refused(Runnable call) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, call::run);
        return HttpStatus.valueOf(ex.getStatusCode().value());
    }

    /* --------------------------------------------------- approbation et scopes distincts */

    @org.junit.jupiter.api.Test
    void approbationExigeDesPreuvesValideesEtDeuxScopesDistincts() {
        User admin = admin();
        User recruiter = user(Role.RECRUTEUR, "Recruteur Gates");
        Organization org = organization(recruiter, "Acme Gates", "123456789000012");
        VerificationCase c = recruiterCase(recruiter, org);

        proof(recruiter, "ORG_REGISTRATION", "Registre", "ORGANIZATION");
        assertEquals(75, percent(verification.myOverview(recruiter)),
                "l'autorisation du représentant reste une étape distincte");

        ResponseStatusException incomplete = assertThrows(ResponseStatusException.class, () -> verification.submit(recruiter));
        assertTrue(incomplete.getReason().contains("autorisation"), incomplete.getReason());

        VerificationEvidence mandate = proof(recruiter, "REPRESENTATION_MANDATE", "Mandat", "REPRESENTATIVE");
        assertEquals(100, percent(verification.myOverview(recruiter)));
        verification.submit(recruiter);

        // Preuves seulement déposées : l'approbation est refusée.
        ResponseStatusException notValidated = assertThrows(ResponseStatusException.class,
                () -> verification.decideCase(admin, c.getId(), "APPROVE", null, null));
        assertTrue(notValidated.getReason().contains("validée"), notValidated.getReason());

        for (VerificationEvidence e : evidence.findByCaseIdOrderByCreatedAtAsc(c.getId())) {
            verification.decideEvidence(admin, e.getId(), "VALIDATE", null);
        }
        Map<String, Object> detail = verification.decideCase(admin, c.getId(), "APPROVE", null, Map.of("organization", true, "representative", true));
        assertEquals("APPROVED", detail.get("status"));
        assertTrue(organizations.findById(org.getId()).orElseThrow().isVerified());
    }

    @org.junit.jupiter.api.Test
    void preuveRefuseeOuExpireeBloqueToujoursLApprobation() {
        User admin = admin();
        User recruiter = user(Role.RECRUTEUR, "Recruteur Expiration");
        Organization org = organization(recruiter, "Beta Gates", "123456789000020");
        VerificationCase c = recruiterCase(recruiter, org);

        VerificationEvidence existence = proof(recruiter, "ORG_REGISTRATION", "Registre", "ORGANIZATION");
        VerificationEvidence mandate = proof(recruiter, "REPRESENTATION_MANDATE", "Mandat", "REPRESENTATIVE");
        verification.submit(recruiter);
        verification.decideEvidence(admin, existence.getId(), "VALIDATE", null);
        verification.decideEvidence(admin, mandate.getId(), "REFUSE", "Mandat illisible");

        ResponseStatusException refused = assertThrows(ResponseStatusException.class,
                () -> verification.decideCase(admin, c.getId(), "APPROVE", null, null));
        assertTrue(refused.getReason().contains("autorisation"), refused.getReason());

        VerificationEvidence renewed = proof(recruiter, "REPRESENTATION_MANDATE", "Mandat 2", "REPRESENTATIVE");
        verification.decideEvidence(admin, renewed.getId(), "VALIDATE", null);
        renewed.setExpiresAt(Instant.now().minus(1, ChronoUnit.DAYS));
        evidence.save(renewed);

        ResponseStatusException expired = assertThrows(ResponseStatusException.class,
                () -> verification.decideCase(admin, c.getId(), "APPROVE", null, null));
        assertTrue(expired.getReason().contains("autorisation"), expired.getReason());

        renewed.setExpiresAt(Instant.now().plus(30, ChronoUnit.DAYS));
        evidence.save(renewed);
        assertEquals("APPROVED", verification.decideCase(admin, c.getId(), "APPROVE", null, null).get("status"));
    }

    /* --------------------------------------------------- suspension et suppression */

    @org.junit.jupiter.api.Test
    void suspensionInterditTouteNouvelleSoumission() {
        User admin = admin();
        User recruiter = user(Role.RECRUTEUR, "Recruteur Suspendu");
        Organization org = organization(recruiter, "Gamma Gates", "123456789000030");
        VerificationCase c = recruiterCase(recruiter, org);
        proof(recruiter, "ORG_REGISTRATION", "Registre", "ORGANIZATION");
        proof(recruiter, "REPRESENTATION_MANDATE", "Mandat", "REPRESENTATIVE");
        verification.submit(recruiter);

        verification.decideCase(admin, c.getId(), "SUSPEND", "Suspension de contrôle", null);
        assertEquals(HttpStatus.CONFLICT, refused(() -> verification.submit(recruiter)),
                "une nouvelle soumission ne lève pas la suspension");

        verification.decideCase(admin, c.getId(), "REOPEN", null, null);
        assertEquals("PENDING", verification.submit(recruiter).get("status"));
    }

    @org.junit.jupiter.api.Test
    void preuveValideeOuExamineeNonSupprimableMemeParLAncienneRoute() {
        User admin = admin();
        User recruiter = user(Role.RECRUTEUR, "Recruteur Protection");
        Organization org = organization(recruiter, "Delta Gates", "123456789000040");
        VerificationCase c = recruiterCase(recruiter, org);

        VerificationEvidence validated = proof(recruiter, "ORG_REGISTRATION", "Registre", "ORGANIZATION");
        verification.decideEvidence(admin, validated.getId(), "VALIDATE", null);
        assertEquals(HttpStatus.CONFLICT, refused(() -> verification.deleteEvidence(recruiter, validated.getId())));

        VerificationEvidence examined = proof(recruiter, "REPRESENTATION_MANDATE", "Mandat", "REPRESENTATIVE");
        verification.decideEvidence(admin, examined.getId(), "REFUSE", "Illisible");
        assertEquals(HttpStatus.CONFLICT, refused(() -> verification.deleteEvidence(recruiter, examined.getId())),
                "une preuve citée dans l'historique reste conservée");

        VerificationEvidence fresh = proof(recruiter, "OTHER", "Brouillon", "CASE");
        verification.deleteEvidence(recruiter, fresh.getId());

        // Ancienne route expert : le fichier miroir validé n'est jamais supprimé.
        User expert = user(Role.FORMATEUR, "Expert Protection");
        trainer(expert, "J'accompagne les candidats depuis plus de dix ans sur les entretiens techniques.",
                "ENTRETIEN");
        VerificationEvidence mirrored = proof(expert, "IDENTITY", "CIN miroir", "CASE");
        verification.decideEvidence(admin, mirrored.getId(), "VALIDATE", null);
        assertFalse(verification.removeExpertProof(expert, mirrored.getStorageKey(), null), "le miroir validé doit rester");
        assertTrue(evidence.findById(mirrored.getId()).isPresent());
        VerificationCase expertCase = verification.ensureCase(expert);
        assertNotNull(c.getId());

        VerificationEvidence deletable = proof(expert, "OTHER", "Note libre", "CASE");
        assertTrue(verification.removeExpertProof(expert, deletable.getStorageKey(), null));
        assertTrue(evidence.findById(deletable.getId()).isEmpty());
        assertEquals(expertCase.getId(), cases.findByUserIdAndCaseType(expert.getId(), "EXPERT").orElseThrow().getId());
    }

    /* --------------------------------------------------- historique relié */

    @org.junit.jupiter.api.Test
    @SuppressWarnings("unchecked")
    void historiqueRelieChaqueDecisionASaPreuveOuSaSpecialite() {
        User admin = admin();
        User expert = user(Role.FORMATEUR, "Expert Historique");
        Trainer t = trainer(expert, "Je prépare les candidats aux entretiens et je relis leurs CV depuis huit ans.",
                "ENTRETIEN");
        verification.ensureCase(expert);
        Map<String, Object> specialty = verification.requestSpecialty(expert, "ENTRETIEN", null);
        Number specialtyId = (Number) specialty.get("id");
        VerificationEvidence identity = proof(expert, "IDENTITY", "CIN historique", "CASE");

        Map<String, Object> afterEvidence = verification.decideEvidence(admin, identity.getId(), "VALIDATE", null);
        Map<String, Object> evidenceEntry = ((List<Map<String, Object>>) afterEvidence.get("history")).stream()
                .filter(h -> "EVIDENCE_VALIDATE".equals(h.get("action"))).findFirst().orElseThrow();
        assertEquals(identity.getId(), ((Number) evidenceEntry.get("evidenceId")).longValue());
        assertEquals("CIN historique", evidenceEntry.get("evidenceLabel"));

        // Une pièce d'identité ne dit rien d'une compétence : la spécialité reste inapprouvable.
        assertEquals(HttpStatus.BAD_REQUEST,
                refused(() -> verification.decideSpecialty(admin, specialtyId.longValue(), "APPROVE", null)));

        VerificationEvidence skill = proof(expert, "CERTIFICATION", "Certification entretiens", "SPECIALTY", "ENTRETIEN");
        verification.decideEvidence(admin, skill.getId(), "VALIDATE", null);
        Map<String, Object> afterSpecialty = verification.decideSpecialty(admin, specialtyId.longValue(), "APPROVE", null);
        Map<String, Object> specialtyEntry = ((List<Map<String, Object>>) afterSpecialty.get("history")).stream()
                .filter(h -> "SPECIALTY_APPROVE".equals(h.get("action"))).findFirst().orElseThrow();
        assertEquals(specialtyId.longValue(), ((Number) specialtyEntry.get("specialtyId")).longValue());
        assertEquals("ENTRETIEN", specialtyEntry.get("specialtyCode"));
        assertEquals(t.getId(), cases.findByUserIdAndCaseType(expert.getId(), "EXPERT").orElseThrow().getTrainerId());
    }

    /* --------------------------------------------------- parcours expert complet + visibilité */

    @org.junit.jupiter.api.Test
    void progressionAligneeEtVisibiliteLimiteeAuxSpecialitesApprouvees() {
        User admin = admin();
        User expert = user(Role.FORMATEUR, "Expert Packs");
        Trainer t = trainer(expert, "Coach carrière : dix ans de recrutement et de préparation aux entretiens.",
                "ENTRETIEN,CV");
        verification.ensureCase(expert);
        verification.requestSpecialty(expert, "ENTRETIEN", null);

        assertEquals(60, percent(verification.myOverview(expert)), "3 étapes de soumission sur 5");
        VerificationEvidence identity = proof(expert, "IDENTITY", "CIN", "CASE");
        assertEquals(80, percent(verification.myOverview(expert)), "identité = 4e étape");
        proof(expert, "DIPLOMA", "Diplome", "CASE");
        assertEquals(100, percent(verification.myOverview(expert)));

        verification.submit(expert);
        for (VerificationEvidence e : evidence.findByCaseIdOrderByCreatedAtAsc(
                cases.findByUserIdAndCaseType(expert.getId(), "EXPERT").orElseThrow().getId())) {
            verification.decideEvidence(admin, e.getId(), "VALIDATE", null);
        }
        VerificationSpecialty approved = specialties.findByTrainerIdAndSpecialtyCode(t.getId(), "ENTRETIEN").orElseThrow();
        verification.decideSpecialty(admin, approved.getId(), "APPROVE", null);
        verification.decideCase(admin, cases.findByUserIdAndCaseType(expert.getId(), "EXPERT").orElseThrow().getId(),
                "APPROVE", null, ALL_CHECKS);

        assertEquals(Set.of("ENTRETIEN"), verification.approvedSpecialtyCodes(t.getId()));
        assertTrue(verification.isExpertPubliclyVisible(trainers.findById(t.getId()).orElseThrow()));
        assertTrue(experts.publishedExperts(null, null).stream()
                        .noneMatch(m -> t.getId().equals(((Number) m.get("id")).longValue())),
                "un expert validé sans engagement accepté reste invisible côté candidats");
        Trainer committed = trainers.findById(t.getId()).orElseThrow();
        committed.setCommitmentAccepted(true);
        committed.setCommitmentAcceptedAt(Instant.now());
        trainers.save(committed);

        PrepPack cv = pack("CV", "CV Gates");
        PrepPack interview = pack("ENTRETIEN", "Entretiens Gates");
        trainerPacks.save(new TrainerPack(t.getId(), cv.getId()));
        trainerPacks.save(new TrainerPack(t.getId(), interview.getId()));

        List<Map<String, Object>> published = experts.publishedExperts(null, null);
        Map<String, Object> card = published.stream().filter(m -> t.getId().equals(((Number) m.get("id")).longValue()))
                .findFirst().orElseThrow();
        assertEquals(List.of("ENTRETIEN"), card.get("packCodes"), "le pack CV non approuvé reste invisible");
        Map<String, Object> detail = experts.publishedExpert(t.getId(), null);
        assertEquals(List.of("ENTRETIEN"), detail.get("packCodes"));

        User candidate = user(Role.CANDIDAT, "Candidat Gates");
        assertEquals(HttpStatus.BAD_REQUEST, refused(() -> prep.reserve(candidate, cv.getId(), null, t.getId())),
                "réserver un pack non approuvé est impossible");
        Map<String, Object> reservation = prep.reserve(candidate, interview.getId(), null, t.getId());
        assertNotNull(reservation.get("id"), "le pack approuvé reste réservable");
    }

    private PrepPack pack(String code, String label) {
        // D'autres classes non transactionnelles (port aléatoire) peuvent déjà avoir validé ce code
        // dans le schéma temporaire partagé : on réutilise la ligne au lieu de violer l'unicité.
        PrepPack p = packs.findByCodeIgnoreCase(code).orElseGet(PrepPack::new);
        p.setCode(code);
        p.setLabel(label);
        p.setPriceTtcMad(299);
        p.setActive(true);
        return packs.save(p);
    }

    private void legacyProofs(Trainer t) {
        for (String kind : List.of("IDENTITY", "DIPLOMA", "REFERENCE")) {
            ma.ensat.hirelink.model.ExpertProof p = new ma.ensat.hirelink.model.ExpertProof();
            p.setTrainerId(t.getId());
            p.setKind(kind);
            p.setLabel(kind);
            p.setFileSize(0);
            expertProofs.save(p);
        }
    }

    /* --------------------------------------------------- ancienne route déléguée */

    @org.junit.jupiter.api.Test
    void dossierAmorceAutoriseLaPublicationSansEcraserUneDecision() {
        User recruiter = user(Role.RECRUTEUR, "Recruteur Démo");
        Organization org = ownedOrganization(recruiter, "Demo Amorce", "123456789000050");
        assertFalse(verification.canPublishOffers(recruiter, org));

        verification.seedApprovedRecruiterCase(recruiter, org);
        assertTrue(verification.canPublishOffers(recruiter, org), "le compte amorcé doit pouvoir publier");
        assertTrue(organizations.findById(org.getId()).orElseThrow().isVerified());

        VerificationCase c = cases.findByUserIdAndCaseType(recruiter.getId(), VerificationService.RECRUITER).orElseThrow();
        assertEquals("APPROVED", c.getStatus());
        c.setStatus(VerificationService.REJECTED);
        cases.save(c);
        verification.seedApprovedRecruiterCase(recruiter, org);
        assertEquals(VerificationService.REJECTED,
                cases.findByUserIdAndCaseType(recruiter.getId(), VerificationService.RECRUITER).orElseThrow().getStatus(),
                "une décision déjà prise n'est jamais remplacée par l'amorçage");
        assertFalse(verification.canPublishOffers(recruiter, org));
    }

    @org.junit.jupiter.api.Test
    void ancienneRouteDeVerificationNePeutPlusContournerLeCentre() {
        User admin = admin();
        User expert = user(Role.FORMATEUR, "Expert Legacy");
        Trainer t = trainer(expert, "J'ai recruté pendant douze ans et j'accompagne les jeunes diplômés.",
                "ENTRETIEN");
        legacyProofs(t);
        verification.ensureCase(expert);
        verification.requestSpecialty(expert, "ENTRETIEN", null);
        proof(expert, "IDENTITY", "CIN legacy", "CASE");
        proof(expert, "DIPLOMA", "Diplome legacy", "CASE");

        assertEquals(HttpStatus.BAD_REQUEST, refused(() -> experts.verify(admin, t.getId(), true, "OK", ALL_CHECKS)),
                "preuves non validées : la route historique refuse");
        assertEquals("PENDING", trainers.findById(t.getId()).orElseThrow().getVerificationStatus());

        VerificationCase c = cases.findByUserIdAndCaseType(expert.getId(), "EXPERT").orElseThrow();
        for (VerificationEvidence e : evidence.findByCaseIdOrderByCreatedAtAsc(c.getId())) {
            verification.decideEvidence(admin, e.getId(), "VALIDATE", null);
        }
        assertEquals(HttpStatus.BAD_REQUEST, refused(() -> experts.verify(admin, t.getId(), true, "OK", ALL_CHECKS)),
                "spécialité non approuvée : la route historique refuse toujours");

        VerificationSpecialty specialty = specialties.findByTrainerIdAndSpecialtyCode(t.getId(), "ENTRETIEN").orElseThrow();
        verification.decideSpecialty(admin, specialty.getId(), "APPROVE", null);
        Map<String, Object> ok = experts.verify(admin, t.getId(), true, "Profil complet", ALL_CHECKS);
        assertEquals("APPROVED", ok.get("verificationStatus"));
        assertTrue((Boolean) ok.get("published"));
        assertEquals("APPROVED", cases.findByUserIdAndCaseType(expert.getId(), "EXPERT").orElseThrow().getStatus());
    }

    /* --------------------------------------------------- relance sans contournement du dossier */

    @org.junit.jupiter.api.Test
    void relanceNeRessusciteJamaisUnDossierNonApprouve() {
        User admin = admin();
        User recruiter = user(Role.RECRUTEUR, "Recruteur Relance");
        Organization org = ownedOrganization(recruiter, "Epsilon Relance", "123456789000050");
        VerificationCase c = recruiterCase(recruiter, org);
        proof(recruiter, "ORG_REGISTRATION", "Registre", "ORGANIZATION");
        proof(recruiter, "REPRESENTATION_MANDATE", "Mandat", "REPRESENTATIVE");
        verification.submit(recruiter);

        // Dossier en examen : la relance e-mail (domaine corporate) ne contourne pas l'attente.
        assertEquals(HttpStatus.CONFLICT, refused(() -> orgService.recheck(recruiter)));
        assertEquals("PENDING", organizations.findById(org.getId()).orElseThrow().getVerificationStatus());

        // Dossier refusé : ni l'entreprise ni l'administration ne remettent le badge par e-mail.
        verification.decideCase(admin, c.getId(), "REJECT", "Preuve d'existence illisible", null);
        Organization rejected = organizations.findById(org.getId()).orElseThrow();
        assertEquals("REJECTED", rejected.getVerificationStatus());
        assertFalse(rejected.isVerified());

        assertEquals(HttpStatus.CONFLICT, refused(() -> orgService.recheck(recruiter)));
        assertEquals(HttpStatus.CONFLICT, refused(() -> orgService.recheckByAdmin(rejected)));
        Organization after = organizations.findById(org.getId()).orElseThrow();
        assertFalse(after.isVerified());
        assertEquals("REJECTED", after.getVerificationStatus());
    }

    @org.junit.jupiter.api.Test
    void relanceRestaureUnDossierApprouveApresRetraitDuBadge() {
        User admin = admin();
        User recruiter = user(Role.RECRUTEUR, "Recruteur Restaure");
        Organization org = ownedOrganization(recruiter, "Zeta Restaure", "123456789000060");
        VerificationCase c = recruiterCase(recruiter, org);
        proof(recruiter, "ORG_REGISTRATION", "Registre", "ORGANIZATION");
        proof(recruiter, "REPRESENTATION_MANDATE", "Mandat", "REPRESENTATIVE");
        verification.submit(recruiter);
        for (VerificationEvidence e : evidence.findByCaseIdOrderByCreatedAtAsc(c.getId())) {
            verification.decideEvidence(admin, e.getId(), "VALIDATE", null);
        }
        verification.decideCase(admin, c.getId(), "APPROVE", null, Map.of("organization", true, "representative", true));
        assertTrue(organizations.findById(org.getId()).orElseThrow().isVerified());

        // Retrait du badge par l'administration : l'entreprise ne peut pas se le rendre seule…
        companyVerification.revokeByAdmin(organizations.findById(org.getId()).orElseThrow());
        assertEquals("ADMIN_REVOKED", organizations.findById(org.getId()).orElseThrow().getVerificationStatus());
        assertEquals(HttpStatus.CONFLICT, refused(() -> orgService.recheck(recruiter)));

        // …mais le dossier approuvé reste la source : l'administration le rétablit sans rejouer l'e-mail.
        Organization restored = orgService.recheckByAdmin(organizations.findById(org.getId()).orElseThrow());
        assertTrue(restored.isVerified());
        assertEquals("ADMIN_APPROVED", restored.getVerificationStatus());
        assertEquals("APPROVED", cases.findById(c.getId()).orElseThrow().getStatus());
    }

    /* --------------------------------------------------- E3 : document obligatoire et versions */

    @org.junit.jupiter.api.Test
    @SuppressWarnings("unchecked")
    void documentObligatoireEtLienReserveAuxPreuvesQuiSontUnePage() {
        User expert = user(Role.FORMATEUR, "Expert Document");
        trainer(expert, "Je prépare des candidats depuis neuf ans, surtout aux entretiens.", "ENTRETIEN");
        verification.ensureCase(expert);

        // Aucun fichier : le centre refuse, sauf pour une preuve qui EST une page publique.
        assertEquals(HttpStatus.BAD_REQUEST, refused(() ->
                verification.addEvidence(expert, "IDENTITY", "CIN sans fichier", null, "CASE", null, null, null)));
        Map<String, Object> linkedin = verification.addEvidence(expert, "LINKEDIN", "Profil LinkedIn", null, "CASE",
                null, "https://www.linkedin.com/in/salma-demo/", null);
        assertEquals("LINKEDIN", linkedin.get("kind"));

        // Un lien vers un document privé ne vérifie rien, et un lien LinkedIn hors profil est refusé.
        assertEquals(HttpStatus.BAD_REQUEST, refused(() -> verification.addEvidence(expert, "IDENTITY", "CIN par lien",
                null, "CASE", null, "https://exemple.ma/cin", null)));
        assertEquals(HttpStatus.BAD_REQUEST, refused(() -> verification.addEvidence(expert, "LINKEDIN", "Mauvais lien",
                null, "CASE", null, "https://exemple.ma/profil", null)));
        // LinkedIn sans lien ET sans fichier : rien à vérifier.
        assertEquals(HttpStatus.BAD_REQUEST, refused(() ->
                verification.addEvidence(expert, "LINKEDIN", "Vide", null, "CASE", null, null, null)));

        List<Map<String, Object>> rows = (List<Map<String, Object>>) verification.myOverview(expert).get("evidence");
        assertEquals(1, rows.size());
        assertEquals(Boolean.FALSE, rows.get(0).get("hasFile"));
    }

    @org.junit.jupiter.api.Test
    @SuppressWarnings("unchecked")
    void nouvelleVersionArchiveLANCIENNESansEffacerLHistorique() {
        User admin = admin();
        User expert = user(Role.FORMATEUR, "Expert Version");
        trainer(expert, "Dix ans de recrutement en cabinet, j'accompagne les junior en entretien.", "ENTRETIEN");
        verification.ensureCase(expert);

        VerificationEvidence first = proof(expert, "IDENTITY", "CIN 2019", "CASE");
        Map<String, Object> view = verification.addEvidence(expert, "IDENTITY", "CIN 2026", null, "CASE", null,
                null, doc("CIN-2026"));
        long newId = ((Number) view.get("id")).longValue();

        assertEquals(first.getId(), evidence.findById(newId).orElseThrow().getReplacesEvidenceId());
        assertEquals(VerificationService.REMPLACE, evidence.findById(first.getId()).orElseThrow().getStatus());
        assertEquals(1, usableCount(expert), "seule la version en cours compte dans le dossier");

        List<Map<String, Object>> rows = (List<Map<String, Object>>) verification.myOverview(expert).get("evidence");
        Map<String, Object> archived = rows.stream().filter(r -> "REMPLACE".equals(r.get("status"))).findFirst().orElseThrow();
        assertEquals(newId, ((Number) archived.get("replacedBy")).longValue());
        assertEquals("Remplacé", archived.get("statusLabel"));
        long caseId = cases.findByUserIdAndCaseType(expert.getId(), "EXPERT").orElseThrow().getId();
        assertTrue(((List<Map<String, Object>>) verification.adminDetail(caseId).get("evidence")).stream()
                .anyMatch(r -> "REMPLACE".equals(r.get("status"))), "l'administration voit les deux versions");

        assertTrue(((List<Map<String, Object>>) verification.myOverview(expert).get("history")).stream()
                .anyMatch(h -> "EVIDENCE_REPLACED".equals(h.get("action"))));

        // Version archivée : plus décidable, plus supprimable, mais toujours lisible.
        assertEquals(HttpStatus.CONFLICT, refused(() -> verification.decideEvidence(admin, first.getId(), "VALIDATE", null)));
        assertEquals(HttpStatus.CONFLICT, refused(() -> verification.deleteEvidence(expert, first.getId())));
        assertNotNull(verification.evidenceFile(expert, first.getId()));

        // Une preuve déjà validée ne peut pas être écartée en silence par une version plus récente.
        VerificationEvidence diploma = proof(expert, "DIPLOMA", "Master GRH", "CASE");
        verification.decideEvidence(admin, diploma.getId(), "VALIDATE", null);
        assertEquals(HttpStatus.CONFLICT, refused(() -> verification.addEvidence(expert, "DIPLOMA", "Master 2026",
                null, "CASE", null, null, doc("Master-2026"), diploma.getId())));
    }

    private long usableCount(User owner) {
        VerificationCase c = cases.findByUserIdAndCaseType(owner.getId(), "EXPERT").orElseThrow();
        return evidence.findByCaseIdOrderByCreatedAtAsc(c.getId()).stream()
                .filter(e -> !VerificationService.REMPLACE.equals(e.getStatus())).count();
    }

    /* --------------------------------------------------- E4 : portée, spécialité et RIB privé */

    @org.junit.jupiter.api.Test
    @SuppressWarnings("unchecked")
    void typePreuveRefuseHorsDeSaPorteeEtRIBResultPrive() {
        User admin = admin();
        User recruiter = user(Role.RECRUTEUR, "Recruteur Portee");
        Organization org = ownedOrganization(recruiter, "Portee SARL", "123456789000070");
        recruiterCase(recruiter, org);

        // Le RIB ne justifie ni l'organisation ni une compétence, et il n'existe que pour un expert.
        assertEquals(HttpStatus.BAD_REQUEST, refused(() ->
                verification.addEvidence(recruiter, "RIB", "RIB recruteur", null, "ORGANIZATION", null, null, doc("rib"))));
        assertEquals(HttpStatus.BAD_REQUEST, refused(() ->
                verification.addEvidence(recruiter, "RIB", "RIB recruteur", null, "CASE", null, null, doc("rib"))));
        // Une pièce d'identité ne justifie pas l'existence d'une organisation.
        assertEquals(HttpStatus.BAD_REQUEST, refused(() -> verification.addEvidence(recruiter, "IDENTITY", "CIN",
                null, "ORGANIZATION", null, null, doc("cin"))));

        User expert = user(Role.FORMATEUR, "Expert Portee");
        trainer(expert, "Neuf ans de recrutement tech, je prépare aux entretiens et aux négociations.", "CV");
        verification.ensureCase(expert);
        assertEquals(HttpStatus.BAD_REQUEST, refused(() ->
                verification.addEvidence(expert, "IDENTITY", "CIN", null, "SPECIALTY", null, null, doc("cin2"))));
        // L'identité ne peut pas étayer une spécialité, même rattachée à la bonne portée.
        verification.requestSpecialty(expert, "CV", null);
        assertEquals(HttpStatus.BAD_REQUEST, refused(() -> verification.addEvidence(expert, "IDENTITY", "CIN",
                null, "SPECIALTY", "CV", null, doc("cin3"))));

        Map<String, Object> rib = verification.addEvidence(expert, "RIB", "RIB Attijari", null, "CASE", null, null,
                doc("rib-expert"));
        assertTrue((Boolean) rib.get("bankDetail"), "le relevé est signalé comme donnée de paiement");
        VerificationEvidence ribRow = evidence.findById(((Number) rib.get("id")).longValue()).orElseThrow();
        assertTrue(ribRow.getStorageKey().startsWith("rib/"), "un RIB est rangé à part des justificatifs ordinaires");

        // Seuls le propriétaire et l'administration y accèdent. La trace laissée par la consultation est
        // prouvée dans ExpertPartnersIntegrationTest : l'audit s'écrit dans sa propre transaction, hors de
        // la transaction de test annulée par cette classe.
        assertEquals(HttpStatus.NOT_FOUND, refused(() -> verification.evidenceFile(recruiter, ribRow.getId())));
        assertNotNull(verification.evidenceFile(expert, ribRow.getId()));
        assertNotNull(verification.evidenceFile(admin, ribRow.getId()));

        // Le catalogue diffusé au front contient bien les nouveaux types.
        Map<String, Object> overview = verification.myOverview(expert);
        Map<String, String> catalog = (Map<String, String>) overview.get("kindCatalog");
        assertTrue(catalog.keySet().containsAll(List.of("LINKEDIN", "RIB", "FISCAL_STATUS", "CHARTER_ACCEPTANCE")));
        assertTrue(((List<String>) overview.get("linkProofKinds")).containsAll(List.of("LINKEDIN", "PORTFOLIO")));
    }
}
