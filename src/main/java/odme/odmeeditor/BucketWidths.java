package odme.odmeeditor;

import com.fasterxml.jackson.databind.node.ObjectNode;
import odme.odmeeditor.StructuralCoverageSupport.CoverageContext;
import odme.odmeeditor.StructuralCoverageSupport.ParameterSelectionRow;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Table rows in model order, including options hidden by the current data set. */
final class BucketWidths {
    private final CoverageContext context;
    private final List<ParameterSelectionRow> saved;
    private boolean ignored;

    BucketWidths(CoverageContext context) {
        this.context = context;
        saved = new ArrayList<>(StructuralCoverageSupport.defaultSelectionRows(context));
        try {
            var widths = PairExclusions.read(context.projectDirectory()).get("bucketWidths");
            if (widths == null) return;
            if (!widths.isObject()) {
                ignored = true;
                return;
            }
            var known = new HashSet<String>();
            for (int i = 0; i < saved.size(); i++) {
                var row = saved.get(i);
                String path = key(row);
                known.add(path);
                var value = widths.get(path);
                if (value == null) continue;
                String size = value.path("binSize").textValue();
                String custom = value.path("customBins").textValue();
                if (size == null || custom == null) {
                    ignored = true;
                    continue;
                }
                var candidate = new ParameterSelectionRow(row.parameterId(), row.pathDisplay(), row.variableName(),
                        row.type(), row.min(), row.max(), size, custom);
                try {
                    validate(i, candidate);
                    saved.set(i, candidate);
                } catch (IllegalArgumentException ex) {
                    ignored = true;
                }
            }
            widths.fieldNames().forEachRemaining(path -> {
                if (!known.contains(path)) ignored = true;
            });
        } catch (IOException ex) {
            ignored = true;
        }
    }

    private static String key(ParameterSelectionRow row) {
        return row.pathDisplay().replace(" > ", "/") + "/" + row.variableName();
    }

    private void validate(int index, ParameterSelectionRow row) {
        StructuralCoverageSupport.buildBins(context.parameterDefinitions().get(index), row);
    }

    boolean ignoredEntries() { return ignored; }
    List<ParameterSelectionRow> rows() { return List.copyOf(saved); }

    void save(List<ParameterSelectionRow> rows) throws IOException {
        var changed = new ArrayList<Integer>();
        for (int i = 0; i < rows.size(); i++) {
            if (saved.get(i).equals(rows.get(i))) continue;
            try {
                validate(i, rows.get(i));
                changed.add(i);
            } catch (IllegalArgumentException ex) {
                // Leave the previous setting intact. Calculations report invalid input as usual.
            }
        }
        if (changed.isEmpty()) return;
        var project = context.projectDirectory();
        var root = PairExclusions.read(project);
        if (!root.has("bucketWidths")) root.putObject("bucketWidths");
        if (!(root.get("bucketWidths") instanceof ObjectNode widths)) {
            throw new IOException("Expected a bucketWidths object in coverage.json.");
        }
        for (int index : changed) {
            var row = rows.get(index);
            String path = key(row);
            ObjectNode entry = widths.get(path) instanceof ObjectNode current ? current : widths.putObject(path);
            entry.put("binSize", row.binSize()).put("customBins", row.customBins());
        }
        PairExclusions.write(project, root);
        for (int index : changed) saved.set(index, rows.get(index));
    }
}
