package odme.odmeeditor;

import odme.odmeeditor.PairExclusions.Key;
import odme.sampling.PairwiseCoverage.Pair;
import odme.sampling.PairwiseCoverage.Result;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/** A filtered view over C1's immutable pairs. No cell or scenario is evaluated here. */
final class PairwiseView {
    record Exclusion(Key key, String reason, boolean active) {
        String status() { return active ? "" : "Not in the current model"; }
    }

    private final Result all;
    private final Result counted;
    private final PairExclusions settings;
    private final List<Pair> ordered;
    private final List<Exclusion> exclusions;

    PairwiseView(Result all, PairExclusions settings) {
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
        exclusions = settings.reasons().entrySet().stream()
                .map(e -> new Exclusion(e.getKey(), e.getValue(), active.contains(e.getKey()))).toList();
    }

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
