package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;

@Entity
@Table(name = "application_question_answers", indexes = {
        @Index(name = "idx_aqa_app", columnList = "application_id"),
        @Index(name = "idx_aqa_question", columnList = "question_id")
})
public class ApplicationQuestionAnswer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "application_id", nullable = false)
    private Application application;

    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.SET_NULL)
    @JoinColumn(name = "question_id")
    private OfferApplicationQuestion question;

    @Column(name = "question_text", nullable = false, length = 200)
    private String questionText;

    @Column(name = "choice_text", nullable = false, length = 200)
    private String choiceText;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public Application getApplication() { return application; }
    public void setApplication(Application application) { this.application = application; }
    public OfferApplicationQuestion getQuestion() { return question; }
    public void setQuestion(OfferApplicationQuestion question) { this.question = question; }
    public String getQuestionText() { return questionText; }
    public void setQuestionText(String questionText) { this.questionText = questionText; }
    public String getChoiceText() { return choiceText; }
    public void setChoiceText(String choiceText) { this.choiceText = choiceText; }
    public Instant getCreatedAt() { return createdAt; }
}
