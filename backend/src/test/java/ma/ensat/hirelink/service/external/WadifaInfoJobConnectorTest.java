package ma.ensat.hirelink.service.external;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ma.ensat.hirelink.service.ParsedExternalJob;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WadifaInfoJobConnectorTest {

    @Test
    void parsesOpenConcoursFieldsAndOfficialApplicationNotice() throws Exception {
        JsonNode items = new ObjectMapper().readTree("""
                [{
                  "id": 177689,
                  "grade": "Technicien de 3ème grade",
                  "employer": "Province Taza - TAZA",
                  "published": "2026-11-25",
                  "deadline": "2026-12-25",
                  "url": "https://www.wadifa-info.com/fr/177689/Province-Taza-concours",
                  "official_notice": "https://www.emploi-public.ma/fr/concours/details/3f6d3934-2b54-4ccb-934e-67ec66e7f762"
                }]
                """);
        WadifaInfoJobConnector connector = new WadifaInfoJobConnector(
                true, "https://www.wadifa-info.com/api/v1/concours", 200);

        List<ParsedExternalJob> parsed = connector.parse(items);

        assertEquals(1, parsed.size());
        ParsedExternalJob job = parsed.get(0);
        assertEquals("177689", job.externalId());
        assertEquals("Technicien de 3ème grade", job.title());
        assertEquals("Province Taza - TAZA", job.company());
        assertEquals("https://www.wadifa-info.com/fr/177689/Province-Taza-concours", job.originUrl());
        assertEquals("https://www.emploi-public.ma/fr/concours/details/3f6d3934-2b54-4ccb-934e-67ec66e7f762",
                job.applyUrl());
        assertEquals(Instant.parse("2026-11-25T00:00:00Z"), job.publishedAt());
        assertEquals(LocalDate.parse("2026-12-25"), job.applicationDeadline());
        assertEquals("PUBLIC_COMPETITION", job.opportunityType());
        assertEquals("MOROCCO", job.geographyScope());
    }

    @Test
    void ignoresItemsWithoutAnOriginalAnnouncementUrl() throws Exception {
        JsonNode items = new ObjectMapper().readTree("""
                [{"id": 1, "grade": "Technicien", "employer": "Province"}]
                """);
        WadifaInfoJobConnector connector = new WadifaInfoJobConnector(
                true, "https://www.wadifa-info.com/api/v1/concours", 200);

        assertEquals(List.of(), connector.parse(items));
    }
}
