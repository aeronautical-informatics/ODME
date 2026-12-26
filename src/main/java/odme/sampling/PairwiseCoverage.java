package odme.sampling;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

/** Pairwise coverage of pruned ODD domains. Sample values use the builder's canonical names. */
public final class PairwiseCoverage {
    private static final int TRIALS = 10_000;
    private static final int GENERAL_TRIALS = 128;
    private static final MathContext LABEL_PRECISION = new MathContext(10);

    private PairwiseCoverage() {}

    // Option indices are fixed within one combination. Its numeric domains include fixed variables
    // because constraints and scenario validity still depend on them.
    public record Variable(String path, String type, String name, double low, double high, List<String> options) {
        public Variable {
            options = List.copyOf(options);
            if ("int".equals(type)) {
                low = IntegerMapping.toInteger(0, low, high);
                high = IntegerMapping.toInteger(1, low, high);
            }
            if (!Double.isFinite(low) || !Double.isFinite(high) || low > high) {
                throw new IllegalArgumentException("Invalid range for " + path);
            }
        }

        private boolean discrete() {
            return type.equals("int") || type.equals("boolean") || type.equals("option");
        }

        private String id() {
            return path + ":" + type;
        }
    }

    public record Rule(String expression, String original) {}
    public record Combination(List<Variable> variables, List<Rule> rules, List<Map<String, Double>> samples) {
        public Combination {
            variables = List.copyOf(variables);
            rules = List.copyOf(rules);
            samples = List.copyOf(samples);
        }
    }
    public enum State { COVERED, GAP, UNREACHABLE }
    public record Cell(State state, int count, String reason) {}

    /** Both bounds are attainable doubles. Labels retain the mathematical half-open interval. */
    public record Bucket(double low, double high, String label) {
        boolean contains(double value) {
            return low <= value && value <= high;
        }
    }

    public record Parameter(String path, String type, List<Bucket> buckets) {
        public Parameter { buckets = List.copyOf(buckets); }

        public String label() {
            return type.equals("option") ? path : path + " (" + type + ")";
        }

        public int index(double value) {
            for (int i = 0; i < buckets.size(); i++) {
                if (buckets.get(i).contains(value)) return i;
            }
            return -1;
        }
    }

    public record Pair(Parameter first, Parameter second, List<Cell> cells, int covered, int unreachable) {
        public Pair { cells = List.copyOf(cells); }

        public Cell cell(int x, int y) { return cells.get(x * second.buckets.size() + y); }
        public int reachable() { return cells.size() - unreachable; }
        public int gaps() { return reachable() - covered; }
        public double percent() { return reachable() == 0 ? Double.NaN : 100.0 * covered / reachable(); }
    }

    public record Result(List<Parameter> parameters, List<Pair> pairs, int outside, int unreadable) {
        public Result(List<Parameter> parameters, List<Pair> pairs, int outside) {
            this(parameters, pairs, outside, 0);
        }

        public Result {
            parameters = List.copyOf(parameters);
            pairs = List.copyOf(pairs);
        }

        public int covered() { return pairs.stream().mapToInt(Pair::covered).sum(); }
        public int reachable() { return pairs.stream().mapToInt(Pair::reachable).sum(); }
        public int unreachable() { return pairs.stream().mapToInt(Pair::unreachable).sum(); }
        public int gaps() { return reachable() - covered(); }
        public double percent() { return reachable() == 0 ? Double.NaN : 100.0 * covered() / reachable(); }
    }

    /** Classify only the saved starts, without building grids or searching for witnesses. */
    public static List<Boolean> startsInside(Combination combination) {
        var domain = new Domain(combination, List.of(), new HashMap<>());
        return combination.samples().stream().map(domain::accepts).toList();
    }

    public static Result calculate(List<Combination> combinations, int buckets, int unreadable) {
        if (buckets < 2 || buckets > 20) throw new IllegalArgumentException("Use 2 to 20 buckets.");
        var groups = new LinkedHashMap<String, List<Variable>>();
        for (var combination : combinations) {
            for (var v : combination.variables) groups.computeIfAbsent(v.id(), k -> new ArrayList<>()).add(v);
        }
        var parameters = groups.values().stream().filter(PairwiseCoverage::varies)
                .map(group -> parameter(group, buckets))
                .sorted(Comparator.comparing((Parameter p) -> !p.type.equals("option"))
                        .thenComparing(Parameter::path).thenComparing(Parameter::type)).toList();
        return evaluate(combinations, parameters, unreadable, null);
    }

    /** Retain the original numeric edges and option indices, even when intermediate choices disappear. */
    public static Result calculatePart(List<Combination> part, Result whole) {
        var present = new HashMap<String, Set<Double>>();
        for (var combination : part) {
            for (var v : combination.variables) {
                var indices = present.computeIfAbsent(v.id(), key -> new HashSet<>());
                if (v.type.equals("option")) indices.add(v.low);
            }
        }
        var parameters = new ArrayList<Parameter>();
        for (var p : whole.parameters) {
            var indices = present.get(p.path + ":" + p.type);
            if (indices == null) continue;
            if (!p.type.equals("option")) {
                parameters.add(p);
            } else if (indices.size() > 1) {
                var choices = p.buckets.stream().filter(b -> indices.contains(b.low)).toList();
                parameters.add(new Parameter(p.path, p.type, choices));
            }
        }
        return evaluate(part, List.copyOf(parameters), 0, null);
    }

