package ma.ensat.hirelink.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import ma.ensat.hirelink.dto.ApiDtos;
import ma.ensat.hirelink.model.Application;
import ma.ensat.hirelink.model.ApplicationQuestionAnswer;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.OfferApplicationQuestion;
import ma.ensat.hirelink.repository.ApplicationQuestionAnswerRepository;
import ma.ensat.hirelink.repository.OfferApplicationQuestionRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Questions de candidature propres à une offre (pas les étapes du pipeline)
 * et réponses figées au moment de postuler.
 */
@Service
public class OfferApplicationQuestionService {

    public static final int MAX_QUESTIONS = 15;
    public static final int MAX_CHOICES = 10;
    public static final int MAX_QUESTION_LEN = 200;
    public static final int MAX_CHOICE_LEN = 120;

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {};

    private final OfferApplicationQuestionRepository questions;
    private final ApplicationQuestionAnswerRepository answers;
    private final ObjectMapper json;

    public OfferApplicationQuestionService(
            OfferApplicationQuestionRepository questions,
            ApplicationQuestionAnswerRepository answers,
            ObjectMapper json
    ) {
        this.questions = questions;
        this.answers = answers;
        this.json = json;
    }

    public List<NormalizedQuestion> validateDraft(List<ApiDtos.ApplicationQuestionDraft> raw) {
        if (raw == null || raw.isEmpty()) return List.of();
        if (raw.size() > MAX_QUESTIONS) {
            throw bad("Vous pouvez ajouter au plus " + MAX_QUESTIONS + " questions.");
        }
        List<NormalizedQuestion> out = new ArrayList<>();
        List<String> seenQuestions = new ArrayList<>();
        for (ApiDtos.ApplicationQuestionDraft d : raw) {
            if (d == null) throw bad("Donnez un libellé à cette question.");
            String q = d.question() == null ? "" : d.question().trim();
            if (q.isEmpty()) throw bad("Donnez un libellé à cette question.");
            if (q.length() > MAX_QUESTION_LEN) {
                throw bad("Le libellé d'une question ne peut pas dépasser " + MAX_QUESTION_LEN + " caractères.");
            }
            String qKey = q.toLowerCase(Locale.ROOT);
            if (seenQuestions.contains(qKey)) {
                throw conflict("Une question « " + q + " » existe déjà.");
            }
            seenQuestions.add(qKey);
            if (d.choices() == null) throw bad("Indiquez au moins deux choix.");
            List<String> choices = new ArrayList<>();
            List<String> seenChoices = new ArrayList<>();
            for (String cRaw : d.choices()) {
                String c = cRaw == null ? "" : cRaw.trim();
                if (c.isEmpty()) throw bad("Chaque choix doit avoir un libellé.");
                if (c.length() > MAX_CHOICE_LEN) {
                    throw bad("Un choix ne peut pas dépasser " + MAX_CHOICE_LEN + " caractères.");
                }
                String cKey = c.toLowerCase(Locale.ROOT);
                if (seenChoices.contains(cKey)) {
                    throw conflict("Le choix « " + c + " » est en double.");
                }
                seenChoices.add(cKey);
                choices.add(c);
            }
            if (choices.size() < 2) throw bad("Indiquez au moins deux choix.");
            if (choices.size() > MAX_CHOICES) {
                throw bad("Une question peut avoir au plus " + MAX_CHOICES + " choix.");
            }
            out.add(new NormalizedQuestion(q, choices));
        }
        return out;
    }

    /**
     * Enregistre ou remplace les questions d'une offre non publiée.
     * {@code null} = ne rien changer. Liste vide = retirer toutes les questions (brouillon seulement).
     * Offre publiée : refuse tout changement, accepte un payload identique.
     */
    @Transactional
    public void saveForOffer(JobOffer offer, List<ApiDtos.ApplicationQuestionDraft> raw, boolean wasPublished) {
        if (raw == null) return;
        List<NormalizedQuestion> draft = validateDraft(raw);
        if (wasPublished) {
            if (!sameAsStored(offer.getId(), draft)) {
                throw conflict("Les questions au candidat ne peuvent plus être modifiées une fois l'offre publiée.");
            }
            return;
        }
        replace(offer, draft);
    }

