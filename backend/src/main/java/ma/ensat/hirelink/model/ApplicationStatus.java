package ma.ensat.hirelink.model;

/**
 * Étapes du pipeline de candidature (ATS bilatéral).
 * Parcours HireLink : SUBMITTED → SCREENING → SHORTLISTED → INTERVIEW (fin positive sur la plateforme).
 * Refus possible jusqu'à l'entretien ; REJECTED et WITHDRAWN sont terminaux.
 */
public enum ApplicationStatus {
    SUBMITTED,
    SCREENING,
    SHORTLISTED,
    INTERVIEW,
    REJECTED,
    WITHDRAWN
}
