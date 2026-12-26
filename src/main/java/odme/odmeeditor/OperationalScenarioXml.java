package odme.odmeeditor;

import com.fasterxml.jackson.databind.JsonNode;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Writes the same operational elements into a standalone document or a caller's existing DOM. */
public final class OperationalScenarioXml {
    private OperationalScenarioXml() {}

    static List<String> write(OperationalScenarios data, String project, OutputStream out) throws IOException {
        var omitted = new ArrayList<String>();
        try {
            var document = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
            var root = document.createElement("operationalScenarioModel");
            document.appendChild(root);
            if (!project.isBlank()) root.setAttribute("project", project);
            for (int i = 0; i < data.size(); i++) appendScenario(root, data, i);
            for (int i = 0; i < data.requirementCount(); i++) appendRequirement(root, data, i, null, omitted);
            var writer = TransformerFactory.newDefaultInstance().newTransformer();
            writer.setOutputProperty(OutputKeys.INDENT, "yes");
            writer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            writer.transform(new DOMSource(document), new StreamResult(out));
            return List.copyOf(omitted);
        } catch (ParserConfigurationException | TransformerException ex) {
            throw new IOException("Could not write operational scenarios. " + ex.getMessage(), ex);
        }
    }

    static void appendScenario(Element parent, OperationalScenarios data, int index) {
        var source = data.get(index);
        var scenario = child(parent, "operationalScenario");
        attributes(scenario, source, "id", "category", "risk", "status", "reviewedBy", "reviewDate");
        for (String key : List.of("name", "description", "purpose")) text(scenario, key, source.path(key));

        var conditions = scenario.getOwnerDocument().createElement("startConditions");
        for (var row : source.path("startConditions")) {
            var condition = child(conditions, "condition");
            attribute(condition, "name", row.path("condition"));
            attributes(condition, row, "value", "parameter", "basis");
            if (!condition.hasAttributes()) conditions.removeChild(condition);
        }
        if (conditions.hasChildNodes()) scenario.appendChild(conditions);
        var outside = source.path("startOutsideOdd");
        if (outside.path("intended").asBoolean()) {
            var flag = child(scenario, "startOutsideOdd");
            String reason = outside.path("reason").asText();
            if (!reason.isBlank()) flag.setTextContent(reason);
        }

        var events = scenario.getOwnerDocument().createElement("events");
        int number = 0;
        for (var row : source.path("events")) {
            var event = child(events, "event");
            text(event, "trigger", row.path("trigger"));
            text(event, "action", row.path("event"));
            text(event, "expectedOutput", row.path("expectedOutput"));
            if (event.hasChildNodes()) event.setAttribute("number", Integer.toString(++number));
            else events.removeChild(event);
        }
        if (events.hasChildNodes()) scenario.appendChild(events);
        String tree = source.path("behaviorTree").asText();
        if (!tree.isBlank()) child(scenario, "behaviorTree").setAttribute("name", tree);
        for (String id : data.requirementIds(source.path("id").asText())) {
            child(scenario, "requirementRef").setAttribute("id", id);
        }
    }

    private static void appendRequirement(Element parent, OperationalScenarios data, int index,
                                          String localScenario, List<String> omitted) {
        var source = data.requirement(index);
        var requirement = child(parent, "requirement");
        attributes(requirement, source, "id", "type", "verification", "status", "reviewedBy", "reviewDate");
        for (String key : List.of("name", "text", "criterion", "rationale")) text(requirement, key, source.path(key));
        for (String id : data.scenarioIds(index)) {
            if (localScenario != null && !localScenario.equals(id)) continue;
            if (data.hasScenario(id)) child(requirement, "scenarioRef").setAttribute("id", id);
            else omitted.add(source.path("id").asText() + " → " + id);
        }
    }

    /** Replace only direct operational children. Never walk into an embedded behavior tree. */
    public static boolean replaceLinked(Element entity, OperationalScenarios data, String tree) {
        var next = entity.getOwnerDocument().createElement("records");
        int owner = data.treeOwner(tree);
        if (owner >= 0) {
            appendScenario(next, data, owner);
            String id = data.get(owner).path("id").asText();
            for (int i = 0; i < data.requirementCount(); i++) {
                if (data.scenarioIds(i).contains(id)) appendRequirement(next, data, i, id, new ArrayList<>());
            }
        }
        var previous = new ArrayList<Element>();
        boolean atEnd = true;
        for (var node = entity.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (!(node instanceof Element element)) continue;
            if ("operationalScenario".equals(element.getTagName()) || "requirement".equals(element.getTagName())) {
                previous.add(element);
            } else if (!previous.isEmpty()) atEnd = false;
        }
        if (atEnd && previous.size() == next.getChildNodes().getLength()) {
            boolean same = true;
            for (int i = 0; i < previous.size(); i++) {
                if (!previous.get(i).isEqualNode(next.getChildNodes().item(i))) {
                    same = false;
                    break;
                }
            }
            if (same) return false;
        }
        previous.forEach(entity::removeChild);
        while (next.hasChildNodes()) entity.appendChild(next.getFirstChild());
        return true;
    }

    private static Element child(Element parent, String name) {
        var child = parent.getOwnerDocument().createElement(name);
        parent.appendChild(child);
        return child;
    }

    private static void attributes(Element element, JsonNode source, String... names) {
        for (String name : names) attribute(element, name, source.path(name));
    }

    private static void attribute(Element element, String name, JsonNode value) {
        if (!value.asText().isBlank()) element.setAttribute(name, value.asText());
    }

    private static void text(Element parent, String name, JsonNode value) {
        if (!value.asText().isBlank()) child(parent, name).setTextContent(value.asText());
    }
}
