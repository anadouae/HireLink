package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.ExternalJobOffer;
import ma.ensat.hirelink.model.JobAlertSubscription;
import ma.ensat.hirelink.repository.JobAlertSubscriptionRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ExternalJobAlertService {

    private final JobAlertSubscriptionRepository alerts;
    private final NotificationService notifications;

    public ExternalJobAlertService(JobAlertSubscriptionRepository alerts, NotificationService notifications) {
        this.alerts = alerts;
        this.notifications = notifications;
    }

    public void notifyNewOffers(List<ExternalJobOffer> offersToNotify) {
        List<JobAlertSubscription> activeAlerts = alerts.findByActiveTrue();
        for (ExternalJobOffer offer : offersToNotify) {
            if (offer == null || !offer.isAvailable() || offer.isQuarantined()) continue;
            for (JobAlertSubscription alert : activeAlerts) {
                if (matches(alert, offer)) {
                    String criterion = alert.getKeywords() != null && !alert.getKeywords().isBlank()
                            ? alert.getKeywords() : alert.getLocation();
                    String body = offer.getTitle() + " — " + offer.getCompany()
                            + " correspond à « " + (criterion == null ? "vos critères" : criterion) + " ».";
                    if (body.length() > 500) body = body.substring(0, 500);
                    notifications.push("/app/candidate.html?scope=external", alert.getUserId(),
                            "Nouvelle offre pour votre alerte",
                            body,
                            "JOB_ALERT");
                }
            }
        }
    }

    private static boolean matches(JobAlertSubscription alert, ExternalJobOffer offer) {
        boolean remote = "REMOTE".equalsIgnoreCase(offer.getWorkMode())
                || "REMOTE".equalsIgnoreCase(offer.getGeographyScope());
        if (alert.isRemoteOnly() && !remote) return false;
        if (alert.getCountryCode() != null && !alert.getCountryCode().isBlank()
                && !alert.getCountryCode().equalsIgnoreCase(value(offer.getCountryCode()))) return false;
        if (alert.getLocation() != null && !alert.getLocation().isBlank()
                && !TextMatcher.fold(value(offer.getLocation())).contains(TextMatcher.fold(alert.getLocation()))) {
            return false;
        }
        if (alert.getContractType() != null && !alert.getContractType().isBlank()
                && !TextMatcher.fold(value(offer.getContractLabel())).equals(TextMatcher.fold(alert.getContractType()))) {
            return false;
        }
        if (alert.getKeywords() == null || alert.getKeywords().isBlank()) return true;
        String searchable = TextMatcher.fold(String.join(" ",
                value(offer.getTitle()), value(offer.getCompany()), value(offer.getDescription()), value(offer.getSkills())));
        return searchable.contains(TextMatcher.fold(alert.getKeywords()));
    }

    private static String value(String text) {
        return text == null ? "" : text;
    }
}
