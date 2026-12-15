package ma.ensat.hirelink.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Assistant IA offres (T08) : prompts stricts (pas d'invention salaire / entreprise / conditions)
 * et parsing d'une proposition structuree avant validation recruteur.
 */
@Service
public class OfferAssistService {

    public enum Mode { GENERATE, CORRECT, REFORMULATE, STRUCTURE, TITLE }

    private final ObjectMapper json = new ObjectMapper();

    public Mode parseMode(String raw) {
        if (raw == null || raw.isBlank()) return Mode.REFORMULATE;
        String m = raw.trim().toUpperCase(Locale.ROOT);
        return switch (m) {
            case "GENERATE", "GENERER", "CREATE" -> Mode.GENERATE;
            case "CORRECT", "CORRIGER" -> Mode.CORRECT;
            case "STRUCTURE", "STRUCTURER" -> Mode.STRUCTURE;
            case "TITLE", "TITRE", "INTITULE" -> Mode.TITLE;
            default -> Mode.REFORMULATE;
        };
    }

    public String systemPrompt() {
        return "Tu es un redacteur RH francophone pour HireLink. "
                + "Tu reformules UNIQUEMENT a partir des informations fournies. "
                + "INTERDIT d'inventer : nom d'entreprise, salaire, avantages, lieu, type de contrat, "
                + "mode de travail, effectif, outils ou certifications absents du texte. "
                + "Si une info manque, omets-la. Pas de markdown. "
                + "Reponds UNIQUEMENT avec un objet JSON compact aux cles : "
                + "title, description, missions, requiredSkills, niceToHaveSkills, qualifications, benefits. "
                + "title = intitule court (3 a 8 mots) du poste, uniquement si Mode=TITLE. "
                + "requiredSkills et niceToHaveSkills = listes separees par des virgules. "
                + "benefits = liste separee par des virgules, uniquement si deja present dans le texte.";
    }

    public String userPrompt(Mode mode, String title, String description, String contractType,
                             String location, String workMode, String requiredSkills,
                             String niceToHaveSkills, String benefits) {
        StringBuilder sb = new StringBuilder();
        sb.append("Mode=").append(mode.name()).append('\n');
        sb.append("Titre=").append(nz(title)).append('\n');
        sb.append("Contrat fourni=").append(nz(contractType)).append('\n');
        sb.append("Lieu fourni=").append(nz(location)).append('\n');
        sb.append("Mode travail fourni=").append(nz(workMode)).append('\n');
        sb.append("Competences demandees=").append(nz(requiredSkills)).append('\n');
        sb.append("Competences appreciees=").append(nz(niceToHaveSkills)).append('\n');
        sb.append("Avantages fournis=").append(nz(benefits)).append('\n');
        sb.append("Description actuelle=\n").append(nz(description)).append('\n');
        sb.append(switch (mode) {
            case GENERATE -> "Genere une description professionnelle structuree a partir UNIQUEMENT des champs fournis. "
                    + "N'ajoute aucun salaire ni avantage non fourni.";
            case CORRECT -> "Corrige orthographe, grammaire et clarte sans changer le fond ni ajouter d'infos.";
            case STRUCTURE -> "Structure missions, competences, qualifications et avantages deja presents. "
                    + "Ne complete pas avec des inventions.";
            case REFORMULATE -> "Reformule de facon plus professionnelle et lisible sans inventer.";
            case TITLE -> "Propose UN seul intitule de poste, 3 a 8 mots, fidele au titre et a la description "
                    + "fournis. Mets-le dans la cle title. N'ajoute ni niveau, ni salaire, ni entreprise.";
        });
        return sb.toString();
    }

    /** Parse la reponse LLM ; tolere texte libre si JSON absent. */
    public Map<String, Object> parseSuggestion(String raw, String fallbackDescription) {
        Map<String, Object> out = new LinkedHashMap<>();
        String text = raw == null ? "" : raw.trim();
        JsonNode node = extractJson(text);
        if (node != null && node.isObject()) {
            out.put("title", textOf(node, "title", ""));
            out.put("description", textOf(node, "description", fallbackDescription));
            out.put("missions", textOf(node, "missions", ""));
            out.put("requiredSkills", textOf(node, "requiredSkills", textOf(node, "skills", "")));
            out.put("niceToHaveSkills", textOf(node, "niceToHaveSkills", ""));
            out.put("qualifications", textOf(node, "qualifications", ""));
            out.put("benefits", textOf(node, "benefits", ""));
        } else {
            out.put("title", "");
            out.put("description", text.isBlank() ? nz(fallbackDescription) : text);
            out.put("missions", "");
            out.put("requiredSkills", "");
            out.put("niceToHaveSkills", "");
            out.put("qualifications", "");
            out.put("benefits", "");
        }
        // Description enrichie si missions separees
        String desc = String.valueOf(out.get("description"));
        String missions = String.valueOf(out.get("missions"));
        String quals = String.valueOf(out.get("qualifications"));
        if ((desc == null || desc.isBlank()) && missions != null && !missions.isBlank()) {
            out.put("description", missions);
        } else if (missions != null && !missions.isBlank() && desc != null && !desc.contains(missions)) {
            out.put("description", desc.trim() + "\n\nMissions :\n" + missions.trim()
                    + (quals == null || quals.isBlank() ? "" : "\n\nProfil recherche :\n" + quals.trim()));
        }
        return out;
    }

    /**
     * Intitulé proposé : une seule ligne, sans puce ni guillemet, bornée à la longueur du champ.
     * Le modèle répond parfois en texte libre plutôt qu'en JSON — la proposition reste utilisable.
     */
    public String parseTitle(String raw, String fallback, int maxLength) {
        JsonNode node = extractJson(raw == null ? "" : raw.trim());
        if (node != null && node.isObject()) {
            // JSON reconnu : la clé title fait foi, un intitulé vide retombe sur le titre fourni.
            String fromJson = textOf(node, "title", "");
            return usableLine(fromJson.isBlank() ? nz(fallback) : fromJson, maxLength);
        }
        for (String line : nz(raw).split("\\R")) {
            String candidate = usableLine(line, maxLength);
            if (!candidate.isEmpty()) return candidate;
        }
        return nz(fallback);
    }

    /** Une ligne nettoyée, bornée au champ ; chaîne vide si la ligne ne porte aucun intitulé. */
    private static String usableLine(String line, int maxLength) {
        String candidate = line.replace("*", "").replace("#", "").replaceAll("^[-·]\\s+", "").trim();
        candidate = candidate.replaceAll("\\s{2,}", " ");
        while (candidate.toLowerCase(Locale.ROOT).startsWith("title")) {
            candidate = candidate.substring(5).replace(":", "").trim();
        }
        candidate = candidate.replaceAll("^[\"'«»{]+|[\"'«»}.,;:]+$", "").trim();
        if (candidate.isBlank()) return "";
        return candidate.length() > maxLength ? candidate.substring(0, maxLength).trim() : candidate;
    }

    private JsonNode extractJson(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            int start = text.indexOf('{');
            int end = text.lastIndexOf('}');
            if (start >= 0 && end > start) {
                return json.readTree(text.substring(start, end + 1));
            }
            return json.readTree(text);
        } catch (Exception e) {
            return null;
        }
    }

    private static String textOf(JsonNode node, String key, String fallback) {
        JsonNode v = node.get(key);
        if (v == null || v.isNull()) return fallback == null ? "" : fallback;
        String s = v.asText("").trim();
        return s.isEmpty() ? (fallback == null ? "" : fallback) : s;
    }

    private static String nz(String s) {
        return s == null ? "" : s.trim();
    }
}
