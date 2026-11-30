package ma.ensat.hirelink.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class CandidateProgressService {
    private static final Set<String> LANGUAGES = Set.of(
            "arabe", "amazighe", "anglais", "chinois", "espagnol", "francais", "italien",
            "japonais", "neerlandais", "portugais", "russe", "tamazight", "turc", "allemand",
            "arabic", "amazigh", "berber", "chinese", "dutch", "english", "french", "german",
            "italian", "japanese", "portuguese", "russian", "spanish", "turkish"
    );

    private final ObjectMapper objectMapper;

    public CandidateProgressService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> calculate(User user, Map<String, Object> projection) {
        if (user.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }

        JsonNode draft = projection == null || projection.isEmpty() ? null : objectMapper.valueToTree(projection);
        JsonNode profile = draft == null ? null : draft.path("profile");
        String firstName = value(profile, "firstName", user.getFirstName());
        String lastName = value(profile, "lastName", user.getLastName());
        boolean identity = draft != null && (profile.has("firstName") || profile.has("lastName"))
                ? present(firstName) && present(lastName)
                : present(firstName) && present(lastName) || present(user.getFullName());

        String phone = value(profile, "phone", user.getPhone());
        String city = value(profile, "city", user.getCity());
        String country = value(profile, "country", user.getCountry());
        String skills = value(profile, "skills", user.getSkills());
        String soughtRoles = value(profile, "soughtRoles", user.getSoughtRoles());
        String preferredLocations = value(profile, "preferredLocations", user.getPreferredLocations());
        String workMode = value(profile, "workMode", user.getWorkMode());
        String school = value(profile, "school", user.getSchool());
        String educationDomain = value(profile, "educationDomain", user.getEducationDomain());

        JsonNode career = draft == null ? null : draft.path("career");
        List<JsonNode> experiences = storedArray(user.getProfileExperiences(), "expériences");
        List<JsonNode> educations = storedArray(user.getProfileEducations(), "formations");
        if (career != null && career.has("experiences") && career.get("experiences").isArray()) {
            experiences = nodes(career.get("experiences"));
        }
        if (career != null && career.has("educations") && career.get("educations").isArray()) {
            educations = nodes(career.get("educations"));
        }

        String languages = "";
        JsonNode cvSections = storedJson(user.getCvSections(), "sections du CV");
        if (cvSections != null) {
            languages = text(cvSections.path("languages"));
        }
        JsonNode sections = draft == null ? null : draft.path("sections");
        if (draft != null && draft.path("confirmedLanguages").asBoolean(false)) {
            languages = value(sections, "languages", languages);
        }

        JsonNode items = draft == null ? null : draft.path("items");
        if (items != null && items.isArray()) {
            for (JsonNode item : items) {
                String status = item.path("status").asText("");
                if (!"ACCEPTED".equals(status) && !"MODIFIED".equals(status)) continue;
                String id = item.path("id").asText("");
                if ("skills".equals(id)) {
                    skills = merge(skills, item.path("proposed").asText(""));
                } else if ("languages".equals(id) || "language".equals(id)) {
                    languages = merge(languages, item.path("proposed").asText(""));
                } else if ("preferred_locations".equals(id)) {
                    preferredLocations = item.path("proposed").asText(preferredLocations);
                } else if ("work_mode".equals(id)) {
                    workMode = item.path("proposed").asText(workMode);
                } else if (item.has("experience") && item.path("experience").isObject()) {
                    experiences.add(item.path("experience"));
                } else if (item.has("education") && item.path("education").isObject()) {
                    educations.add(item.path("education"));
                } else if ("education_text".equals(id) && present(item.path("proposed").asText(""))) {
                    educations.add(objectMapper.createObjectNode().put("degree", item.path("proposed").asText("")));
                }
            }
        }

        boolean hasCv = draft != null && draft.has("hasCv")
                ? draft.path("hasCv").asBoolean()
                : present(user.getCvStorageName());
        boolean hasExperience = experiences.stream().anyMatch(this::hasExperience);
        boolean hasEducation = educations.stream().anyMatch(this::hasEducation)
                || present(school) || present(educationDomain);
        List<String> skillValues = csv(skills);
        boolean hasLanguages = present(languages) || skillValues.stream().anyMatch(this::isLanguage);
        int technicalSkills = (int) skillValues.stream().filter(s -> !isLanguage(s)).count();
        boolean hasLocationPreference = present(preferredLocations) || present(workMode);

        double percent = (identity ? 10 : 0)
                + (present(phone) ? 5 : 0)
                + (present(city) || present(country) ? 5 : 0)
                + (hasCv ? 5 : 0)
                + (hasExperience ? 30 : 0)
                + (hasEducation ? 15 : 0)
                + (technicalSkills >= 3 ? 15 : 0)
                + (hasLanguages ? 5 : 0)
                + (present(soughtRoles) ? 5 : 0)
                + (hasLocationPreference ? 5 : 0);

        String nextStepKey = "complete";
        String nextStepLabel = "Profil complet";
        if (!hasExperience) {
            nextStepKey = "experience";
            nextStepLabel = "Ajouter une expérience";
        } else if (!hasEducation) {
            nextStepKey = "education";
            nextStepLabel = "Ajouter une formation";
        } else if (technicalSkills < 3) {
            nextStepKey = "skills";
            nextStepLabel = "Ajouter au moins 3 compétences techniques";
        } else if (!identity) {
            nextStepKey = "identity";
            nextStepLabel = "Compléter votre identité";
        } else if (!present(phone)) {
            nextStepKey = "phone";
            nextStepLabel = "Ajouter un téléphone";
        } else if (!(present(city) || present(country))) {
            nextStepKey = "location";
            nextStepLabel = "Ajouter une ville ou un pays";
        } else if (!hasCv) {
            nextStepKey = "cv";
            nextStepLabel = "Ajouter votre CV";
        } else if (!hasLanguages) {
            nextStepKey = "languages";
            nextStepLabel = "Ajouter une langue";
        } else if (!present(soughtRoles)) {
            nextStepKey = "roles";
            nextStepLabel = "Indiquer les métiers recherchés";
        } else if (!hasLocationPreference) {
            nextStepKey = "work-preferences";
            nextStepLabel = "Choisir un lieu ou un mode de travail";
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("percent", percent);
        result.put("nextStepKey", nextStepKey);
        result.put("nextStepLabel", nextStepLabel);
        result.put("draft", draft != null);
        return result;
    }

    private String value(JsonNode node, String key, String fallback) {
        return node != null && node.has(key) ? text(node.get(key)) : fallback == null ? "" : fallback;
    }

    private String text(JsonNode node) {
        return node == null || node.isNull() ? "" : node.asText("");
    }

    private boolean present(String value) {
        return value != null && !value.isBlank();
    }

    private List<JsonNode> storedArray(String json, String label) {
        JsonNode node = storedJson(json, label);
        return node == null || !node.isArray() ? new ArrayList<>() : nodes(node);
    }

    private JsonNode storedJson(String json, String label) {
        if (json == null || json.isBlank()) return null;
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException("Données de " + label + " invalides", e);
        }
    }

    private List<JsonNode> nodes(JsonNode array) {
        List<JsonNode> result = new ArrayList<>();
        array.forEach(result::add);
        return result;
    }

    private boolean hasExperience(JsonNode experience) {
        return present(text(experience.path("title")))
                || present(text(experience.path("position")))
                || present(text(experience.path("company")))
                || present(text(experience.path("organization")))
                || present(text(experience.path("missions")))
                || present(text(experience.path("achievements")));
    }

    private boolean hasEducation(JsonNode education) {
        return present(text(education.path("school")))
                || present(text(education.path("degree")))
                || present(text(education.path("domain")));
    }

    private List<String> csv(String value) {
        if (value == null || value.isBlank()) return List.of();
        Set<String> unique = new LinkedHashSet<>();
        for (String part : value.split("[,;\\n]")) {
            String item = part.trim();
            if (!item.isEmpty()) unique.add(item);
        }
        return new ArrayList<>(unique);
    }

    private String merge(String current, String proposed) {
        List<String> values = new ArrayList<>(csv(current));
        values.addAll(csv(proposed));
        return String.join(", ", new LinkedHashSet<>(values));
    }

    private boolean isLanguage(String value) {
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceFirst("[:(].*$", "")
                .trim();
        return LANGUAGES.stream().anyMatch(language ->
                normalized.equals(language) || normalized.startsWith(language + " "));
    }
}
