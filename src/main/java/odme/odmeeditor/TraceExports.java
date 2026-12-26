package odme.odmeeditor;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

final class TraceExports {
    private TraceExports() {}

    static boolean insideProject(Path project, Path output) throws IOException {
        return output.toAbsolutePath().getParent().toRealPath().startsWith(project.toRealPath());
    }

    static String csv(TraceMatrix matrix) {
        var csv = new StringBuilder("\uFEFF");
        line(csv, matrix.headers(), 0);
        for (var row : matrix.rows()) line(csv, row, matrix.treeColumn());
        return csv.toString();
    }

    private static void line(StringBuilder csv, List<String> row, int treeColumn) {
        for (int i = 0; i < row.size(); i++) {
            if (i > 0) csv.append(';');
            String value = row.get(i);
            if (i > 0 && i < treeColumn && TraceMatrix.LINK.equals(value)) value = "x";
            String start = value.stripLeading();
            if (!start.isEmpty() && "=+-@".indexOf(start.charAt(0)) >= 0) value = "'" + value;
            csv.append('"').append(value.replace("\"", "\"\"")).append('"');
        }
        csv.append("\r\n");
    }

    static void xml(TraceChecks checks, String project, Instant created, OutputStream out) throws IOException {
        try {
            var document = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
            var root = document.createElement("traceChecks");
            document.appendChild(root);
            root.setAttribute("project", project);
            root.setAttribute("created", created.toString());
            if (!checks.error().isEmpty()) root.setAttribute("error", checks.error());
            for (var check : checks.rows()) {
                var row = document.createElement("check");
                root.appendChild(row);
                row.setAttribute("number", Integer.toString(check.number()));
                row.setAttribute("name", check.name());
                row.setAttribute("result", check.result());
                row.setAttribute("note", check.note());
                for (var item : check.open()) {
                    var open = document.createElement("openCase");
                    open.setAttribute("name", item.name());
                    open.setTextContent(item.reason());
                    row.appendChild(open);
                }
            }
            var writer = TransformerFactory.newDefaultInstance().newTransformer();
            writer.setOutputProperty(OutputKeys.INDENT, "yes");
            writer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            writer.transform(new DOMSource(document), new StreamResult(out));
        } catch (ParserConfigurationException | TransformerException ex) {
            throw new IOException("Could not export trace checks. " + ex.getMessage(), ex);
        }
    }
}
