package ma.ensat.hirelink.service.external;

import ma.ensat.hirelink.service.ParsedExternalJob;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ListingOnlyFeedConnectorTest {

    @Test
    void jawbRss_keepsOnlyTitleEmployerCityDateAndLink() throws Exception {
        String rss = """
                <?xml version="1.0" encoding="UTF-8"?>
                <rss version="2.0"><channel><title>Jawb</title>
                <item><title>Technicien Topographe CDI — Marrakech - BENHMIDA TOPO</title>
                <link>https://jawb.ma/offres/technicien-topographe-4dbbc79e</link>
                <guid>https://jawb.ma/offres/technicien-topographe-4dbbc79e</guid>
                <pubDate>Sat, 28 Nov 2026 18:23:23 GMT</pubDate>
                <description>Texte complet qui ne doit pas être copié.</description>
                <category>Ingénierie</category><category>Marrakech</category><category>CDI</category></item>
                </channel></rss>""";
        JawbFeedConnector c = new JawbFeedConnector(false, "https://jawb.ma/rss.xml");
        List<ParsedExternalJob> jobs = c.parse(rss);
        assertEquals(1, jobs.size());
        ParsedExternalJob j = jobs.get(0);
        assertEquals("Technicien Topographe CDI", j.title());
        assertEquals("BENHMIDA TOPO", j.company());
        assertEquals("Marrakech, Maroc", j.location());
        assertNotNull(j.publishedAt());
        assertFalse(j.description().contains("Texte complet"));
        assertFalse(c.providerEnabled());
        assertThrows(IllegalStateException.class, c::fetchNormalized);
    }

    @Test
    void rssWithDoctype_isRefused() {
        JawbFeedConnector c = new JawbFeedConnector(false, "https://jawb.ma/rss.xml");
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE r [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><rss><channel><item><title>&x;</title></item></channel></rss>";
        assertThrows(Exception.class, () -> c.parse(xxe));
    }

    @Test
    void teletravailFeed_mapsMoroccoEligibility() throws Exception {
        String feed = """
                {"items":[
                 {"id":"a1","url":"https://teletravail.ma/emploi/dev-a1","title":"Dev","date_published":"2026-11-28T12:22:38.11+00:00",
                  "authors":[{"name":"GitLab"}],"_teletravail":{"morocco_eligibility":"morocco_accepted","location":"Worldwide"}},
                 {"id":"b2","url":"https://teletravail.ma/emploi/ops-b2","title":"Ops","date_published":"2026-11-28T14:45:38+00:00",
                  "authors":[{"name":"Acme"}],"_teletravail":{"morocco_eligibility":"to_verify","location":"Singapore"}}]}""";
        List<ParsedExternalJob> jobs = new TeletravailMaFeedConnector(false, "x").parse(feed);
        assertEquals("MA", jobs.get(0).countryCode());
        assertEquals("CONFIRMED", jobs.get(0).remoteEligibility());
        assertNull(jobs.get(1).countryCode());
        assertEquals("UNKNOWN", jobs.get(1).remoteEligibility());
    }

    @Test
    void alwadifaRss_detectsPublicCompetitions() throws Exception {
        String rss = """
                <?xml version="1.0" encoding="UTF-8"?><rss version="2.0"><channel>
                <item><title><![CDATA[ جماعة ميسور: مباريات توظيف 7 تقنيين ]]></title>
                <link>https://alwadifa-maroc.com/offre/show/id/23913</link>
                <pubDate>Sun, 29 Nov 2026 02:33:51 +0100</pubDate></item></channel></rss>""";
        List<ParsedExternalJob> jobs = new AlwadifaFeedConnector(false, "x").parse(rss);
        assertEquals("جماعة ميسور", jobs.get(0).company());
        assertEquals("PUBLIC_COMPETITION", jobs.get(0).opportunityType());
    }
}
