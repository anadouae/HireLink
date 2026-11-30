package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.CatalogListing;
import ma.ensat.hirelink.model.ExternalJobOffer;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.WorkMode;
import ma.ensat.hirelink.repository.CatalogListingRepository;
import ma.ensat.hirelink.repository.ExternalJobOfferRepository;
import ma.ensat.hirelink.repository.JobOfferRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.*;

class CatalogListingIndexerTest {

    @Test
    void refreshInternalMoroccoGeographyReprojectsKnownOnsiteCity() {
        CatalogListingRepository listings = mock(CatalogListingRepository.class);
        JobOfferRepository jobOffers = mock(JobOfferRepository.class);
        JobOffer offer = new JobOffer();
        offer.setId(42L);
        offer.setTitle("Ingénieur procédés");
        offer.setDescription("Offre en présentiel.");
        offer.setLocation("Casablanca · Sur site");
        offer.setWorkMode(WorkMode.ONSITE);
        offer.setPublished(true);
        when(jobOffers.findAll()).thenReturn(List.of(offer));
        when(listings.findByOriginAndRefId(CatalogListing.ORIGIN_INTERNAL, 42L)).thenReturn(Optional.empty());

        CatalogListingIndexer indexer = new CatalogListingIndexer(
                listings, jobOffers, mock(ExternalJobOfferRepository.class),
                new PlaceCatalogService(new TextMatcher()), new ExternalOfferListability("SAMPLE_EXCLUDED"));

        assertEquals(1, indexer.refreshInternalMoroccoGeography());

        ArgumentCaptor<CatalogListing> saved = ArgumentCaptor.forClass(CatalogListing.class);
        verify(listings).save(saved.capture());
        assertEquals("Casablanca", saved.getValue().getCity());
        assertEquals("MA", saved.getValue().getCountryCode());
        assertEquals("MOROCCO", saved.getValue().getGeographyScope());
    }

    @Test
    void countryOnlyLocationDoesNotBecomeACity() {
        CatalogListingRepository listings = mock(CatalogListingRepository.class);
        ExternalJobOfferRepository externalOffers = mock(ExternalJobOfferRepository.class);
        ExternalJobOffer offer = new ExternalJobOffer();
        offer.setSource("WADIFA_INFO");
        offer.setExternalId("competition-1");
        offer.setTitle("Concours national");
        offer.setCompany("Administration");
        offer.setLocation("Maroc");
        offer.setCountryCode("MA");
        offer.setOriginUrl("https://www.wadifa-info.com/fr/competition-1");
        when(externalOffers.findAll()).thenReturn(List.of(offer));
        when(listings.findByDedupeKey(anyString())).thenReturn(Optional.empty());

        CatalogListingIndexer indexer = new CatalogListingIndexer(
                listings, mock(JobOfferRepository.class), externalOffers,
                new PlaceCatalogService(new TextMatcher()), new ExternalOfferListability("SAMPLE_EXCLUDED"));
        ReflectionTestUtils.setField(indexer, "includeImported", true);
        indexer.rebuild();

        ArgumentCaptor<CatalogListing> saved = ArgumentCaptor.forClass(CatalogListing.class);
        verify(listings).save(saved.capture());
        assertNull(saved.getValue().getCity());
        assertEquals("MA", saved.getValue().getCountryCode());
    }
}
