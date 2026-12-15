package ma.ensat.hirelink.integration;

import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Nettoyage complet du schéma de test partagé (HIRELINK_TEST_DB_MAIN) pour les classes
 * d'intégration : supprime, enfants avant parents, toutes les tables qui référencent users,
 * afin de ne pas hériter des lignes laissées par une classe exécutée avant.
 */
final class DbCleanup {

    private static final String[] TABLES = {
            "verification_decisions",
            "verification_evidence",
            "verification_specialties",
            "content_reports",
            "prep_earnings",
            "prep_messages",
            "prep_availabilities",
            "prep_target_offers",
            "prep_exceptional_cases",
            "prep_sessions",
            "prep_refunds",
            "expert_ratings",
            "expert_proofs",
            "expert_slots",
            "prep_waitlist",
            "prep_reservations",
            "verification_cases",
            "expert_weekly_hours",
            "expert_blocked_days",
            "expert_skills",
            "expert_access_tokens",
            "trainer_packs",
            "expert_applications",
            "plan_pack_credits",
            "prep_packs",
            "trainers",
            "application_question_answers",
            "application_views",
            "application_status_history",
            "applications",
            "scorecard_entries",
            "scorecard_criteria",
            "offer_application_questions",
            "job_offer_tags",
            "offer_pipeline_stages",
            "job_offers",
            "payment_transactions",
            "billing_invoices",
            "memberships",
            "organization_invitations",
            "organization_events",
            "organization_notes",
            "organization_departments",
            "organizations",
            "cv_import_items",
            "cv_import_drafts",
            "candidate_cvs",
            "profile_versions",
            "catalog_term_submissions",
            "notifications",
            "user_sessions",
            "legal_acceptances",
            "users"};

    private DbCleanup() {
    }

    static void wipeAll(JdbcTemplate jdbc) {
        for (String table : TABLES) {
            try {
                jdbc.update("DELETE FROM " + table);
            } catch (BadSqlGrammarException ignored) {
                /* table absente selon le schéma create-drop */
            }
        }
    }
}
