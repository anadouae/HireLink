package ma.ensat.hirelink.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkillMatchingServiceTest {

    private final SkillMatchingService service =
            new SkillMatchingService(new SkillCatalogService(new TextMatcher()), new ObjectMapper());

    @Test
    void perfectOverlapYieldsHighScore() {
        assertEquals(100.0, service.computeMatchScore("Java,Spring,MySQL", "Java,Spring,MySQL"), 0.01);
    }

    @Test
    void partialOverlap() {
        double score = service.computeMatchScore("Java,Python", "Java,Spring,MySQL");
        assertTrue(score > 0 && score < 100);
    }

    @Test
    void emptyRequiredYieldsZero() {
        assertEquals(0.0, service.computeMatchScore("Java", ""), 0.01);
    }

    @Test
    void synonymsAndTyposAreMatched() {
        var detail = service.explain("js, spring, pyhton, Anglais (C1)", "JavaScript, Spring Boot, Python, Anglais (B2), Docker");
        assertEquals(4, detail.covered().size());
        assertEquals(java.util.List.of("Docker"), detail.missing());
        assertEquals(80.0, detail.score(), 0.01);
    }

    @Test
    void richProfileIsNotPenalised() {
        assertEquals(100.0, service.computeMatchScore("Java,Spring Boot,MySQL,Docker,Git,React,Linux,AWS", "Java,MySQL"), 0.01);
    }

    private static ma.ensat.hirelink.model.User candidate(String skills, String level, String contracts, String locs) {
        var u = new ma.ensat.hirelink.model.User();
        u.setSkills(skills);
        u.setExperienceLevel(level);
        u.setPreferredContracts(contracts);
        u.setPreferredLocations(locs);
        return u;
    }

    private static ma.ensat.hirelink.model.JobOffer offer(String req, String nice) {
        var o = new ma.ensat.hirelink.model.JobOffer();
        o.setRequiredSkills(req);
        o.setNiceToHaveSkills(nice);
        o.setContractType("CDI");
        o.setLocation("Tétouan · Hybride");
        o.setWorkMode(ma.ensat.hirelink.model.WorkMode.HYBRID);
        o.setExperienceLevel(ma.ensat.hirelink.model.ExperienceLevel.JUNIOR);
        return o;
    }

    @Test
    void weightedScoreIsFullWhenEverythingFits() {
        var c = service.evaluate(candidate("Java,Spring Boot,React,Anglais (C1)", "Junior", "CDI", "Tétouan,Hybride"),
                offer("Java,Spring Boot,Anglais (B2)", "React"));
        assertEquals(100.0, c.score(), 0.01);
        assertEquals(5, c.criteria().size());
        assertTrue(c.criteria().stream().noneMatch(k -> k.code().equals("CONTRACT") || k.code().equals("LOCATION")));
        assertEquals(1, c.conditions().size());
        assertEquals("LOCATION", c.conditions().get(0).code());
    }

    @Test
    void criteriaNotStatedByOfferAreRenormalised() {
        var o = offer("Java", null);
        var c = service.evaluate(candidate("Java", "Junior", "CDI", "Tétouan"), o);
        assertTrue(c.criteria().stream().filter(k -> k.code().equals("NICE")).allMatch(k -> !k.applicable()));
        assertEquals(100.0, c.score(), 0.01);
    }

    @Test
    void lessThanHalfRequiredSkillsIsFlaggedWithoutCap() {
        var c = service.evaluate(candidate("Java,Spring Boot,React", "Junior", "CDI", "Tétouan,Hybride"),
                offer("Java,Spring Boot,MySQL,Docker,Kubernetes", "React"));
        assertTrue(c.requiredCoverageBelowHalf());
        assertEquals(40.0, c.requiredCoverage(), 0.01);
        // (70 × 0,4 + 15 × 1) / 85 × 100 = 50,6 ; bonus 10 → 60,6 → 61 (pas de plafond)
        assertEquals(61.0, c.score(), 0.01);
        var none = service.evaluate(candidate("Figma", "Junior", "CDI", "Tétouan,Hybride"), offer("Java,Spring Boot", null));
        assertTrue(none.requiredCoverageBelowHalf());
        assertEquals(18.0, none.score(), 0.01); // 15 / 85 × 100 = 17,6 → 18
    }

    @Test
    void niceToHaveSkillsGiveProportionalBonusAndTotalStaysAt100() {
        var o = offer("Java,MySQL", "Docker,Git");
        o.setExperienceLevel(null);
        var c = service.evaluate(candidate("Java,Docker", "Junior", "CDI", "Tétouan"), o);
        assertTrue(!c.requiredCoverageBelowHalf()); // 50 % couvert : pas sous la moitié
        assertEquals(55.0, c.score(), 0.01); // 50 + (1 / 2) × 10
        var nice = c.criteria().stream().filter(k -> k.code().equals("NICE")).findFirst().orElseThrow();
        assertEquals(5.0, nice.points(), 0.01);
        var full = service.evaluate(candidate("Java,MySQL,Docker,Git", "Junior", "CDI", "Tétouan"), o);
        assertEquals(100.0, full.score(), 0.01);
    }

    @Test
    void scoreIsAnIntegerAndLocationIsNotScored() {
        var o = offer("Java,Spring Boot,MySQL", null);
        var here = service.evaluate(candidate("Java,Spring Boot", "Stagiaire", "CDI", "Tétouan,Hybride"), o);
        var elsewhere = service.evaluate(candidate("Java,Spring Boot", "Stagiaire", "CDI", "Casablanca"), o);
        assertEquals(Math.rint(here.score()), here.score(), 0.0);
        assertEquals(here.score(), elsewhere.score(), 0.0);
    }

    @Test
    void languageLevelBelowRequirementCountsHalf() {
        var c = service.evaluate(candidate("Java,Anglais (B1)", "Junior", "CDI", "Tétouan"), offer("Java,Anglais (B2)", null));
        var lang = c.criteria().stream().filter(k -> k.code().equals("LANGUAGES")).findFirst().orElseThrow();
        assertEquals(0.5, lang.ratio(), 0.001);
    }

    @Test
    void emptyProfileHasNoAvailableScore() {
        var empty = candidate(null, null, null, null);
        var withSkills = offer("Java,Spring Boot", "Docker");
        var withoutRequired = offer(null, null);
        assertEquals(null, service.evaluateIfAvailable(empty, withSkills));
        assertEquals(null, service.evaluateIfAvailable(empty, withoutRequired));
        var bare = new ma.ensat.hirelink.model.JobOffer();
        assertEquals(null, service.evaluateIfAvailable(candidate("Java", "Junior", "CDI", "Tétouan"), bare));
    }

    @Test
    void manualSkillsWithoutCvAreEnough() {
        var c = service.evaluateIfAvailable(candidate("Java,Spring Boot", "Junior", "CDI", "Tétouan,Hybride"),
                offer("Java,Spring Boot", null));
        assertTrue(c != null && c.score() > 0);
    }

    @Test
    void missingProfileCriteriaScoreZeroAndIdentifyIncompleteProfile() {
        var c = service.evaluateIfAvailable(candidate("Java", null, null, null), offer("Java", null));
        assertTrue(c.score() > 0);
        assertTrue(c.profileIncomplete());
        assertTrue(c.incompleteCriteria().contains("Expérience"));
        assertEquals(0.0, c.criteria().stream().filter(k -> k.code().equals("EXPERIENCE")).findFirst().orElseThrow().ratio());
        assertTrue(c.criteria().stream().noneMatch(k -> k.code().equals("CONTRACT")));
        assertTrue(c.criteria().stream().filter(k -> k.code().equals("EXPERIENCE")).findFirst().orElseThrow()
                .detail().contains("aucune expérience"));
    }

    @Test
    void savedExperienceEducationAndCvLanguagesFeedTheScore() {
        var c = candidate("Java", null, "CDI", "Tétouan,Hybride");
        c.setProfileExperiences("[{\"title\":\"Développeuse\",\"startDate\":\"2020-01\",\"endDate\":\"2023-12\"}]");
        c.setProfileEducations("[{\"degree\":\"Master\"}]");
        c.setCvSections("{\"languages\":\"Anglais (B2)\"}");
        var o = offer("Java,Anglais (B2)", null);
        o.setExperienceLevel(ma.ensat.hirelink.model.ExperienceLevel.INTERMEDIATE);
        o.setEducationLevel(ma.ensat.hirelink.model.EducationLevel.BAC_5);

        var score = service.evaluateIfAvailable(c, o);
        assertEquals(100.0, score.score(), 0.01);
        assertTrue(score.criteria().stream().filter(k -> k.code().equals("EXPERIENCE")).findFirst().orElseThrow().ratio() == 1.0);
        assertTrue(score.criteria().stream().filter(k -> k.code().equals("EDUCATION")).findFirst().orElseThrow().ratio() == 1.0);
        assertTrue(score.criteria().stream().filter(k -> k.code().equals("LANGUAGES")).findFirst().orElseThrow().ratio() == 1.0);
        assertTrue(!score.incompleteCriteria().contains("Expérience"));
    }

    @Test
    void scoresAreOrdered() {
        var o = offer("Java,Spring Boot,MySQL", "Docker");
        double good = service.evaluate(candidate("Java,Spring Boot,MySQL,Docker", "Junior", "CDI", "Tétouan"), o).score();
        double mid = service.evaluate(candidate("Java,Spring Boot,MySQL", "Senior", "Stage", "Casablanca"), o).score();
        double low = service.evaluate(candidate("Java", "Stagiaire", "Stage", "Remote"), o).score();
        assertTrue(good > mid && mid > low, good + " > " + mid + " > " + low);
    }
}
