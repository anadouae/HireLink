package ma.ensat.hirelink.service;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Implementation locale deterministe (fallback) quand aucune cle API n'est configuree.
 * Respecte R15 : ne recoit que competences / intitule.
 */
@Component
public class LocalLlmProvider implements LlmProvider {
    @Override
    public LlmResult complete(String systemPrompt, String userPrompt) {
        String in = (systemPrompt == null ? "" : systemPrompt) + "\n" + (userPrompt == null ? "" : userPrompt);
        String lower = in.toLowerCase();
        StringBuilder out = new StringBuilder();
        if (lower.contains("redacteur rh") || lower.contains("mode=generate") || lower.contains("mode=correct")
                || lower.contains("mode=reformulate") || lower.contains("mode=structure")
                || lower.contains("description actuelle")) {
            String title = extractAfter(in, "Titre=");
            String desc = extractBlock(in, "Description actuelle=");
            String skills = extractAfter(in, "Competences demandees=");
            String benefits = extractAfter(in, "Avantages fournis=");
            if (title.isBlank()) title = "Poste";
            String body = desc.isBlank()
                    ? ("Nous recherchons un(e) " + title + ". Les missions et competences "
                    + "restent limitees aux informations fournies par le recruteur.")
                    : desc;
            out.append("{\"description\":").append(jsonStr(body))
                    .append(",\"missions\":").append(jsonStr("Contribuer aux missions du poste " + title + "."))
                    .append(",\"requiredSkills\":").append(jsonStr(skills))
                    .append(",\"niceToHaveSkills\":\"\"")
                    .append(",\"qualifications\":\"\"")
                    .append(",\"benefits\":").append(jsonStr(benefits))
                    .append('}');
        } else if (lower.contains("refus") || lower.contains("rejet")) {
            out.append("Brouillon de message de refus (a relire) :\n\n");
            out.append("Bonjour,\n\nNous vous remercions pour votre candidature. ");
            out.append("Apres etude attentive de votre dossier au regard des criteres du poste, ");
            out.append("nous ne pouvons malheureusement pas donner une suite favorable a ce stade.\n\n");
            out.append("Nous vous souhaitons pleine reussite pour la suite de votre parcours.\n\nCordialement,\nL'equipe recrutement");
        } else if (lower.contains("entretien") || lower.contains("grille") || lower.contains("questions")) {
            out.append("Grille d'entretien proposee :\n");
            out.append("1. Presentez un resultat concret lie au poste.\n");
            out.append("2. Donnez un exemple technique sous contrainte de delai.\n");
            out.append("3. STAR : Situation / Tache / Action / Resultat.\n");
            out.append("4. Collaboration : desaccord avec un metier — comment l'avez-vous gere ?\n");
            out.append("5. Questions du candidat pour clarifier le succes a 90 jours.\n");
            out.append("\n(Proposition locale — editez librement avant l'entretien.)");
        } else {
            out.append("Analyse de profil (proposition) :\n");
            out.append("- Mettez en avant 3 competences alignees sur l'offre.\n");
            out.append("- Ajoutez un chiffre concret (delai, volume, resultat).\n");
            out.append("- Clarifiez le type de mission recherchee (stage / CDI / PFE).\n");
            out.append("\nAucune donnee d'identite n'a ete utilisee pour cette suggestion.");
        }
        String text = out.toString();
        return new LlmResult(text, "local-fallback", "rules-fr", in.length(), text.length(), true);
    }

    private static String extractAfter(String in, String marker) {
        int i = in.indexOf(marker);
        if (i < 0) return "";
        int start = i + marker.length();
        int end = in.indexOf('\n', start);
        if (end < 0) end = in.length();
        return in.substring(start, end).trim();
    }

    private static String extractBlock(String in, String marker) {
        int i = in.indexOf(marker);
        if (i < 0) return "";
        int start = i + marker.length();
        int end = in.indexOf("\nMode=", start);
        if (end < 0) end = in.length();
        String block = in.substring(start, end).trim();
        for (String stop : List.of("\nGenere ", "\nCorrige ", "\nStructure ", "\nReformule ")) {
            int s = block.indexOf(stop);
            if (s >= 0) block = block.substring(0, s).trim();
        }
        return block;
    }

    private static String jsonStr(String s) {
        if (s == null) s = "";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }
}