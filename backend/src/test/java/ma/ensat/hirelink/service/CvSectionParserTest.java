package ma.ensat.hirelink.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CvSectionParserTest {

    private final CvSectionParser parser = new CvSectionParser();

    @Test
    void unStageJavaEstUneExperience() {
        CvSectionParser.Parsed parsed = parser.parse("""
                Sara El Amrani
                Etudiante ingenieure - Tetouan
                EXPERIENCES
                Stage developpeur Java, Atlas Digital
                FORMATION
                ENSA Tetouan, genie informatique
                COMPETENCES
                Java, Spring Boot, SQL
                LANGUES
                Francais, Anglais, Arabe
                """, List.of());
        assertEquals(1, parsed.experiences().size());
        CvSectionParser.Experience stage = parsed.experiences().get(0);
        assertEquals("STAGE", stage.kind());
        assertEquals("developpeur Java", stage.title());
        assertEquals("Atlas Digital", stage.organization());
        assertNull(stage.start());
        assertTrue(stage.datesIncomplete());
        assertTrue(parsed.sections().get("experience").contains("Atlas Digital"));
        assertTrue(parsed.sections().get("education").contains("ENSA"));
        assertTrue(parsed.sections().get("skills").contains("Java"));
        assertTrue(parsed.sections().get("languages").contains("Anglais"));
    }

    @Test
    void plusieursEmploisEtUneAlternance() {
        CvSectionParser.Parsed parsed = parser.parse("""
                EXPERIENCES
                Developpeur Java, Atlas Digital
                2020 - 2022
                Alternance data, Inwi
                2023
                """, List.of());
        assertEquals(2, parsed.experiences().size());
        assertEquals("EMPLOI", parsed.experiences().get(0).kind());
        assertEquals("2020", parsed.experiences().get(0).start());
        assertEquals("2022", parsed.experiences().get(0).end());
        assertEquals("ALTERNANCE", parsed.experiences().get(1).kind());
        assertEquals("Inwi", parsed.experiences().get(1).organization());
        assertTrue(parsed.experiences().get(1).datesIncomplete());
    }

    @Test
    void sansExperienceLeChampResteVide() {
        CvSectionParser.Parsed parsed = parser.parse("""
                Ali Ben
                FORMATION
                ENSA Tetouan
                COMPETENCES
                Java
                """, List.of());
        assertTrue(parsed.experiences().isEmpty());
        assertTrue(parsed.sections().get("experience").isBlank());
    }

    @Test
    void unProjetAcademiqueNestPasUnEmploi() {
        CvSectionParser.Parsed parsed = parser.parse("""
                PROJECTS
                Campus library app
                EDUCATION
                BSc Computer Science
                """, List.of());
        assertEquals(1, parsed.experiences().size());
        assertEquals("PROJET", parsed.experiences().get(0).kind());
        assertTrue(parsed.sections().get("experience").isBlank());
        assertTrue(parsed.sections().get("projects").contains("Campus"));
    }

    @Test
    void unCvAnglaisGardeLePosteEtLentreprise() {
        CvSectionParser.Parsed parsed = parser.parse("""
                Jane Doe
                WORK EXPERIENCE
                Software Engineer at Northwind
                January 2021 - March 2023
                SKILLS
                Java, SQL
                LANGUAGES
                English, French
                """, List.of());
        CvSectionParser.Experience job = parsed.experiences().get(0);
        assertEquals("EMPLOI", job.kind());
        assertEquals("Software Engineer", job.title());
        assertEquals("Northwind", job.organization());
        assertEquals("2021", job.start());
        assertEquals("2023", job.end());
        assertTrue(parsed.sections().get("languages").contains("Anglais"));
        assertTrue(parsed.sections().get("languages").contains("Français"));
    }

    @Test
    void lesEntreesAvecPucesEtLesProjetsRestentDistingues() {
        CvSectionParser.Parsed parsed = parser.parse("""
                EXPÉRIENCE PROFESSIONNELLE
                • Développeuse Java — Atlas Digital 2021 - 2024
                • Création d'une API de recrutement et tests automatisés
                PROJETS ACADÉMIQUES
                • Application de gestion de bibliothèque — ENSA Tétouan 2023
                """, List.of());

        assertEquals(2, parsed.experiences().size());
        assertEquals("EMPLOI", parsed.experiences().get(0).kind());
        assertEquals("Développeuse Java", parsed.experiences().get(0).title());
        assertEquals("Atlas Digital", parsed.experiences().get(0).organization());
        assertEquals("PROJET", parsed.experiences().get(1).kind());
        assertTrue(parsed.sections().get("projects").contains("bibliothèque"));
    }

    @Test
    void languagesFromOneLineKeepTheirOwnLevels() {
        CvSectionParser.Parsed parsed = parser.parse("""
                LANGUAGES
                English B2, French C1, Portuguese B1
                """, List.of());

        assertEquals("Anglais (B2), Français (C1), Portugais (B1)", parsed.sections().get("languages"));
    }

    @Test
    void desColonnesNonSepareesNeSontPasDevinees() {
        CvSectionParser.Parsed parsed = parser.parse("EXPERIENCES FORMATION\nStage Java Atlas ENSA\n", List.of());
        assertTrue(parsed.experiences().isEmpty());
        assertTrue(parsed.note().contains("colonnes"));
    }

    @Test
    void lesPucesNeDeviennentPasDesExperiences() {
        CvSectionParser.Parsed parsed = parser.parse("""
                EXPÉRIENCE PROFESSIONNELLE
                Développeuse Full-Stack (PFE) — Atlas Digital Labs févr. 2023 – juil. 2023
                • Conception d'un ATS Spring Boot / React
                • Mise en place de tests automatisés
                Stagiaire analyste de données — Cap Nord Consulting juil. 2022 – août 2022
                • Tableaux de bord Python et SQL
                """, List.of());

        assertEquals(2, parsed.experiences().size());
        assertEquals("Développeuse Full-Stack (PFE)", parsed.experiences().get(0).title());
        assertEquals("Atlas Digital Labs", parsed.experiences().get(0).organization());
        assertEquals("2023", parsed.experiences().get(0).start());
        assertEquals("2023", parsed.experiences().get(0).end());
        assertEquals("analyste de données", parsed.experiences().get(1).title());
        assertEquals("Cap Nord Consulting", parsed.experiences().get(1).organization());
    }

    @Test
    void formationLanguesEtPreferencesSontStructurees() {
        CvSectionParser.Parsed parsed = parser.parse("""
                Sara El Amrani
                PROFIL
                À la recherche d'un poste en CDI à Tétouan ou en télétravail partiel.
                FORMATION
                École nationale des sciences appliquées de Tétouan (ENSA Tétouan) — Cycle ingénieur — Génie informatique
                (2020 – 2023)
                LANGUES
                Français (C1), Anglais (B2), Arabe (Natif)
                """, List.of());

        assertEquals("École nationale des sciences appliquées de Tétouan", parsed.sections().get("education_school"));
        assertEquals("Cycle ingénieur", parsed.sections().get("education_degree"));
        assertEquals("Génie informatique", parsed.sections().get("education_domain"));
        assertEquals("2023", parsed.sections().get("graduation_year"));
        assertEquals("Français (C1), Anglais (B2), Arabe (Natif)", parsed.sections().get("languages"));
        assertEquals("Tétouan", parsed.sections().get("preferred_locations"));
        assertEquals("Télétravail", parsed.sections().get("work_mode"));
        assertTrue(parsed.sections().get("preferred_contracts").contains("CDI"));
    }

    @Test
    void extractsPhoneCityContractsAndLevelWithoutInventing() {
        CvSectionParser.Parsed parsed = parser.parse("""
                CONTACT
                Téléphone : 06 12 34 56 78
                Ville : Casablanca
                Objectif : Développeur Full-Stack
                Contrats recherchés : CDI, Alternance
                Niveau : Junior
                EXPERIENCES
                Développeur junior, Atlas Digital 2023 - 2024
                """, List.of());
        assertEquals("06 12 34 56 78", parsed.sections().get("phone"));
        assertEquals("Casablanca", parsed.sections().get("city"));
        assertEquals("Développeur Full-Stack", parsed.sections().get("sought_roles"));
        assertTrue(parsed.sections().get("preferred_contracts").contains("CDI"));
        assertTrue(parsed.sections().get("preferred_contracts").contains("Alternance"));
        assertEquals("Junior", parsed.sections().get("experience_level"));
    }

    @Test
    void lesProjetsTechniquesSontDetectesEtLesLignesDeStackIgnorees() {
        CvSectionParser.Parsed parsed = parser.parse("""
                DOUAE EL ASSAL
                Eleve ingenieure en informatique

                PROJETS TECHNIQUES

                LexHub -- Plateforme SaaS d'aide a la redaction de plaidoiries · PFA · WEBVOICE · 2026
                Next.js, FastAPI, PostgreSQL, Redis, MinIO, Docker, Whisper, OCR, LLM

                  • Conception et developpement d'une plateforme SaaS multi-cabinets.
                  • Transcription audio multilingue via Whisper.

                HireLink / ATS de recrutement -- Architecture microservices · 2026
                Java 21, Spring Boot, Spring Cloud, Eureka, JWT, Docker, MySQL, Swagger

                  • Developpement d'une plateforme ATS en microservices.

                Urbanisation SI -- Postes de travail virtuels medicaux · Projet academique en equipe · 2026-2027
                Proxmox (Type 1), VirtualBox (Type 2), Guacamole, urbanisation du SI

                  • Conception et mise en place d'une infrastructure de postes virtuels.

                COMPETENCES
                Langages et Web : Python, Java, TypeScript, React, Next.js
                """, List.of());

        assertEquals(3, parsed.experiences().size());
        assertTrue(parsed.experiences().stream().allMatch(e -> "PROJET".equals(e.kind())));
        assertEquals("LexHub", parsed.experiences().get(0).title());
        assertEquals("Plateforme SaaS d'aide a la redaction de plaidoiries", parsed.experiences().get(0).organization());
        assertEquals("2026", parsed.experiences().get(0).start());
        assertEquals("HireLink / ATS de recrutement", parsed.experiences().get(1).title());
        assertEquals("Architecture microservices", parsed.experiences().get(1).organization());
        assertEquals("2026", parsed.experiences().get(2).start());
        assertEquals("2027", parsed.experiences().get(2).end());
        assertTrue(parsed.experiences().stream().noneMatch(e -> "Next.js".equals(e.title())));
        assertTrue(parsed.sections().get("projects").contains("LexHub"));
        assertTrue(parsed.sections().get("projects").contains("Spring Boot"));
        assertTrue(parsed.sections().get("identity").contains("DOUAE EL ASSAL"));
        assertTrue(parsed.sections().get("identity").indexOf("LexHub") < 0);
        assertTrue(parsed.sections().get("skills").contains("React"));
    }

    @Test
    void lesEntreesSansDateNeSontPasDesLignesDeStack() {
        CvSectionParser.Parsed parsed = parser.parse("""
                EXPERIENCES
                Stage developpeur Java, Atlas Digital
                Developpeur Full Stack, Inwi
                """, List.of());

        assertEquals(2, parsed.experiences().size());
        assertEquals("Atlas Digital", parsed.experiences().get(0).organization());
        assertEquals("Inwi", parsed.experiences().get(1).organization());
    }

    @Test
    void casLimitesConserventLesInformationsDisponibles() {
        CvSectionParser.Parsed oneYear = parser.parse("""
                FORMATION
                Université de Rabat — Licence — Informatique
                2023
                """, List.of());
                assertEquals("", oneYear.sections().get("education_start"));
                assertEquals("", oneYear.sections().get("education_end"));
                assertEquals("2023", oneYear.sections().get("graduation_year"));

        CvSectionParser.Parsed severalLocations = parser.parse("""
                PROFIL
                Lieux recherchés : Tétouan, Tanger, Paris
                """, List.of());
        assertEquals("Tétouan, Tanger, Paris", severalLocations.sections().get("preferred_locations"));

        CvSectionParser.Parsed languagesWithoutLevels = parser.parse("""
                LANGUES
                Français, Anglais, Arabe
                """, List.of());
        assertEquals("Français, Anglais, Arabe", languagesWithoutLevels.sections().get("languages"));

        CvSectionParser.Parsed withoutLanguageHeading = parser.parse("""
                PROFIL
                Développeuse Java à Tétouan
                COMPETENCES
                Java, SQL
                """, List.of());
        assertEquals("", withoutLanguageHeading.sections().get("languages"));
    }

    @Test
    void huitCvSynthétiquesCouvrentLesMisesEnPageEtContenusDemandés() {
        CvSectionParser.Parsed frenchOneColumn = parser.parse("""
                Sara El Amrani
                EXPÉRIENCES
                Stage développeuse Java, Atlas Digital
                2023 - 2024
                FORMATION
                ENSA Tétouan — Cycle ingénieur
                COMPÉTENCES
                Java, Spring Boot
                """, List.of());
        assertEquals(1, frenchOneColumn.experiences().size());

        CvSectionParser.Parsed frenchTwoColumnText = parser.parse("""
                PROFIL
                Développeuse Java — Rabat
                EXPÉRIENCE
                Développeuse Java, Atlas Digital
                2022 - 2024
                FORMATION
                ENSA Rabat — Cycle ingénieur
                COMPÉTENCES
                Java, SQL
                """, List.of());
        assertEquals(1, frenchTwoColumnText.experiences().size());

        CvSectionParser.Parsed englishWithProjects = parser.parse("""
                Jane Doe
                WORK EXPERIENCE
                Software Engineer at Northwind
                January 2021 - March 2023
                PROJECTS
                Campus library application
                EDUCATION
                BSc Computer Science
                """, List.of());
        assertEquals(1, englishWithProjects.experiences().stream()
                .filter(experience -> !"PROJET".equals(experience.kind())).count());
        assertTrue(englishWithProjects.sections().get("projects").contains("Campus"));

        CvSectionParser.Parsed englishWithoutProjects = parser.parse("""
                John Smith
                PROFESSIONAL EXPERIENCE
                Data Analyst — Contoso
                2020 - 2022
                EDUCATION
                Bachelor of Statistics
                """, List.of());
        assertEquals(1, englishWithoutProjects.experiences().size());
        assertTrue(englishWithoutProjects.sections().get("projects").isBlank());

        CvSectionParser.Parsed variedDates = parser.parse("""
                EXPÉRIENCE PROFESSIONNELLE
                Analyste — Atlas
                2019
                Développeuse — Northwind
                2020 - 2021
                Ingénieure — Contoso
                2022 - présent
                """, List.of());
        assertEquals(3, variedDates.experiences().size());

        CvSectionParser.Parsed shortCv = parser.parse("""
                Ali Ben
                Étudiant en informatique
                Java, SQL
                """, List.of());
        assertTrue(shortCv.experiences().isEmpty());

        String longBullets = IntStream.range(0, 100)
                .mapToObj(i -> "• Livraison de la fonctionnalité " + i + " avec tests automatisés et documentation.")
                .collect(Collectors.joining("\n"));
        CvSectionParser.Parsed longCv = parser.parse("""
                EXPÉRIENCES
                Développeur, Atlas Digital
                2018 - 2024
                """ + longBullets, List.of());
        assertEquals(1, longCv.experiences().size());
        assertTrue(longBullets.length() > 5000);

        CvSectionParser.Parsed ambiguousTwoColumn = parser.parse(
                "EXPERIENCES FORMATION\nStage Java Atlas ENSA\n", List.of());
        assertTrue(ambiguousTwoColumn.experiences().isEmpty());
        assertTrue(ambiguousTwoColumn.note().contains("colonnes"));
    }
}
