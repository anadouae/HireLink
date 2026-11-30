package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.ExternalJobOffer;
import ma.ensat.hirelink.repository.ExternalJobOfferRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ExternalOfferFreshnessJobTest {

    private static ExternalJobOffer offer(String source, Instant lastSeen, LocalDate deadline) {
        ExternalJobOffer o = new ExternalJobOffer();
        o.setSource(source);
        o.setExternalId(source + lastSeen);
        o.setAvailable(true);
        o.setLastSeenAt(lastSeen);
        o.setApplicationDeadline(deadline);
        return o;
    }

    @Test
    void hidesStaleAndExpiredOffers_withoutDeletingThem() {
        Instant now = Instant.parse("2026-12-10T10:00:00Z");
        ExternalJobOffer fresh = offer("GREENHOUSE", now.minus(Duration.ofDays(2)), null);
        ExternalJobOffer stale = offer("LEVER", now.minus(Duration.ofDays(20)), null);
        ExternalJobOffer expired = offer("WADIFA_INFO", now, LocalDate.parse("2026-12-01"));
        ExternalJobOfferRepository repo = mock(ExternalJobOfferRepository.class);
        when(repo.findByAvailableTrueOrderByPublishedAtDesc()).thenReturn(List.of(fresh, stale, expired));
        CatalogListingIndexer indexer = mock(CatalogListingIndexer.class);
        ExternalOfferFreshnessJob job = new ExternalOfferFreshnessJob(repo, indexer,
                mock(PlatformTransactionManager.class), 14, 180);

        assertEquals(2, job.sweep(now));
        assertTrue(fresh.isAvailable());
        assertFalse(stale.isAvailable());
        assertTrue(stale.isQuarantined());
        assertTrue(stale.getQuarantineReason().startsWith("EXPIRED"));
        assertFalse(expired.isAvailable());
        verify(repo, never()).delete(any());
        verify(indexer, times(2)).syncExternal(any());
    }
}
