package ma.ensat.hirelink.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.ensat.hirelink.dto.ApiDtos;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.OfferApplicationQuestion;
import ma.ensat.hirelink.repository.ApplicationQuestionAnswerRepository;
import ma.ensat.hirelink.repository.OfferApplicationQuestionRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class OfferApplicationQuestionServiceTest {

    @Test
    void savesInitialQuestionsForNewOfferPublishedImmediately() {
        OfferApplicationQuestionRepository questions = mock(OfferApplicationQuestionRepository.class);
        OfferApplicationQuestionService service = new OfferApplicationQuestionService(
                questions, mock(ApplicationQuestionAnswerRepository.class), new ObjectMapper());
        JobOffer offer = new JobOffer();
        offer.setId(42L);
        offer.setPublished(true);
        List<ApiDtos.ApplicationQuestionDraft> draft = List.of(
                new ApiDtos.ApplicationQuestionDraft("Avez-vous le permis ?", List.of("Oui", "Non")));

        service.saveForOffer(offer, draft, false);

        verify(questions).deleteByJobOfferId(42L);
        org.mockito.ArgumentCaptor<OfferApplicationQuestion> saved =
                org.mockito.ArgumentCaptor.forClass(OfferApplicationQuestion.class);
        verify(questions).save(saved.capture());
        assertEquals("Avez-vous le permis ?", saved.getValue().getQuestion());
        assertEquals("[\"Oui\",\"Non\"]", saved.getValue().getChoicesJson());
    }
}
