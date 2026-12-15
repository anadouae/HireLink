package ma.ensat.hirelink.support;

import ma.ensat.hirelink.model.VerificationCase;
import ma.ensat.hirelink.repository.VerificationCaseRepository;

import java.time.Instant;

/**
 * État « dossier recruteur approuvé », équivalent à une décision VALIDATE passée par l'administration.
 * La publication d'offres dépend de ce dossier, plus du seul indicateur historique de l'organisation.
 */
public final class VerificationFixtures {

    private VerificationFixtures() {}

    public static void approveRecruiter(VerificationCaseRepository repo, Long userId, Long orgId) {
        VerificationCase c = repo.findByUserIdAndCaseType(userId, "RECRUITER").orElseGet(VerificationCase::new);
        c.setUserId(userId);
        c.setCaseType("RECRUITER");
        c.setOrganizationId(orgId);
        c.setStatus("APPROVED");
        c.setSubmittedAt(Instant.now());
        c.setLastDecisionAt(Instant.now());
        c.setDecisionNote("Fixture d'intégration : dossier approuvé après vérification.");
        repo.save(c);
    }
}