    @Transactional
    public void copyTo(JobOffer source, JobOffer target) {
        if (source == null || target == null || source.getId() == null) return;
        replace(target, storedNormalized(source.getId()));
    }

    public List<ApiDtos.ApplicationQuestionView> listViews(Long offerId) {
        if (offerId == null) return List.of();
        return questions.findByJobOfferIdAndActiveTrueOrderByPositionIndexAsc(offerId).stream()
                .map(this::toView)
                .toList();
    }

    public Map<Long, List<ApiDtos.ApplicationQuestionView>> listViewsByOfferIds(Collection<Long> offerIds) {
        Map<Long, List<ApiDtos.ApplicationQuestionView>> map = new LinkedHashMap<>();
        if (offerIds == null || offerIds.isEmpty()) return map;
        for (Long id : offerIds) {
            if (id != null) map.put(id, new ArrayList<>());
        }
        List<OfferApplicationQuestion> rows = questions.findByJobOfferIdInAndActiveTrue(map.keySet());
        rows.sort(java.util.Comparator.comparing((OfferApplicationQuestion q) -> q.getJobOffer().getId()).thenComparingInt(OfferApplicationQuestion::getPositionIndex));
        for (OfferApplicationQuestion q : rows) {
            map.get(q.getJobOffer().getId()).add(toView(q));
        }
        return map;
    }

    public List<ApiDtos.ApplicationQuestionAnswerView> listAnswers(Long applicationId) {
        if (applicationId == null) return List.of();
        return answers.findByApplicationIdOrderByIdAsc(applicationId).stream()
                .map(this::toAnswerView)
                .toList();
    }

    public Map<Long, List<ApiDtos.ApplicationQuestionAnswerView>> listAnswersByApplicationIds(Collection<Long> applicationIds) {
        Map<Long, List<ApiDtos.ApplicationQuestionAnswerView>> map = new LinkedHashMap<>();
        if (applicationIds == null || applicationIds.isEmpty()) return map;
        for (Long id : applicationIds) {
            if (id != null) map.put(id, new ArrayList<>());
        }
        for (ApplicationQuestionAnswer a : answers.findByApplicationIdInOrderByApplicationIdAscIdAsc(map.keySet())) {
            map.get(a.getApplication().getId()).add(toAnswerView(a));
        }
        return map;
    }

    /** Valide et enregistre les réponses. Sans question sur l'offre, ignore le payload (candidatures existantes inchangées). */
    @Transactional
    public void saveAnswers(Application app, JobOffer offer, List<ApiDtos.ApplicationQuestionAnswerDraft> raw) {
        List<OfferApplicationQuestion> offered = questions.findByJobOfferIdAndActiveTrueOrderByPositionIndexAsc(offer.getId());
        if (offered.isEmpty()) return;
        answers.deleteByApplicationId(app.getId());
        Map<Long, OfferApplicationQuestion> byId = new LinkedHashMap<>();
        for (OfferApplicationQuestion q : offered) byId.put(q.getId(), q);

        List<ApiDtos.ApplicationQuestionAnswerDraft> given = raw == null ? List.of() : raw;
        Map<Long, String> chosen = new LinkedHashMap<>();
        for (ApiDtos.ApplicationQuestionAnswerDraft d : given) {
            if (d == null || d.questionId() == null) {
                throw bad("Répondez à toutes les questions de cette offre.");
            }
            OfferApplicationQuestion q = byId.get(d.questionId());
            if (q == null) {
                throw bad("Cette question n'appartient pas à cette offre.");
            }
            String official = matchChoice(q, d.choice());
            if (official == null) {
                throw bad("Le choix indiqué pour « " + q.getQuestion() + " » n'est pas proposé.");
            }
            chosen.put(q.getId(), official);
        }
        for (OfferApplicationQuestion q : offered) {
            if (!chosen.containsKey(q.getId())) {
                throw bad("Répondez à la question « " + q.getQuestion() + " ».");
            }
        }
        for (OfferApplicationQuestion q : offered) {
            ApplicationQuestionAnswer row = new ApplicationQuestionAnswer();
            row.setApplication(app);
            row.setQuestion(q);
            row.setQuestionText(q.getQuestion());
            row.setChoiceText(chosen.get(q.getId()));
            answers.save(row);
        }
    }

