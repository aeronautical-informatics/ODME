package odme.odmeeditor;

import odme.odmeeditor.PairExclusions.Key;
import odme.sampling.PairwiseCoverage.Pair;
import odme.sampling.PairwiseCoverage.Result;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** A filtered view over C1's immutable pairs. No cell or scenario is evaluated here. */
final class PairwiseView {
    record Exclusion(Key key, String firstLabel, String secondLabel, String reason, boolean active) {
        String status() { return active ? "" : "Not in the current model"; }
    }

    private final Result all;
    private final Result counted;
    private final PairExclusions settings;
    private final List<Pair> ordered;
    private final List<Exclusion> exclusions;
    private final Map<String, String> labels;

    PairwiseView(Result all, PairExclusions settings) {
        this(all, settings, all);
    }

    PairwiseView(Result all, PairExclusions settings, Result whole) {
        this.all = all;
        this.settings = settings;
        var included = new ArrayList<Pair>();
        var excluded = new ArrayList<Pair>();
        var active = new HashSet<Key>();
        for (Pair pair : all.pairs()) {
            Key key = Key.of(pair);
            if (settings.reasons().containsKey(key)) {
                excluded.add(pair);
                active.add(key);
            } else {
                included.add(pair);
            }
        }
        // Result copies the list. Keep C1's weakest-first order within both groups.
        counted = excluded.isEmpty() ? all : new Result(all.parameters(), included, all.outside(), all.unreadable());
        included.addAll(excluded);
        ordered = List.copyOf(included);
        // Count distinct paths once, including parameters retained only in saved exclusions.
        var paths = new HashSet<String>();
        for (var parameter : all.parameters()) paths.add(parameter.path());
        for (Key key : settings.reasons().keySet()) {
            paths.add(key.first());
            paths.add(key.second());
        }
        labels = parameterLabels(paths);
        // A specialization can be fixed in this set but still vary in the project.
        var absentHere = new HashSet<Key>();
        if (all != whole) {
            for (Pair pair : whole.pairs()) absentHere.add(Key.of(pair));
            absentHere.removeAll(active);
        }
        exclusions = settings.reasons().keySet().stream()
                .filter(key -> !absentHere.contains(key))
                .map(key -> new Exclusion(key, label(key.first()), label(key.second()),
                        settings.reasons().get(key), active.contains(key))).toList();
    }

    static Map<String, String> parameterLabels(Iterable<String> paths) {
        var labels = new HashMap<String, String>();
        for (String path : paths) labels.put(path, shortName(path));
        var names = new HashSet<String>();
        var repeated = new HashSet<String>();
        for (String name : labels.values()) {
            if (!names.add(name)) repeated.add(name);
        }
        labels.replaceAll((path, name) -> repeated.contains(name) ? qualifiedName(path, name) : name);
        // Two branches can also share the same immediate entity name.
        names.clear();
        repeated.clear();
        for (String label : labels.values()) {
            if (!names.add(label)) repeated.add(label);
        }
        labels.replaceAll((path, label) -> repeated.contains(label) ? path : label);
        return labels;
    }

    private static String shortName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static String qualifiedName(String path, String name) {
        String[] parts = path.split("/");
        for (int i = parts.length - 2; i >= 0; i--) {
            String entity = parts[i];
            if (!entity.endsWith("Spec") && !entity.endsWith("Dec") && !entity.endsWith("MAsp")) {
                return entity + " / " + name;
            }
        }
        return name;
    }

    String label(String path) { return labels.get(path); }
    Result all() { return all; }
    Result counted() { return counted; }
    List<Pair> ordered() { return ordered; }
    List<Exclusion> exclusions() { return exclusions; }
    List<String> warnings() { return settings.warnings(); }
    String reason(Pair pair) { return settings.reasons().getOrDefault(Key.of(pair), ""); }

    private int excludedCount() {
        return all.pairs().size() - counted.pairs().size();
    }

    String exclusionNotice() {
        return switch (excludedCount()) {
            case 0 -> "";
            case 1 -> "  ·  1 pair excluded";
            default -> "  ·  " + excludedCount() + " pairs excluded";
        };
    }

    String allPairsNote() {
        int n = excludedCount();
        if (n == 0) return "";
        String percent = Double.isNaN(all.percent()) ? "-" : String.format(Locale.US, "%.1f%%", all.percent());
        return "Pairwise coverage of all " + all.pairs().size() + (all.pairs().size() == 1 ? " pair" : " pairs")
                + ", including the " + n + " excluded " + (n == 1 ? "one" : "ones") + ": " + percent;
    }
}
