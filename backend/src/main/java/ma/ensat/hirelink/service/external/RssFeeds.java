package ma.ensat.hirelink.service.external;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Lecture RSS 2.0 sécurisée (DTD et entités externes interdites). */
final class RssFeeds {

    record Item(String title, String link, String guid, Instant pubDate, List<String> categories) {}

    private RssFeeds() {}

    static List<Item> items(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setFeature("http://xml.org/sax/features/external-general-entities", false);
        f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        f.setExpandEntityReferences(false);
        f.setNamespaceAware(false);
        DocumentBuilder b = f.newDocumentBuilder();
        Document doc = b.parse(new ByteArrayInputStream(xml.trim().getBytes(StandardCharsets.UTF_8)));
        NodeList nodes = doc.getElementsByTagName("item");
        List<Item> out = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            Element e = (Element) nodes.item(i);
            List<String> cats = new ArrayList<>();
            NodeList c = e.getElementsByTagName("category");
            for (int j = 0; j < c.getLength(); j++) {
                String t = c.item(j).getTextContent();
                if (t != null && !t.isBlank()) cats.add(t.trim());
            }
            out.add(new Item(child(e, "title"), child(e, "link"), child(e, "guid"), date(child(e, "pubDate")), cats));
        }
        return out;
    }

    private static String child(Element e, String name) {
        NodeList l = e.getElementsByTagName(name);
        if (l.getLength() == 0) return null;
        Node n = l.item(0);
        String t = n.getTextContent();
        return t == null || t.isBlank() ? null : t.trim().replaceAll("\\s+", " ");
    }

    private static Instant date(String raw) {
        if (raw == null) return null;
        try {
            return ZonedDateTime.parse(raw.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