    private void replace(JobOffer offer, List<NormalizedQuestion> draft) {
        questions.deleteByJobOfferId(offer.getId());
        int i = 0;
        for (NormalizedQuestion n : draft) {
            OfferApplicationQuestion row = new OfferApplicationQuestion();
            row.setJobOffer(offer);
            row.setQuestion(n.question());
            row.setPositionIndex(i++);
            row.setChoicesJson(writeChoices(n.choices()));
            row.setActive(true);
            questions.save(row);
        }
    }

    private boolean sameAsStored(Long offerId, List<NormalizedQuestion> draft) {
        return storedNormalized(offerId).equals(draft);
    }

    private List<NormalizedQuestion> storedNormalized(Long offerId) {
        List<NormalizedQuestion> stored = new ArrayList<>();
        for (OfferApplicationQuestion q : questions.findByJobOfferIdAndActiveTrueOrderByPositionIndexAsc(offerId)) {
            stored.add(new NormalizedQuestion(q.getQuestion(), parseChoices(q.getChoicesJson())));
        }
        return stored;
    }

    private String matchChoice(OfferApplicationQuestion q, String raw) {
        String want = raw == null ? "" : raw.trim();
        if (want.isEmpty()) return null;
        String key = want.toLowerCase(Locale.ROOT);
        for (String c : parseChoices(q.getChoicesJson())) {
            if (c.equalsIgnoreCase(want) || c.toLowerCase(Locale.ROOT).equals(key)) return c;
        }
        return null;
    }

    private ApiDtos.ApplicationQuestionView toView(OfferApplicationQuestion q) {
        return new ApiDtos.ApplicationQuestionView(q.getId(), q.getQuestion(), q.getPositionIndex(), parseChoices(q.getChoicesJson()));
    }

    private ApiDtos.ApplicationQuestionAnswerView toAnswerView(ApplicationQuestionAnswer a) {
        Long qid = a.getQuestion() == null ? null : a.getQuestion().getId();
        return new ApiDtos.ApplicationQuestionAnswerView(qid, a.getQuestionText(), a.getChoiceText());
    }

    private List<String> parseChoices(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try {
            List<String> list = json.readValue(raw, STRING_LIST);
            return list == null ? List.of() : List.copyOf(list);
        } catch (Exception e) {
            return List.of();
        }
    }

    private String writeChoices(List<String> choices) {
        try {
            return json.writeValueAsString(choices);
        } catch (Exception e) {
            throw new IllegalStateException("Impossible d'enregistrer les choix de la question", e);
        }
    }

    private static ResponseStatusException bad(String msg) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
    }

    private static ResponseStatusException conflict(String msg) {
        return new ResponseStatusException(HttpStatus.CONFLICT, msg);
    }

    public record NormalizedQuestion(String question, List<String> choices) {
        public NormalizedQuestion {
            question = question == null ? "" : question;
            choices = choices == null ? List.of() : List.copyOf(choices);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof NormalizedQuestion other)) return false;
            return question.equals(other.question) && choices.equals(other.choices);
        }

        @Override
        public int hashCode() {
            return Objects.hash(question, choices);
        }
    }
}
