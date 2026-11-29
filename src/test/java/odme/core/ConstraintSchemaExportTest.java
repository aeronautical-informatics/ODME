package odme.core;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.swing.tree.TreePath;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConstraintSchemaExportTest {
    @TempDir
    Path directory;

    @Test
    void constraintOnAspectWithChildrenReachesSchemaIntact() throws Exception {
        withProject(() -> {
            writeTree("<Root>\n<NaturalLightDec>\n<Sun/>\n</NaturalLightDec>\n</Root>\n");
            String constraint = "if(@sun > 5 and @limit < 3) then false() else true()";
            addConstraint("NaturalLightDec", constraint);
            var assertions = convertAndReadAssertions();
            assertEquals(1, assertions.getLength());
            assertEquals(constraint, ((org.w3c.dom.Element) assertions.item(0)).getAttribute("test"));
        });
    }

    @Test
    void constraintsOnTwoDifferentAspectsBothReachSchemaIntact() throws Exception {
        withProject(() -> {
            writeTree("<Root>\n<NaturalLightDec>\n<Sun/>\n</NaturalLightDec>\n"
                    + "<PayloadDec>\n<Stores/>\n</PayloadDec>\n</Root>\n");
            String first = "@sun > 5 && @limit < 3";
            String second = "@num_missiles + @num_bombs <= 8";
            addConstraint("NaturalLightDec", first);
            addConstraint("PayloadDec", second);
            var assertions = convertAndReadAssertions();
            assertEquals(2, assertions.getLength());
            assertEquals(first, ((org.w3c.dom.Element) assertions.item(0)).getAttribute("test"));
            assertEquals(second, ((org.w3c.dom.Element) assertions.item(1)).getAttribute("test"));
        });
    }

    @Test
    void constraintOnSelfClosingNodeStillReachesSchemaIntact() throws Exception {
        withProject(() -> {
            writeTree("<Root>\n<Leaf/>\n</Root>\n");
            String constraint = "@x > 1";
            addConstraint("Leaf", constraint);
            var assertions = convertAndReadAssertions();
            assertEquals(1, assertions.getLength());
            assertEquals(constraint, ((org.w3c.dom.Element) assertions.item(0)).getAttribute("test"));
        });
    }

    private void writeTree(String tree) throws Exception {
        Files.writeString(directory.resolve("Model/outputgraphxmlforxsd.xml"),
                "<?xml version=\"1.0\"?>\n" + tree);
    }

    private void addConstraint(String node, String constraint) {
        new FileConvertion().constraintAdditionToNode(new TreePath(new String[]{"Root", node}),
                "<" + constraint + "Con/>\n");
    }

    private org.w3c.dom.NodeList convertAndReadAssertions() throws Exception {
        new FileConvertion().xmlToXSDConversion();
        return DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(directory.resolve("Model/xsdfromxml.xsd").toFile()).getElementsByTagName("xs:assert");
    }

    private void withProject(CheckedAction action) throws Exception {
        EditorContext context = EditorContext.getInstance();
        String oldLocation = context.getFileLocation();
        String oldProject = context.getProjName();
        String oldMode = context.getToolMode();
        try {
            context.setFileLocation(directory.toString());
            context.setProjName("Model");
            context.setToolMode("ses");
            Files.createDirectories(directory.resolve("Model"));
            action.run();
        } finally {
            context.setFileLocation(oldLocation);
            context.setProjName(oldProject);
            context.setToolMode(oldMode);
        }
    }

    private interface CheckedAction { void run() throws Exception; }

    @ParameterizedTest
    @ValueSource(strings = {
            "@a > 5 and @b < 3",
            "@a > 5 && @b < 3",
            "if (@a >= 5) then (@b <= 3) else true()",
            "@a div 2 = 3 or @b mod 3 = 1"
    })
    void schemaExportPreservesComparisonAndBooleanText(String constraint) throws Exception {
        EditorContext context = EditorContext.getInstance();
        String oldLocation = context.getFileLocation();
        String oldProject = context.getProjName();
        String oldMode = context.getToolMode();
        try {
            context.setFileLocation(directory.toString());
            context.setProjName("Model");
            context.setToolMode("ses");
            Path project = Files.createDirectories(directory.resolve("Model"));
            Files.writeString(project.resolve("outputgraphxmlforxsd.xml"),
                    "<?xml version=\"1.0\"?>\n<Root>\n<" + constraint + "Con/>\n</Root>\n");
            new FileConvertion().xmlToXSDConversion();
            var xsd = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(project.resolve("xsdfromxml.xsd").toFile());
            var assertion = (org.w3c.dom.Element) xsd.getElementsByTagName("xs:assert").item(0);
            assertEquals(constraint, assertion.getAttribute("test"));

            Files.writeString(directory.resolve("xmlforxsd.xml"),
                    "<?xml version=\"1.0\"?>\n<entity name=\"Root\" id=\"keep-this\">\n</entity>\n");
            new FileConvertion().addConstraintToSESStructure(new String[]{"entity"}, constraint);
            var intermediate = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(directory.resolve("testcon.xml").toFile());
            assertEquals(constraint, intermediate.getDocumentElement().getAttribute("constraint"));
            assertEquals("keep-this", intermediate.getDocumentElement().getAttribute("id"));
        } finally {
            context.setFileLocation(oldLocation);
            context.setProjName(oldProject);
            context.setToolMode(oldMode);
        }
    }
}
