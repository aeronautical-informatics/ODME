package odme.odmeeditor;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.Multimap;
import com.mxgraph.model.mxICell;
import odme.domain.transform.XsdToYamlConverter;
import odme.domain.transform.XsdToYamlConverter.Node;
import odme.sampling.CurrentModelScenarioBuilder;

import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Joins the editable ODD rows to the open model. TreePath objects may come from separate files. */
final class OddYamlExport {
    private OddYamlExport() {}

    // The graph supplies the ODD table. A project's separately saved tree may be older.
    static DefaultMutableTreeNode modelTree(mxICell cell) {
        var node = new DefaultMutableTreeNode(cell.getValue());
        for (int i = 0; i < cell.getEdgeCount(); i++) {
            var edge = cell.getEdgeAt(i);
            var child = edge.getTerminal(false);
            if (edge.getTerminal(true) == cell && child != null && !child.getId().startsWith("uniformity")) {
                node.add(modelTree(child));
            }
        }
        return node;
    }

    static String convert(List<String[]> rows, DefaultMutableTreeNode root,
                          Multimap<TreePath, String> variables, Multimap<TreePath, String> constraints,
                          Multimap<TreePath, String> behaviors) {
        var converter = new XsdToYamlConverter();
        var nodes = converter.nodes(rows);
        Map<List<String>, Node> table = new LinkedHashMap<>();
        for (Node node : nodes) {
            table.put(node.path(), node);
        }
        var pending = index(constraints);
        var actions = index(behaviors);
        var errors = new ArrayList<String>();
        var references = new CurrentModelScenarioBuilder().constraintReferenceResolver(entityVariables(variables));

        var tree = root.preorderEnumeration();
        while (tree.hasMoreElements()) {
            var current = (DefaultMutableTreeNode) tree.nextElement();
            List<String> path = Arrays.stream(current.getPath()).map(Object::toString).toList();
            var owner = entityPath(path);
            Node node = table.get(owner);
            if (node != null) {
                if (current.toString().endsWith("Spec")) {
                    var options = new ArrayList<String>();
                    for (int i = 0; i < current.getChildCount(); i++) {
                        options.add(current.getChildAt(i).toString());
                    }
                    node.addSpecialization(current.toString(), options);
                }
                for (String behavior : actions.get(path)) {
                    node.addBehavior(behavior.split(",", 2)[0].trim());
                }
            }
            for (String expression : pending.removeAll(path)) {
                if (node == null) {
                    errors.add(String.join("/", path) + " (missing node): " + expression);
                    continue;
                }
                var missing = references.missingFrom(expression, new TreePath(owner.toArray()), binding -> {
                    Node entity = table.get(binding.pathSegments());
                    return entity != null && entity.hasVariable(binding.variableName());
                });
                if (missing.isEmpty()) {
                    node.addConstraint(expression, current.toString().endsWith("Dec"));
                } else {
                    errors.add(String.join("/", path) + " (missing " + String.join(", ", missing) + "): " + expression);
                }
            }
        }
        pending.forEach((path, text) -> errors.add(String.join("/", path) + " (missing model node): " + text));
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException("Constraints not represented in the ODD table:\n" + String.join("\n", errors));
        }
        return converter.render(nodes);
    }

    private static Multimap<List<String>, String> index(Multimap<TreePath, String> metadata) {
        var result = ArrayListMultimap.<List<String>, String>create();
        metadata.forEach((path, text) -> result.put(Arrays.stream(path.getPath()).map(Object::toString).toList(), text));
        return result;
    }

    private static List<String> entityPath(List<String> path) {
        return path.stream().filter(name -> !name.endsWith("Dec") && !name.endsWith("Spec")).toList();
    }

    private static Multimap<TreePath, String> entityVariables(Multimap<TreePath, String> variables) {
        var result = ArrayListMultimap.<TreePath, String>create();
        index(variables).forEach((path, value) -> result.put(new TreePath(entityPath(path).toArray()), value));
        return result;
    }
}
