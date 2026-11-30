package ma.ensat.hirelink.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CandidateProgressServiceTest {
    private final CandidateProgressService service = new CandidateProgressService(new ObjectMapper());

    @Test
    void emptyProfileScoresZeroAndAnExperienceAddsThirtyPoints() {
        User user = new User();
        user.setRole(Role.CANDIDAT);
        user.setFullName("");
        assertEquals(0.0, score(user));

        user.setProfileExperiences("[{\"title\":\"Développeuse\",\"company\":\"HireLink\"}]");
        assertEquals(30.0, score(user));

        user.setProfileExperiences("[]");
        assertEquals(0.0, score(user));
    }

    @Test
    void optionalDemographicFieldsDoNotAffectProgress() {
        User user = new User();
        user.setRole(Role.CANDIDAT);
        user.setFullName("");
        user.setNationality("Marocaine");
        user.setBirthDate(java.time.LocalDate.of(1999, 1, 1));
        user.setGender("F");
        assertEquals(0.0, score(user));
    }

    @Test
    void draftProjectionCanMoveFromEmptyToExperienceAndBack() {
        User user = new User();
        user.setRole(Role.CANDIDAT);
        user.setFullName("");
        Map<String, Object> emptyDraft = Map.of(
                "profile", Map.of("firstName", "", "lastName", ""),
                "career", Map.of("experiences", java.util.List.of(), "educations", java.util.List.of()),
                "hasCv", false
        );
        Map<String, Object> draftWithExperience = Map.of(
                "profile", Map.of("firstName", "", "lastName", ""),
                "career", Map.of("experiences", java.util.List.of(
                        Map.of("title", "Développeuse", "company", "HireLink")
                )),
                "hasCv", false
        );
        assertEquals(0.0, score(user, emptyDraft));
        assertEquals(30.0, score(user, draftWithExperience));
        assertEquals(0.0, score(user, emptyDraft));
    }

    @Test
    void approvedProfileFieldsSumToOneHundredPoints() {
        User user = new User();
        user.setRole(Role.CANDIDAT);
        user.setFullName("Sara El Amrani");
        user.setFirstName("Sara");
        user.setLastName("El Amrani");
        user.setPhone("+212600000000");
        user.setCity("Rabat");
        user.setCvStorageName("cv.pdf");
        user.setProfileExperiences("[{\"title\":\"Développeuse\",\"company\":\"HireLink\"}]");
        user.setProfileEducations("[{\"school\":\"ENSA\",\"degree\":\"Ingénieure\"}]");
        user.setSkills("Java, Python, SQL, English");
        user.setCvSections("{\"languages\":\"English\"}");
        user.setSoughtRoles("Développeuse");
        user.setPreferredLocations("Rabat");
        user.setWorkMode("Hybride");
        user.setPreferredContracts("CDI");
        assertEquals(100.0, score(user));
    }

    private double score(User user) {
        return score(user, null);
    }

    private double score(User user, Map<String, Object> projection) {
        return (double) service.calculate(user, projection).get("percent");
    }
}
