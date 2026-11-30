package ma.ensat.hirelink.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(70)
@ConditionalOnProperty(name = "hirelink.catalog.refresh-internal-morocco-geography-on-startup", havingValue = "true")
public class CatalogInternalGeographyRefresh implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CatalogInternalGeographyRefresh.class);
    private final CatalogListingIndexer indexer;

    public CatalogInternalGeographyRefresh(CatalogListingIndexer indexer) {
        this.indexer = indexer;
    }

    @Override
    public void run(ApplicationArguments args) {
        int refreshed = indexer.refreshInternalMoroccoGeography();
        log.info("Projection catalogue : geographie marocaine actualisee pour {} offres internes.", refreshed);
    }
}
