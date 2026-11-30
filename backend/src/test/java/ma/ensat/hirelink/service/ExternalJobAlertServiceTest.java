package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.ExternalJobOffer;
import ma.ensat.hirelink.model.JobAlertSubscription;
import ma.ensat.hirelink.repository.JobAlertSubscriptionRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExternalJobAlertServiceTest {

    @Test
    void sendsInAppOnlyForNewOffersMatchingSavedCriteria() {
        JobAlertSubscriptionRepository alerts = mock(JobAlertSubscriptionRepository.class);
        NotificationService notifications = mock(NotificationService.class);
        JobAlertSubscription match = alert(42L, "administrateur", "Rabat", "MA", "CDI", false);
        JobAlertSubscription remoteOnly = alert(43L, "administrateur", "Rabat", "MA", "CDI", true);
        when(alerts.findByActiveTrue()).thenReturn(List.of(match, remoteOnly));

        ExternalJobOffer offer = new ExternalJobOffer();
        offer.setAvailable(true);
        offer.setTitle("Administrateur réseau");
        offer.setCompany("Administration");
        offer.setLocation("Rabat, Maroc");
        offer.setCountryCode("MA");
        offer.setContractLabel("CDI");
        offer.setWorkMode("ONSITE");
        offer.setDescription("Concours et offre d'emploi");

        new ExternalJobAlertService(alerts, notifications).notifyNewOffers(List.of(offer));

        verify(notifications).push(eq("/app/candidate.html?scope=external"), eq(42L),
                eq("Nouvelle offre pour votre alerte"),
                eq("Administrateur réseau — Administration correspond à « administrateur »."), eq("JOB_ALERT"));
        verify(notifications, never()).push(eq("/app/candidate.html?scope=external"), eq(43L),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString());
    }

    private static JobAlertSubscription alert(Long userId, String keywords, String location, String country,
                                               String contract, boolean remoteOnly) {
        JobAlertSubscription alert = new JobAlertSubscription();
        alert.setUserId(userId);
        alert.setKeywords(keywords);
        alert.setLocation(location);
        alert.setCountryCode(country);
        alert.setContractType(contract);
        alert.setRemoteOnly(remoteOnly);
        return alert;
    }
}