    /** The shared result includes witnesses from every data set in this part of the ODD. */
    public static Result recount(List<Combination> samples, Result shared, int unreadable) {
        return evaluate(samples, shared.parameters, unreadable, shared);
    }

    private static Result evaluate(List<Combination> combinations, List<Parameter> parameters,
                                   int unreadable, Result shared) {
        var grids = new ArrayList<Grid>();
        if (shared == null) {
            for (int i = 0; i < parameters.size(); i++) {
                for (int j = i + 1; j < parameters.size(); j++) grids.add(new Grid(i, j, parameters));
            }
        } else {
            for (var pair : shared.pairs) {
                grids.add(new Grid(parameters.indexOf(pair.first), parameters.indexOf(pair.second), parameters));
            }
        }

        var random = new SplittableRandom(0x0DDE);
        var compiled = new HashMap<String, ConstraintEvaluator.Compiled>();
        var domains = new ArrayList<Domain>();
        int outside = 0;
        for (var combination : combinations) {
            if (shared != null && combination.samples.isEmpty()) continue;
            var domain = new Domain(combination, parameters, compiled);
            domains.add(domain);
            for (var sample : combination.samples) {
                if (domain.accepts(sample)) domain.mark(grids, sample, true);
                else outside++;
            }
            // Unconstrained combinations need no random search: interval intersection is exact.
            if (shared == null && !domain.rules.isEmpty()) {
                for (int t = 0; t < GENERAL_TRIALS; t++) {
                    domain.draw(random);
                    if (domain.valid()) domain.mark(grids, domain.point, false);
                }
            }
        }
        var pairs = new ArrayList<Pair>();
        for (int i = 0; i < grids.size(); i++) {
            pairs.add(grids.get(i).finish(domains, random, shared == null ? null : shared.pairs.get(i)));
        }
        pairs.sort(Comparator.comparingDouble(Pair::percent)); // NaN sorts last
        return new Result(parameters, pairs, outside, unreadable);
    }

    private static boolean varies(List<Variable> group) {
        var first = group.get(0);
        return first.type.equals("option") ? first.options.size() > 1
                : group.stream().anyMatch(v -> v.high > v.low);
    }

    private static Parameter parameter(List<Variable> group, int n) {
        var first = group.get(0);
        double min = group.stream().mapToDouble(Variable::low).min().orElseThrow();
        double max = group.stream().mapToDouble(Variable::high).max().orElseThrow();
        List<Bucket> result = new ArrayList<>();
        if (!first.options.isEmpty()) {
            for (int i = 0; i < first.options.size(); i++) result.add(new Bucket(i, i, first.options.get(i)));
        } else if (first.discrete()) {
            double width = Math.ceil((max - min + 1) / n);
            for (int i = 0; i < n && min + i * width <= max; i++) {
                double low = min + i * width;
                double high = Math.min(max, low + width - 1);
                result.add(new Bucket(low, high, low == high ? number(low) : number(low) + "–" + number(high)));
            }
        } else {
            double low = min;
            for (int i = 1; i <= n; i++) {
                double edge = i == n ? max : min + (max - min) * i / n;
                result.add(new Bucket(low, i == n ? max : Math.nextDown(edge),
                        "[" + number(low) + ", " + number(edge) + (i == n ? "]" : ")")));
                low = edge;
            }
        }
        return new Parameter(first.path, first.type, result);
    }

    private static String number(double value) {
        return BigDecimal.valueOf(value).round(LABEL_PRECISION).stripTrailingZeros().toPlainString();
    }

    private record Check(String text, ConstraintEvaluator.Compiled compiled) {}

    /** Reuse one point and the compiled expressions throughout a single, sequential calculation. */
    private static final class Domain {
        final List<Parameter> parameters;
        final List<Variable> variables;
        final Variable[] axes;
        final int[] indices;
        final List<Check> rules = new ArrayList<>();
        final Map<String, Double> point = new HashMap<>();

        Domain(Combination combo, List<Parameter> parameters, Map<String, ConstraintEvaluator.Compiled> cache) {
            this.parameters = parameters;
            variables = combo.variables;
            axes = new Variable[parameters.size()];
            indices = new int[parameters.size()];
            for (var v : variables) {
                if (v.name != null) point.put(v.name, v.low);
                for (int i = 0; i < axes.length; i++) {
                    var p = parameters.get(i);
                    if (v.path.equals(p.path) && v.type.equals(p.type)) axes[i] = v;
                }
            }
            for (var rule : combo.rules) {
                var compiled = cache.computeIfAbsent(rule.expression, key ->
                        new ConstraintEvaluator().compile(key, rule.original, point.keySet()));
                rules.add(new Check(rule.original, compiled));
            }
        }

