package odme.domain.transform;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Converts XSD data (as parsed by {@link XsdParser}) into a human-readable
 * YAML representation.
 *
 * <p>Extracted from {@code odme.odmeeditor.ODDManager} so that the conversion
 * logic can be tested and reused without any Swing dependency.</p>
 */
public class XsdToYamlConverter {

    /**
     * Converts a list of XSD row data into a YAML string.
     *
     * <p>Each row is a {@code String[]} where:
     * <ul>
     *   <li>[0] = component name (with leading spaces indicating depth; variables start with "-")</li>
     *   <li>[1] = type ("Node" or "Variable")</li>
     *   <li>[2] = data type (for variables)</li>
     *   <li>[3] = lower bound / min (for variables, may be null)</li>
     *   <li>[4] = upper bound / max (for variables, may be null)</li>
     *   <li>[5] = optional comment (ODD annotation)</li>
     * </ul>
     *
     * <p>The output is a YAML mapping that {@code odme.sampling.ScenarioParser} reads back: every node is a key,
     * and every variable is a key inside the node it belongs to, with {@code type}, {@code min}, {@code max} and
     * {@code comment} as its details. A variable row belongs to the node row directly above its block, which is how
     * {@link XsdParser} emits them (attributes right after their element).</p>
     *
     * @param xsdRows the parsed XSD data rows
     * @return the YAML string
     */
    public String convert(List<String[]> xsdRows) {
        return render(nodes(xsdRows));
    }

    /** Group table rows by indentation, keeping the complete entity path and the table order. */
    public List<Node> nodes(List<String[]> rows) {
        List<Node> nodes = new ArrayList<>();
        Deque<Integer> indents = new ArrayDeque<>();
        List<String> path = new ArrayList<>();
        for (String[] row : rows) {
            if (row == null || row.length < 2) {
                continue;
            }
            String name = cell(row, 0).replaceFirst("^-", "").trim();
            if (name.isEmpty()) {
                continue;
            }
            if ("Node".equals(cell(row, 1))) {
                int indent = countLeadingSpaces(row[0]);
                while (!indents.isEmpty() && indents.peek() >= indent) {
                    indents.pop();
                    path.remove(path.size() - 1);
                }
                path.add(name);
                indents.push(indent);
                nodes.add(new Node(path, cell(row, 5)));
            } else if ("Variable".equals(cell(row, 1))) {
                if (nodes.isEmpty()) {
                    nodes.add(new Node(List.of(), ""));
                }
                nodes.get(nodes.size() - 1).variables.put(name, row);
            }
        }
        return nodes;
    }

    public String render(List<Node> nodes) {
        StringBuilder yaml = new StringBuilder();
        for (Node node : nodes) {
            node.appendTo(yaml);
        }
        return yaml.toString();
    }

    /** A table node can be annotated from the open model without modifying the table. */
    public static final class Node {
        private final List<String> path;
        private final String comment;
        private final Map<String, String[]> variables = new LinkedHashMap<>();
        private final List<String> intra = new ArrayList<>();
        private final List<String> inter = new ArrayList<>();
        private final Map<String, List<String>> specializations = new LinkedHashMap<>();
        private final Set<String> behaviors = new LinkedHashSet<>();

        private Node(List<String> path, String comment) {
            this.path = List.copyOf(path);
            this.comment = comment;
        }

        public List<String> path() {
            return path;
        }

        public boolean hasVariable(String name) {
            return variables.containsKey(name) && !behaviors.contains(name);
        }

        public void addConstraint(String text, boolean onAspect) {
            (onAspect ? inter : intra).add(text);
        }

        public void addSpecialization(String name, List<String> options) {
            specializations.put(name, List.copyOf(options));
        }

        public void addBehavior(String name) {
            behaviors.add(name);
        }

        private void appendTo(StringBuilder out) {
            int level = path.size();
            String indent = getIndent(level);
            if (!path.isEmpty()) {
                out.append(getIndent(level - 1)).append(key(path.get(level - 1))).append(":\n");
            }
            if (!comment.isEmpty()) {
                out.append(indent).append("comment: ").append(quote(comment)).append('\n');
            }
            if (!intra.isEmpty() || !inter.isEmpty()) {
                out.append(indent).append("HasConstraint:\n");
                appendConstraints(out, indent + "  ", "IntraConstraint", intra);
                appendConstraints(out, indent + "  ", "InterConstraint", inter);
            }
            appendSpecializations(out, indent);
            appendBehaviors(out, indent);
            variables.forEach((name, row) -> {
                if (hasVariable(name)) {
                    out.append(indent).append(key(name)).append(":\n");
                    String type = cell(row, 2);
                    appendDetail(out, level + 1, "type", type.isEmpty() ? "string" : type, false);
                    appendDetail(out, level + 1, "min", cell(row, 3), true);
                    appendDetail(out, level + 1, "max", cell(row, 4), true);
                    appendDetail(out, level + 1, "comment", cell(row, 5), false);
                }
            });
        }

        private void appendSpecializations(StringBuilder out, String indent) {
            if (!specializations.isEmpty()) {
                out.append(indent).append("HasSpecialization:\n");
                specializations.forEach((name, options) -> out.append(indent).append("  ").append(key(name))
                        .append(": ").append(options.stream().map(XsdToYamlConverter::key)
                                .collect(Collectors.joining(", ", "[", "]"))).append('\n'));
            }
        }

        private void appendBehaviors(StringBuilder out, String indent) {
            if (!behaviors.isEmpty()) {
                out.append(indent).append("HasBehavior:\n");
                for (String name : behaviors) {
                    out.append(indent).append("  ").append(key(name)).append(':');
                    String note = variables.containsKey(name) ? cell(variables.get(name), 5) : "";
                    if (!note.isEmpty()) {
                        out.append(" {comment: ").append(quote(note)).append('}');
                    }
                    out.append('\n');
                }
            }
        }

        private static void appendConstraints(StringBuilder out, String indent, String name, List<String> values) {
            if (values.isEmpty()) {
                return;
            }
            out.append(indent).append(name).append(':');
            if (values.size() == 1) {
                out.append(' ').append(quote(values.get(0))).append('\n');
            } else {
                out.append('\n');
                for (String value : values) {
                    out.append(indent).append("  - ").append(quote(value)).append('\n');
                }
            }
        }
    }

    private static void appendDetail(StringBuilder out, int level, String name, String value, boolean numeric) {
        if (value.isEmpty()) {
            return;
        }
        out.append(getIndent(level)).append(name).append(": ")
                .append(numeric && isNumber(value) ? value : (name.equals("type") && isPlain(value) ? value : quote(value)))
                .append("\n");
    }

    private static String cell(String[] row, int index) {
        return index < row.length && row[index] != null ? row[index].trim() : "";
    }

    private static boolean isNumber(String value) {
        try {
            Double.parseDouble(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean isPlain(String value) {
        return value.matches("[A-Za-z_][A-Za-z0-9_.-]*")
                && !value.matches("(?i)true|false|yes|no|on|off|null|~");
    }

    private static String key(String name) {
        return isPlain(name) ? name : quote(name);
    }

    private static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\"";
    }

    /**
     * Counts the number of leading space characters in a string.
     *
     * @param s the input string
     * @return the number of leading spaces
     */
    public static int countLeadingSpaces(String s) {
        return (int) s.chars().takeWhile(c -> c == ' ').count();
    }

    /**
     * Returns a YAML indentation string for the given level (2 spaces per level).
     *
     * @param level the indentation level (0-based)
     * @return the indentation string
     */
    public static String getIndent(int level) {
        return "  ".repeat(Math.max(0, level));
    }
}
