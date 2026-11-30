package ma.ensat.hirelink.service.external;

import com.sun.net.httpserver.HttpServer;
import ma.ensat.hirelink.service.ParsedExternalJob;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/** Reprise de la pagination après une limite de requêtes (429), sans relire les premières pages. */
class HimalayasResumeTest {

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    private static String page(int n) {
        return """
                {"totalCount":60,"limit":20,"jobs":[{"title":"Job %d","companyName":"Acme %d",
                 "locationRestrictions":[],"guid":"https://himalayas.app/companies/acme/jobs/job-%d",
                 "applicationLink":"https://himalayas.app/companies/acme/jobs/job-%d?utm_source=api"}]}
                """.formatted(n, n, n, n);
    }

    @Test
    void interruptedRead_resumesAtTheFailedPage() throws Exception {
        List<String> requested = Collections.synchronizedList(new ArrayList<>());
        AtomicBoolean limitOnPage2 = new AtomicBoolean(true);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/search", ex -> {
            String q = ex.getRequestURI().getQuery();
            int p = Integer.parseInt(q.replaceAll(".*page=(\\d+).*", "$1"));
            requested.add("p" + p);
            byte[] body;
            int code = 200;
            if (p == 2 && limitOnPage2.getAndSet(false)) {
                code = 429;
                body = "{}".getBytes(StandardCharsets.UTF_8);
            } else {
                body = page(p).getBytes(StandardCharsets.UTF_8);
            }
            ex.sendResponseHeaders(code, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        HimalayasJobConnector c = new HimalayasJobConnector(true, base + "/search", base + "/browse", "MA", 10, 0, 0, "");

        List<ParsedExternalJob> first = c.fetchNormalized();
        assertEquals(1, first.size());
        assertFalse(c.lastFetchComplete());
        assertTrue(c.resumePending());

        requested.clear();
        List<ParsedExternalJob> second = c.fetchNormalized();
        assertEquals(List.of("p2", "p3"), requested);
        assertEquals(2, second.size());
        assertTrue(c.lastFetchComplete());
        assertFalse(c.resumePending());
    }
}
