package ma.ensat.hirelink.service.external;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ma.ensat.hirelink.service.ParsedExternalJob;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HimalayasJobConnectorTest {

    private final ObjectMapper json = new ObjectMapper();
    private final HimalayasJobConnector connector = new HimalayasJobConnector(
            false, "https://himalayas.app/jobs/api/search", "https://himalayas.app/jobs/api", "MA", 1, 0, 0, "");

    private JsonNode job(String restrictions, String period) throws Exception {
        return json.readTree("""
                {"title":"Backend Engineer","companyName":"Acme","employmentType":"Full Time",
                 "minSalary":60000,"maxSalary":80000,"currency":"USD","salaryPeriod":"%s",
                 "locationRestrictions":%s,"timezoneRestrictions":[1,2],"categories":["Software-Engineering"],
                 "excerpt":"<p>Build APIs</p>","pubDate":1795631195,"expiryDate":1798220468,
                 "guid":"https://himalayas.app/companies/acme/jobs/backend-engineer",
                 "applicationLink":"https://himalayas.app/companies/acme/jobs/backend-engineer?utm_source=api"}
                """.formatted(period, restrictions));
    }

    @Test
    void worldwideJob_isOpenToMorocco_withHimalayasLinks() throws Exception {
        ParsedExternalJob j = connector.toJob(job("[]", "annual"), "MA");
        assertNotNull(j);
        assertEquals("/companies/acme/jobs/backend-engineer", j.externalId());
        assertEquals("https://himalayas.app/companies/acme/jobs/backend-engineer", j.originUrl());
        assertTrue(j.applyUrl().contains("utm_source=api"), "applicationLink inchangé");
        assertEquals("MA", j.countryCode());
        assertEquals("CONFIRMED", j.remoteEligibility());
        assertEquals("REMOTE", j.workMode());
        assertNotNull(j.applicationDeadline());
        assertTrue(j.description().contains("par an"));
        assertTrue(j.description().contains("Himalayas"));
        assertTrue(j.location().contains("UTC+1"));
    }

    @Test
    void usOnlyJob_isNeverPresentedAsOpenToMorocco() throws Exception {
        ParsedExternalJob j = connector.toJob(job("[\"United States\"]", "hourly"), null);
        assertEquals("US", j.countryCode());
        assertEquals("RESTRICTED", j.remoteEligibility());
        assertTrue(j.location().contains("réservé à : United States"));
        assertTrue(j.description().contains("Non ouvert aux candidats basés au Maroc"));
        assertTrue(j.description().contains("par heure"));
    }

    @Test
    void listIncludingMorocco_isConfirmed() throws Exception {
        ParsedExternalJob j = connector.toJob(job("[\"Egypt\",\"Morocco\",\"Tunisia\"]", "monthly"), "MA");
        assertEquals("MA", j.countryCode());
        assertEquals("CONFIRMED", j.remoteEligibility());
        assertTrue(j.description().contains("par mois"));
    }

    @Test
    void multiCountryWithoutMorocco_hasNoCountryAndIsRestricted() throws Exception {
        ParsedExternalJob j = connector.toJob(job("[\"France\",\"Germany\"]", "weird"), null);
        assertNull(j.countryCode());
        assertEquals("RESTRICTED", j.remoteEligibility());
        assertTrue(j.description().contains("période non précisée"));
    }

    @Test
    void nonHimalayasLinks_areRejected() throws Exception {
        JsonNode n = json.readTree("""
                {"title":"X","companyName":"Y","guid":"https://evil.example/jobs/1","applicationLink":"https://evil.example/a"}
                """);
        assertNull(connector.toJob(n, "MA"));
    }

    @Test
    void disabledConnector_sendsNoRequest() {
        assertThrows(IllegalStateException.class, connector::fetchNormalized);
    }
}
