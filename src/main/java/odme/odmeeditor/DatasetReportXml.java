package odme.odmeeditor;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

final class DatasetReportXml {
    private DatasetReportXml() {}

    static void write(DatasetReport report, Path output) throws IOException {
        Path directory = output.toAbsolutePath().getParent().toRealPath();
        Path project = report.project().toRealPath();
        String filename = output.getFileName().toString();
        if (!filename.toLowerCase(Locale.ROOT).endsWith(".xml")) {
            throw new IOException("Choose a filename ending in .xml");
        }
        if (directory.startsWith(project) && !directory.equals(project)) {
            String folder = project.relativize(directory).getName(0).toString();
            if (folder.equalsIgnoreCase("InitScenario") || report.rows().stream()
                    .flatMap(row -> row.scenarios().stream()).anyMatch(s -> folder.equalsIgnoreCase(s.name()))) {
                throw new IOException("Choose an export location outside the scenario folders.");
            }
        }
        Path temp = Files.createTempFile(directory, "dataset-report-", ".tmp");
        try {
            var transformer = TransformerFactory.newInstance().newTransformer();
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            transformer.transform(new DOMSource(document(report)), new StreamResult(temp.toFile()));
            Files.move(temp, output, StandardCopyOption.REPLACE_EXISTING);
        } catch (ParserConfigurationException | TransformerException ex) {
            throw new IOException("Could not export dataset report: " + ex.getMessage(), ex);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static Document document(DatasetReport report) throws ParserConfigurationException {
        var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        Element root = doc.createElement("datasetReport");
        doc.appendChild(root);
        root.setAttribute("project", report.project().getFileName().toString());
        root.setAttribute("created", OffsetDateTime.now().withNano(0).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        root.setAttribute("result", report.result());
        for (String element : report.heldOut()) {
            child(root, "heldOut").setAttribute("element", element);
        }
        for (var row : report.rows()) {
            Element dataset = child(root, "dataset");
            dataset.setAttribute("name", row.name());
            dataset.setAttribute("scenarios", String.valueOf(row.scenarios().size()));
            dataset.setAttribute("static", String.valueOf(row.staticCount()));
            dataset.setAttribute("dynamic", String.valueOf(row.dynamicCount()));
            dataset.setAttribute("combinations", String.valueOf(row.combinations().size()));
            dataset.setAttribute("sharedWithTraining", String.valueOf(row.shared().size()));
            dataset.setAttribute("separatedBy", row.separatedBy());
            for (String seed : row.seeds()) {
                child(dataset, "seed").setTextContent(seed);
            }
            for (var scenario : row.scenarios()) {
                Element item = child(dataset, "scenario");
                item.setAttribute("name", scenario.name());
                if (!scenario.seed().isBlank()) {
                    item.setAttribute("seed", scenario.seed());
                }
                item.setAttribute("dynamic", String.valueOf(scenario.dynamic()));
                item.setAttribute("combination", scenario.combination());
            }
        }
        for (var check : report.checks()) {
            Element node = child(root, "check");
            node.setAttribute("id", String.valueOf(check.id()));
            node.setAttribute("name", check.name());
            node.setAttribute("result", check.result());
            for (var failure : check.failures()) {
                Element item = child(node, "scenario");
                item.setAttribute("name", failure.name());
                item.setAttribute("reason", failure.reason());
            }
        }
        return doc;
    }

    private static Element child(Element parent, String name) {
        Element child = parent.getOwnerDocument().createElement(name);
        parent.appendChild(child);
        return child;
    }
}