        boolean accepts(Map<String, Double> sample) {
            for (var v : variables) {
                if (v.name == null) continue;
                Double value = sample.get(v.name);
                if (value == null || !Double.isFinite(value) || value < v.low || value > v.high
                        || v.discrete() && value != Math.rint(value)) return false;
            }
            point.putAll(sample);
            return valid();
        }

        boolean valid() {
            for (var rule : rules) if (!rule.compiled.matches(point)) return false;
            return true;
        }

        void mark(List<Grid> grids, Map<String, Double> values, boolean scenario) {
            for (int i = 0; i < axes.length; i++) {
                var v = axes[i];
                indices[i] = v == null ? -1 : parameters.get(i).index(v.name == null ? v.low : values.get(v.name));
            }
            for (var grid : grids) {
                int x = indices[grid.i], y = indices[grid.j];
                if (x < 0 || y < 0) continue;
                int index = x * grid.second.buckets.size() + y;
                grid.reachable[index] = true;
                if (scenario) grid.counts[index]++;
            }
        }

        void draw(SplittableRandom random) {
            for (var v : variables) {
                if (v.name != null) point.put(v.name, drawValue(random, v, v.low, v.high));
            }
        }

        static double drawValue(SplittableRandom random, Variable v, double lo, double hi) {
            if (lo == hi) return lo;
            return v.discrete() ? IntegerMapping.toInteger(random.nextDouble(), lo, hi) : random.nextDouble(lo, hi);
        }
    }

    private record Axis(Variable variable, double low, double high) {
        static Axis intersect(Variable v, Bucket bucket) {
            if (v == null || v.low > bucket.high || v.high < bucket.low) return null;
            return new Axis(v, Math.max(v.low, bucket.low), Math.min(v.high, bucket.high));
        }

        void set(Domain domain, SplittableRandom random, int corner, int bit) {
            if (variable.name == null) return;
            double value = corner < 4 ? ((corner & bit) == 0 ? low : high)
                    : Domain.drawValue(random, variable, low, high);
            domain.point.put(variable.name, value);
        }
    }

    private record Slice(Domain domain, Axis x, Axis y) {
        boolean probe(SplittableRandom random, int round, List<String> common) {
            domain.draw(random);
            x.set(domain, random, round, 1);
            y.set(domain, random, round, 2);
            // Once a rule has passed anywhere it can never explain this entire cell.
            boolean failed = false;
            for (var rule : domain.rules) {
                if (failed && !common.contains(rule.text)) continue;
                if (rule.compiled.matches(domain.point)) common.remove(rule.text);
                else failed = true;
            }
            return !failed;
        }
    }

    private static final class Grid {
        final int i, j;
        final Parameter first, second;
        final int[] counts;
        final boolean[] reachable;

        Grid(int i, int j, List<Parameter> parameters) {
            this.i = i;
            this.j = j;
            first = parameters.get(i);
            second = parameters.get(j);
            counts = new int[first.buckets.size() * second.buckets.size()];
            reachable = new boolean[counts.length];
        }

        Pair finish(List<Domain> domains, SplittableRandom random, Pair shared) {
            var cells = new ArrayList<Cell>();
            int covered = 0, unreachable = 0;
            for (int k = 0; k < counts.length; k++) {
                if (counts[k] > 0) {
                    cells.add(new Cell(State.COVERED, counts[k], ""));
                    covered++;
                } else {
                    String reason = shared != null ? shared.cells.get(k).reason()
                            : reachable[k] ? "" : search(domains, random, k);
                    if (!reason.isEmpty()) unreachable++;
                    cells.add(new Cell(reason.isEmpty() ? State.GAP : State.UNREACHABLE, 0, reason));
                }
            }
            return new Pair(first, second, cells, covered, unreachable);
        }

        private String search(List<Domain> domains, SplittableRandom random, int index) {
            Bucket x = first.buckets.get(index / second.buckets.size());
            Bucket y = second.buckets.get(index % second.buckets.size());
            var slices = new ArrayList<Slice>();
            var common = new ArrayList<String>();
            for (var domain : domains) {
                Axis a = Axis.intersect(domain.axes[i], x);
                Axis b = Axis.intersect(domain.axes[j], y);
                if (a == null || b == null) continue;
                if (domain.rules.isEmpty()) return "";
                if (slices.isEmpty()) {
                    for (var rule : domain.rules) common.add(rule.text);
                } else {
                    common.removeIf(text -> domain.rules.stream().noneMatch(rule -> rule.text.equals(text)));
                }
                slices.add(new Slice(domain, a, b));
            }
            if (slices.isEmpty()) return "Model structure";
            // Equal rounds per feasible combination, including all four corners of each intersection.
            int rounds = Math.max(4, (TRIALS + slices.size() - 1) / slices.size());
            for (int round = 0; round < rounds; round++) {
                for (var slice : slices) if (slice.probe(random, round, common)) return "";
            }
            return common.isEmpty() ? "Combination of constraints" : common.get(0);
        }
    }
}
