package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.ExternalJobOffer;
import ma.ensat.hirelink.repository.ExternalJobOfferRepository;
import ma.ensat.hirelink.repository.ExternalSyncRunRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Verrouille par source : meme source = skip, sources differentes = parallele.
 */
@ExtendWith(MockitoExtension.class)
class ExternalJobImportConcurrencyTest {

    @Mock ExternalJobOfferRepository offers;
    @Mock ExternalSyncRunRepository runs;
    @Mock UrlQualityService urlQuality;
    @Mock CatalogListingIndexer catalogIndexer;
    @Mock ExternalJobAlertService jobAlerts;

    private ExternalJobImportService imports;
    private final List<ExternalJobOffer> store = new ArrayList<>();

    @BeforeEach
    void setUp() {
        imports = new ExternalJobImportService(offers, runs, urlQuality, catalogIndexer, jobAlerts, false, 180);
        lenient().when(offers.findBySource(anyString())).thenAnswer(inv ->
                store.stream().filter(o -> inv.getArgument(0).equals(o.getSource())).toList());
        lenient().when(offers.save(any(ExternalJobOffer.class))).thenAnswer(inv -> {
            ExternalJobOffer row = inv.getArgument(0);
            if (row.getId() == null) {
                try {
                    var idField = ExternalJobOffer.class.getDeclaredField("id");
                    idField.setAccessible(true);
                    idField.set(row, (long) (store.size() + 1));
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
                store.add(row);
            }
            return row;
        });
        lenient().when(runs.save(any())).thenAnswer(inv -> inv.getArgument(0));
        UrlQualityService.Assessment deep = new UrlQualityService.Assessment(UrlQuality.DEEP, "ok");
        lenient().when(urlQuality.classifyOrigin(anyString())).thenReturn(deep);
        lenient().when(urlQuality.classifyApply(anyString())).thenReturn(deep);
    }

    @Test
    void memeSourceEnCoursEstRefusee() throws Exception {
        ReentrantLock lock = imports.lockForSource("REMOTE_OK");
        assertTrue(lock.tryLock());
        ExternalJobImportService.SyncReport refused;
        try {
            ExecutorService one = Executors.newSingleThreadExecutor();
            Future<ExternalJobImportService.SyncReport> pending = one.submit(() ->
                    imports.importSnapshot("REMOTE_OK", List.of()));
            refused = pending.get(10, TimeUnit.SECONDS);
            one.shutdownNow();
        } finally {
            lock.unlock();
        }
        assertTrue(refused.keptPrevious());
        assertTrue(refused.message().contains("deja en cours"));
    }

    @Test
    void autreSourcePasBloqueeParVerrouRemoteOk() throws Exception {
        ReentrantLock remoteLock = imports.lockForSource("REMOTE_OK");
        assertTrue(remoteLock.tryLock());
        try {
            ExecutorService one = Executors.newSingleThreadExecutor();
            Future<ExternalJobImportService.SyncReport> pending = one.submit(() ->
                    imports.importSnapshot("TEST_OTHER", List.of(job("m-1", "https://example.com/jobs/m-1"))));
            ExternalJobImportService.SyncReport maroc = pending.get(10, TimeUnit.SECONDS);
            one.shutdownNow();
            assertFalse(maroc.message().contains("deja en cours"));
            assertEquals(1, maroc.created());
            assertEquals(1, store.stream().filter(o -> "TEST_OTHER".equals(o.getSource())).count());
        } finally {
            remoteLock.unlock();
        }
    }

    @Test
    void deuxSourcesSimultaneesCompletentToutesDeux() throws Exception {
        List<ParsedExternalJob> remoteJobs = List.of(job("r-1", "https://remoteok.com/remote-jobs/r-1"));
        List<ParsedExternalJob> marocJobs = List.of(job("m-2", "https://example.com/jobs/m-2"));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Future<ExternalJobImportService.SyncReport> remote = pool.submit(() -> {
            start.await();
            return imports.importSnapshot("REMOTE_OK", remoteJobs);
        });
        Future<ExternalJobImportService.SyncReport> maroc = pool.submit(() -> {
            start.await();
            return imports.importSnapshot("TEST_OTHER", marocJobs);
        });
        start.countDown();
        ExternalJobImportService.SyncReport left = remote.get(15, TimeUnit.SECONDS);
        ExternalJobImportService.SyncReport right = maroc.get(15, TimeUnit.SECONDS);
        pool.shutdownNow();

        assertEquals(1, left.created());
        assertEquals(1, right.created());
        assertFalse(left.message().contains("deja en cours"));
        assertFalse(right.message().contains("deja en cours"));
        assertEquals(2, store.size());
    }

    private static ParsedExternalJob job(String id, String url) {
        return new ParsedExternalJob(
                id, "Title " + id, "Co " + id, url, url,
                "Casablanca", "CDI", "desc", "Java", null, null, null);
    }
}
