package odme.odmeeditor;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Stored paths remain usable even before a domain is available. */
record OperationalParameters(List<String> paths, Map<String, String> labels) {
    static OperationalParameters load(Path project, String name) {
        try {
            var paths = PairwiseProject.savedParameterPaths(project, name);
            return new OperationalParameters(paths, PairwiseView.parameterLabels(paths));
        } catch (Exception unreadableModel) {
            return new OperationalParameters(List.of(), Map.of());
        }
    }

    String label(String path) {
        if (path.isEmpty()) return "";
        return labels.getOrDefault(path, "Not in the current model — " + path);
    }
}
