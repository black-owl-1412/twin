package dev.twin.diff;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Turns an XML document into an ordered {@code path -> value} map, e.g.
 * {@code OrgnlPmtInfAndSts[1]/TxInfAndSts[3]/TxSts -> RJCT}. Comparing two flat maps is a few lines of code, where a
 * tree diff would be a library nobody can explain.
 *
 * <ul>
 *   <li>Paths leave out the two outer levels every ISO 20022 file has ({@code Document} and the message element).
 *   <li>List elements are always indexed, 1-based as in XPath, so a path means the same thing whatever the list
 *       length. Any other element that repeats is an error rather than a silent overwrite.
 *   <li>Attributes are {@code path/@name}. Namespaces are ignored: only local names are used.
 *   <li>Ignored paths (generated ids, timestamps) are dropped, matched without their indices.
 * </ul>
 */
public final class Flattener {

    /** Elements that pain.001 and pain.002 define as lists. */
    public static final Set<String> LIST_ELEMENTS =
            Set.of("PmtInf", "CdtTrfTxInf", "OrgnlPmtInfAndSts", "TxInfAndSts", "StsRsnInf");

    /** Values generated per response, which differ between any two runs by design. */
    public static final Set<String> IGNORED_PATHS = Set.of("GrpHdr/MsgId", "GrpHdr/CreDtTm");

    private static final XMLInputFactory FACTORY = XMLInputFactory.newFactory();

    static {
        // Untrusted input: no DTDs, no external entities.
        FACTORY.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        FACTORY.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    }

    private final Set<String> listElements;
    private final Set<String> ignoredPaths;

    public Flattener(Set<String> listElements, Set<String> ignoredPaths) {
        this.listElements = listElements;
        this.ignoredPaths = ignoredPaths;
    }

    public Flattener() {
        this(LIST_ELEMENTS, IGNORED_PATHS);
    }

    public Map<String, String> flatten(byte[] xml) {
        Map<String, String> values = new LinkedHashMap<>();
        List<String> path = new ArrayList<>();
        // For each open element, how many children of each name it has had so far.
        List<Map<String, Integer>> childCounts = new ArrayList<>(List.of(new HashMap<>()));
        StringBuilder text = new StringBuilder();
        try {
            XMLStreamReader reader = FACTORY.createXMLStreamReader(new ByteArrayInputStream(xml));
            while (reader.hasNext()) {
                switch (reader.next()) {
                    case XMLStreamConstants.START_ELEMENT -> {
                        String name = reader.getLocalName();
                        int n = childCounts.getLast().merge(name, 1, Integer::sum);
                        boolean isList = listElements.contains(name);
                        if (!isList && n > 1) {
                            throw new IllegalArgumentException(
                                    "element " + name + " repeats but is not a known list element");
                        }
                        path.add(isList ? name + "[" + n + "]" : name);
                        childCounts.add(new HashMap<>());
                        text.setLength(0);
                        for (int i = 0; i < reader.getAttributeCount(); i++) {
                            put(values, path, "@" + reader.getAttributeLocalName(i), reader.getAttributeValue(i));
                        }
                    }
                    case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> text.append(reader.getText());
                    case XMLStreamConstants.END_ELEMENT -> {
                        // Only leaves have text; a parent's text is the whitespace between its children.
                        put(values, path, null, text.toString().strip());
                        text.setLength(0);
                        path.removeLast();
                        childCounts.removeLast();
                    }
                    default -> {}
                }
            }
        } catch (XMLStreamException e) {
            throw new IllegalArgumentException("not well-formed XML: " + e.getMessage(), e);
        }
        return values;
    }

    private void put(Map<String, String> values, List<String> path, String attribute, String value) {
        if (value.isEmpty() || path.size() <= 2) {
            return;
        }
        String key = String.join("/", path.subList(2, path.size())) + (attribute == null ? "" : "/" + attribute);
        if (!ignoredPaths.contains(Paths.withoutIndices(key))) {
            values.put(key, value);
        }
    }
}
