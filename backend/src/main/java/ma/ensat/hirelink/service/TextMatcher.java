package ma.ensat.hirelink.service;

import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalisation et correspondance floue partagées par toutes les recherches du serveur
 * (compétences, villes, métiers, écoles, profil candidat ↔ offre).
 * Insensible à la casse et aux accents ; tolère les fautes de frappe (distance de Damerau-Levenshtein).
 * Le module frontend {@code search.js} applique la même échelle de scores.
 */
@Service
public class TextMatcher {

    /** Score minimal d'une correspondance « directe » (égalité, préfixe, début de mot ou sous-chaîne). */
    public static final double DIRECT = 0.6;

    /** Marques diacritiques retirées après normalisation NFD. */
    private static final Pattern MARKS = Pattern.compile("\\p{M}");

    /** Tout sauf lettres, chiffres, + et # devient une espace (C++ / C# conservés). */
    private static final Pattern NON_TOKEN = Pattern.compile("[^\\p{L}\\p{N}+#]+");

    /** Minuscules, sans accents, ponctuation remplacée par une espace (seuls + et # sont conservés : C++, C#). */
    public static String fold(String value) {
        if (value == null) return "";
        String s = MARKS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD)).replaceAll("")
                .toLowerCase(Locale.ROOT);
        return NON_TOKEN.matcher(s).replaceAll(" ").trim();
    }

    /** Forme repliée sans espaces : « Node.js », « node js » et « nodejs » deviennent identiques. */
    public static String compact(String value) {
        return fold(value).replace(" ", "");
    }

    /**
     * Texte déjà normalisé ({@link #fold}), forme compacte et mots, pour réutiliser le repli
     * sans le recalculer à chaque token ou synonyme.
     */
    public static final class FoldedText {
        public final String folded;
        public final String compact;
        public final String[] words;
        /**
         * Mots distincts (ordre de première apparition). Les boucles « début de mot » et « faute de frappe »
         * ne dépendent que de l'ensemble des mots : même résultat, sans recalculer les mots répétés
         * (une description longue répète beaucoup de mots, et search_blob contient deux fois le texte).
         */
        final String[] distinctWords;

        private FoldedText(String folded, String compact, String[] words) {
            this.folded = folded;
            this.compact = compact;
            this.words = words;
            this.distinctWords = new java.util.LinkedHashSet<>(java.util.Arrays.asList(words)).toArray(new String[0]);
        }

        /** Mots distincts triés (recherche « début de mot » par dichotomie), calculés à la première utilisation. */
        private String[] sortedWords;
        /** Mots distincts regroupés par longueur (fautes de frappe : seules les longueurs proches comptent). */
        private java.util.Map<Integer, java.util.List<String>> wordsByLength;

        String[] sortedWords() {
            if (sortedWords == null) {
                String[] copy = distinctWords.clone();
                java.util.Arrays.sort(copy);
                sortedWords = copy;
            }
            return sortedWords;
        }

        java.util.Map<Integer, java.util.List<String>> wordsByLength() {
            if (wordsByLength == null) {
                java.util.Map<Integer, java.util.List<String>> m = new java.util.HashMap<>();
                for (String w : distinctWords) m.computeIfAbsent(w.length(), k -> new java.util.ArrayList<>()).add(w);
                wordsByLength = m;
            }
            return wordsByLength;
        }

        /** Vrai si au moins un mot commence par {@code q} (même résultat que le parcours de tous les mots). */
        boolean anyWordStartsWith(String q) {
            String[] sorted = sortedWords();
            int i = java.util.Arrays.binarySearch(sorted, q);
            if (i < 0) i = -i - 1;
            // Les mots qui commencent par q suivent immédiatement q dans l'ordre lexicographique.
            return i < sorted.length && sorted[i].startsWith(q);
        }

        /** Replie le texte brut une fois. */
        public static FoldedText ofRaw(String value) {
            return ofFolded(fold(value));
        }

        /**
         * Construit à partir d'une chaîne déjà obtenue par {@link #fold}.
         * {@code split(" ")} reprend le même découpage que l'ancien algorithme (chaîne vide → un mot vide).
         */
        public static FoldedText ofFolded(String folded) {
            String f = folded == null ? "" : folded;
            return new FoldedText(f, f.replace(" ", ""), f.split(" "));
        }
    }

    /**
     * Score de 0 à 1 de {@code query} par rapport à {@code text} : 1 égalité, ≈ 0,9 préfixe, 0,75 début de mot,
     * 0,6 sous-chaîne, puis 0,2 à 0,5 pour une faute de frappe. 0 si rien ne correspond.
     * Une saisie de plusieurs mots doit retrouver chacun de ses mots dans le texte (ordre libre).
     */
    public double score(String query, String text) {
        return scorePrepared(FoldedText.ofRaw(query), FoldedText.ofRaw(text));
    }

    /**
     * Même valeurs que {@link #score(String, String)} lorsque {@code query} et {@code text}
     * ont déjà été repliés (folded / compact / words).
     */
    public double scorePrepared(FoldedText query, FoldedText text) {
        if (query == null) query = FoldedText.ofFolded("");
        if (text == null) text = FoldedText.ofFolded("");
        double whole = singlePrepared(query.compact, text);
        if (query.words.length < 2) return whole;
        // AND strict : chaque mot significatif doit matcher. Pas de repli silencieux
        // sur un seul token (évite « stage pfe » → n'importe quel « Intern »).
        double sum = 0;
        int counted = 0;
        for (String w : query.words) {
            if (w.isBlank() || w.length() < 2) continue;
            double s = singlePrepared(w.replace(" ", ""), text);
            if (s == 0) {
                // La phrase compacte entière peut encore sauver (« fullstack » vs « full stack »).
                return whole;
            }
            sum += s;
            counted++;
        }
        if (counted == 0) return whole;
        return Math.max(whole, 0.95 * sum / counted);
    }

    private static double singlePrepared(String q, FoldedText text) {
        String t = text.compact;
        if (q.isEmpty() || t.isEmpty()) return 0;
        if (q.equals(t)) return 1;
        if (t.startsWith(q)) return 0.85 + 0.05 * q.length() / t.length();
        if (text.anyWordStartsWith(q)) return 0.75;
        if (q.length() >= 2 && t.contains(q)) return 0.6;
        int tolerance = tolerance(q.length());
        if (tolerance == 0) return 0;
        int best = distance(q, t, tolerance);
        for (int len = q.length() - 1; len <= q.length() + 1 && len <= t.length(); len++) {
            best = Math.min(best, distance(q, t.substring(0, len), tolerance)); // saisie partielle avec faute
        }
        // Seuls les mots de longueur proche peuvent être à moins de « tolerance » fautes (distance() renverrait max+1).
        java.util.Map<Integer, java.util.List<String>> byLength = text.wordsByLength();
        for (int len = q.length() - tolerance; len <= q.length() + tolerance && best > 0; len++) {
            java.util.List<String> sameLength = byLength.get(len);
            if (sameLength == null) continue;
            for (String word : sameLength) {
                best = Math.min(best, distance(q, word, tolerance));
                if (best == 0) break;
            }
        }
        return best <= tolerance ? 0.5 - 0.1 * best : 0;
    }

    /** Vrai si {@code query} correspond directement (sans faute de frappe) à {@code text}. */
    public boolean contains(String query, String text) {
        return score(query, text) >= DIRECT;
    }

    /** Nombre de fautes tolérées selon la longueur de la saisie. */
    static int tolerance(int length) {
        if (length < 4) return 0;
        return length < 6 ? 1 : 2;
    }

    /** Distance de Damerau-Levenshtein (transposition comptée pour 1) ; renvoie max+1 au-delà de {@code max}. */
    static int distance(String a, String b, int max) {
        if (Math.abs(a.length() - b.length()) > max) return max + 1;
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) d[i][0] = i;
        for (int j = 0; j <= b.length(); j++) d[0][j] = j;
        boolean previousRowAbove = false;
        for (int i = 1; i <= a.length(); i++) {
            int rowMin = Integer.MAX_VALUE;
            for (int j = 0; j <= b.length(); j++) {
                if (j > 0) {
                    int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                    d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
                    if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                        d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
                    }
                }
                rowMin = Math.min(rowMin, d[i][j]);
            }
            // Deux lignes consécutives entièrement au-delà de max : toutes les suivantes le restent
            // (chaque case dérive de la ligne précédente +0/+1 ou de l'avant-dernière +1). Résultat identique.
            boolean rowAbove = rowMin > max;
            if (rowAbove && previousRowAbove) return max + 1;
            previousRowAbove = rowAbove;
        }
        return d[a.length()][b.length()];
    }
}
