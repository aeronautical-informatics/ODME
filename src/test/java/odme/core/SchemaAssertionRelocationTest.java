package odme.core;

import com.mxgraph.view.mxGraph;
import odme.domain.transform.XsdParser;
import odme.jtreetograph.JtreeToGraphVariables;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SchemaAssertionRelocationTest {
    @TempDir Path directory;

    private static final String SCHEMA = """
            <?xml version="1.0" encoding="UTF-8"?>
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
            <xs:element name="Root">
            <xs:complexType>
            <xs:sequence>
            <xs:element name="NaturalLight">
            <xs:complexType>
            <xs:sequence id="NaturalLightDec">
            <xs:assert test="@sun &gt; 5 &amp;&amp; @limit &lt; 3"/>
            <xs:element name="Dawn">
            <xs:complexType>
            <xs:attribute name="sun" type="double" default="5">
            <xs:simpleType>
            <xs:restriction base="xs:double">
            <xs:minInclusive value="0"/>
            <xs:maxInclusive value="10"/>
            </xs:restriction>
            </xs:simpleType>
            </xs:attribute>
            </xs:complexType>
            </xs:element>
            <xs:assert test="@sun &gt;= 0 and @limit &lt; 10"/>
            </xs:sequence>
            <xs:attribute name="limit" type="double" default="2"/>
            <xs:attribute name="name" use="optional"/>
            </xs:complexType>
            </xs:element>
            <xs:element name="Payload">
            <xs:complexType>
            <xs:choice id="PayloadDec">
            <xs:assert test="@missiles + @bombs &lt;= 8"/>
            <xs:element name="Stores">
            <xs:complexType>
            <xs:attribute name="missiles" type="int" default="2">
            <xs:simpleType>
            <xs:restriction base="xs:int">
            <xs:minInclusive value="0"/>
            <xs:maxInclusive value="6"/>
            </xs:restriction>
            </xs:simpleType>
            </xs:attribute>
            </xs:complexType>
            </xs:element>
            </xs:choice>
            <xs:attributeGroup ref="extra"/>
            <xs:anyAttribute/>
            </xs:complexType>
            </xs:element>
            </xs:sequence>
            <xs:attribute name="name" use="optional"/>
            </xs:complexType>
            </xs:element>
            </xs:schema>
            """;

    @Test
    void movesEveryAssertionAfterAttributesWithoutLosingElementsOrChangingTests() throws Exception {
        withSchema(SCHEMA, file -> {
            var before = parse(file);
            List<String> attributes = attributeNames(before);
            List<String> tests = assertionTests(before);
            assertEquals(List.of("@sun > 5 && @limit < 3", "@sun >= 0 and @limit < 10",
                    "@missiles + @bombs <= 8"), tests);
            new FileConvertion().placeAssertInRightPosition();
            var after = parse(file);
            assertEquals(attributes, attributeNames(after));
            assertEquals(tests, assertionTests(after));
            var assertions = after.getElementsByTagName("xs:assert");
            assertEquals(3, assertions.getLength());
            for (int index = 0; index < assertions.getLength(); index++) {
                Node assertion = assertions.item(index);
                assertEquals("xs:complexType", assertion.getParentNode().getNodeName());
                for (Node next = assertion.getNextSibling(); next != null; next = next.getNextSibling()) {
                    if (next instanceof Element) {
                        assertEquals("xs:assert", next.getNodeName());
                    }
                }
            }
            assertFalse(Files.readString(file).contains("><"), "Keep separate tags on separate lines for legacy readers");
            assertTrue(Files.readAllLines(file).stream().noneMatch(String::isBlank));
            assertTrue(Files.readString(file).contains("\n  <xs:element"), "Use two spaces per nesting level");
            assertEquals(tests, assertionTests(parse(file.resolveSibling("Root.xsd"))));
            new FileConvertion().placeAssertInRightPosition();
            assertEquals(attributes, attributeNames(parse(file)));
            assertEquals(tests, assertionTests(parse(file)));
            assertTrue(Files.readAllLines(file).stream().noneMatch(String::isBlank));
        });
    }

    @Test
    void removesOnlyBlankTextWhilePreservingCommentsAndNonBlankText() throws Exception {
        String annotated = SCHEMA.replace("<xs:complexType>", """
                <xs:complexType>

                <!-- keep this comment -->
                <xs:annotation>

                <xs:documentation>  Keep this text and its spaces.  </xs:documentation>
                </xs:annotation>
                """);
        withSchema(annotated, file -> {
            var before = parse(file);
            var attributes = attributeNames(before);
            new FileConvertion().placeAssertInRightPosition();
            var after = parse(file);
            assertEquals(attributes, attributeNames(after));
            var documentation = after.getElementsByTagName("xs:documentation");
            assertTrue(documentation.getLength() > 0);
            for (int index = 0; index < documentation.getLength(); index++) {
                assertEquals("  Keep this text and its spaces.  ", documentation.item(index).getTextContent());
            }
            String output = Files.readString(file);
            assertTrue(output.contains("<!-- keep this comment -->"));
            assertTrue(output.lines().noneMatch(String::isBlank));
        });
    }

    @Test
    void schemaWithoutAssertionsStaysByteIdentical() throws Exception {
        String noAssertions = SCHEMA.replaceAll("(?m)^.*<xs:assert[^\\n]*\\n", "");
        withSchema(noAssertions, file -> {
            byte[] before = Files.readAllBytes(file);
            new FileConvertion().placeAssertInRightPosition();
            assertArrayEquals(before, Files.readAllBytes(file));
            assertEquals(attributeNames(parse(file)), attributeNames(parse(file.resolveSibling("Root.xsd"))));
        });
    }

    @Test
    void oddManagerRowsAreUnchangedByRelocation() throws Exception {
        withSchema(SCHEMA, file -> {
            var parser = new XsdParser();
            var before = parser.readXsd(file.toString());
            new FileConvertion().placeAssertInRightPosition();
            var after = parser.readXsd(file.toString());
            assertEquals(before.size(), after.size());
            for (int index = 0; index < before.size(); index++) {
                assertArrayEquals(before.get(index), after.get(index));
            }
        });
    }

    private org.w3c.dom.Document parse(Path file) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file.toFile());
    }

    private List<String> attributeNames(org.w3c.dom.Document document) {
        var nodes = document.getElementsByTagName("xs:attribute");
        List<String> result = new ArrayList<>();
        for (int index = 0; index < nodes.getLength(); index++) {
            result.add(((Element) nodes.item(index)).getAttribute("name"));
        }
        return result;
    }

    private List<String> assertionTests(org.w3c.dom.Document document) {
        var nodes = document.getElementsByTagName("xs:assert");
        List<String> result = new ArrayList<>();
        for (int index = 0; index < nodes.getLength(); index++) {
            result.add(((Element) nodes.item(index)).getAttribute("test"));
        }
        return result;
    }

    private void withSchema(String schema, CheckedAction action) throws Exception {
        EditorContext context = EditorContext.getInstance();
        String oldLocation = context.getFileLocation();
        String oldProject = context.getProjName();
        String oldMode = context.getToolMode();
        mxGraph oldGraph = JtreeToGraphVariables.graph;
        try {
            context.setFileLocation(directory.toString());
            context.setProjName("Model");
            context.setToolMode("ses");
            JtreeToGraphVariables.graph = new mxGraph();
            JtreeToGraphVariables.graph.insertVertex(JtreeToGraphVariables.graph.getDefaultParent(),
                    "rootnode", "Root", 0, 0, 100, 30);
            Path file = Files.createDirectories(directory.resolve("Model")).resolve("xsdfromxml.xsd");
            Files.writeString(file, schema);
            action.run(file);
        } finally {
            context.setFileLocation(oldLocation);
            context.setProjName(oldProject);
            context.setToolMode(oldMode);
            JtreeToGraphVariables.graph = oldGraph;
        }
    }

    private interface CheckedAction { void run(Path file) throws Exception; }
}
