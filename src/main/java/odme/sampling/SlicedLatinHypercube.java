package odme.sampling;

import odme.sampling.model.Parameter;
import odme.sampling.model.Scenario;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

/** Designs all slices together, then repairs only rejected points before applying the fallback. */
public final class SlicedLatinHypercube {
    public record ParameterId(List<String> domainPath, String variable) {
        public ParameterId {
            domainPath = List.copyOf(domainPath);
        }
    }

    /** Identities are keyed by the local (possibly canonicalized) parameter name in the scenario. */
    public record Slice(String name, List<String> constraints, Map<String, String> sourceTexts, List<Parameter> parameters,
                        Map<String, ParameterId> identities, int size) {
        public Slice(String name, Scenario scenario, List<Parameter> parameters, Map<String, ParameterId> identities, int size) {
            this(name, scenario.getConstraint() == null ? List.of() : scenario.getConstraint(),
                    scenario.getConstraintSourceTexts(), parameters, identities, size);
        }

        public Slice {
            if (size < 1) {
                throw new IllegalArgumentException("Slice size must be positive.");
            }
            constraints = List.copyOf(constraints.stream().filter(s -> s != null && !s.isBlank()).toList());
            sourceTexts = Map.copyOf(sourceTexts);
            parameters = List.copyOf(parameters);
            identities = Map.copyOf(identities);
        }
    }

    public record Result(List<List<Map<String, String>>> rows, SamplingReport report) {
        public Result {
            rows = List.copyOf(rows);
        }
    }

    /** Constraint positions are local to a slice, including its resolved parameter names. */
    private static final class Constraints {
        final List<ConstraintEvaluator.Compiled> compiled;
        final BitSet all = new BitSet();
        final Map<String, BitSet> byName = new LinkedHashMap<>();

        Constraints(List<ConstraintEvaluator.Compiled> compiled) {
            this.compiled = compiled;
            all.set(0, compiled.size());
            for (int i = 0; i < compiled.size(); i++) {
                for (String name : compiled.get(i).arguments().keySet()) {
                    byName.computeIfAbsent(name, ignored -> new BitSet()).set(i);
                }
            }
        }
    }

    private static final class Point {
        final SampleValues values = new SampleValues();
        final Map<String, Cell> cells = new LinkedHashMap<>();
        final Constraints constraints;
        final boolean[] satisfied;
        final int index;

        Point(Constraints constraints, int index) {
            this.constraints = constraints;
            this.satisfied = new boolean[constraints.compiled.size()];
            this.index = index;
        }

        boolean feasible() {
            for (boolean result : satisfied) {
                if (!result) {
                    return false;
                }
            }
            return true;
        }

        Set<String> broken() {
            // Preserve expression and argument order for seeded dimension selection and resampling.
            Set<String> names = new LinkedHashSet<>();
            for (int i = 0; i < satisfied.length; i++) {
                if (!satisfied[i]) {
                    names.addAll(constraints.compiled.get(i).arguments().keySet());
                }
            }
            return names;
        }
    }

    /** A column spans exactly the slices containing this domain parameter. */
    private static final class Column {
        final List<List<Cell>> slices = new ArrayList<>();
        Cell[] owners;

        void design(int k, Random random) {
            int m = slices.size();
            owners = new Cell[Math.multiplyExact(k, m)];
            int[][] strata = new int[m][k];
            for (int block = 0; block < k; block++) {
                List<Integer> order = permutation(m, random);
                for (int slice = 0; slice < m; slice++) {
                    strata[slice][block] = block * m + order.get(slice);
                }
            }
            for (int slice = 0; slice < m; slice++) {
                List<Integer> blocks = permutation(k, random);
                for (int row = 0; row < k; row++) {
                    Cell cell = slices.get(slice).get(row);
                    cell.assign(strata[slice][blocks.get(row)]);
                    cell.redraw(random);
                }
            }
        }
    }

    private static List<Integer> permutation(int size, Random random) {
        List<Integer> order = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            order.add(i);
        }
        Collections.shuffle(order, random);
        return order;
    }

    private static final class Cell {
        final Point point;
        final Parameter parameter;
        final Column column;
        final List<Cell> slice;
        final BitSet affected;
        int stratum;
        double jitter;

        Cell(Point point, Parameter parameter, Column column, List<Cell> slice) {
            this.point = point;
            this.parameter = parameter;
            this.column = column;
            this.slice = slice;
            this.affected = point.constraints.byName.getOrDefault(parameter.getName(), NO_CONSTRAINTS);
        }

        void assign(int next) {
            stratum = next;
            column.owners[next] = this;
        }

        void redraw(Random random) {
            jitter = random.nextDouble();
            map(random);
        }

        void map(Random random) {
            double u = (stratum + jitter) / column.owners.length;
            point.values.map(parameter, Math.min(u, Math.nextDown(1.0)), random);
        }

        SavedCell save() {
            String name = parameter.getName();
            boolean[] results = new boolean[affected.cardinality()];
            int next = 0;
            for (int i = affected.nextSetBit(0); i >= 0; i = affected.nextSetBit(i + 1)) {
                results[next++] = point.satisfied[i];
            }
            return new SavedCell(this, stratum, point.values.csv.get(name), point.values.numeric.get(name), results);
        }

        Cell partner(Random random) {
            // The local slice and the current block intersect only at this cell.
            int local = slice.size() - 1;
            int m = column.slices.size();
            int choices = local + m - 1;
            if (choices == 0) {
                return null;
            }
            int pick = random.nextInt(choices);
            if (pick < local) {
                return slice.get(pick < point.index ? pick : pick + 1);
            }
            int offset = pick - local;
            int start = stratum / m * m;
            return column.owners[start + (offset < stratum % m ? offset : offset + 1)];
        }
    }

    // Only stratified cells swap. Their mapping is deterministic and jitter stays with the cell.
    private record SavedCell(Cell cell, int stratum, String csv, Double numeric, boolean[] results) {
        void restore() {
            cell.assign(stratum);
            String name = cell.parameter.getName();
            cell.point.values.csv.put(name, csv);
            if (numeric != null) {
                cell.point.values.numeric.put(name, numeric);
            }
            int next = 0;
            for (int i = cell.affected.nextSetBit(0); i >= 0; i = cell.affected.nextSetBit(i + 1)) {
                cell.point.satisfied[i] = results[next++];
            }
        }
    }

    private static final BitSet NO_CONSTRAINTS = new BitSet();
    private final boolean incremental;
    private final Random random;
    private final SamplingOptions options;
    private final Map<ParameterId, Column> columns = new LinkedHashMap<>();
    private final List<List<Point>> slices = new ArrayList<>();
    private final List<Map<String, Parameter>> parameters = new ArrayList<>();
    private long evaluations;

    private SlicedLatinHypercube(SamplingOptions options, Random random, boolean incremental) {
        this.incremental = incremental;
        this.random = Objects.requireNonNull(random);
        this.options = Objects.requireNonNull(options);
    }

    public static Result generate(List<Slice> inputs, SamplingOptions options, Random random) {
        return generate(inputs, options, random, true);
    }

    // Package-private reference mode for seeded comparisons against full evaluation.
    static Result generate(List<Slice> inputs, SamplingOptions options, Random random, boolean incremental) {
        return new SlicedLatinHypercube(options, random, incremental).run(inputs);
    }

    private Result run(List<Slice> inputs) {
        int k = inputs.isEmpty() ? 0 : inputs.get(0).size();
        for (Slice input : inputs) {
            if (input.size() != k) {
                throw new IllegalArgumentException("All slices must have the same size.");
            }
            prepare(input);
        }
        for (Column column : columns.values()) {
            column.design(k, random);
        }
        evaluateDesign();
        int rejected = failures();
        int remaining = rejected;
        for (int t = 0; t < options.repairRounds() && remaining > 0; t++) {
            repairPairings();
            remaining = failures();
        }
        int paired = rejected - remaining;
        for (List<Point> slice : slices) {
            for (Point point : slice) {
                repairBySwapping(point);
            }
        }
        int afterSwaps = failures();
        if (options.fallback() == Fallback.RESAMPLE) {
            resample();
        }

        List<List<Map<String, String>>> output = new ArrayList<>();
        List<SamplingReport.Shortfall> shortfalls = new ArrayList<>();
        int accepted = 0;
        for (int i = 0; i < slices.size(); i++) {
            var rows = slices.get(i).stream().filter(Point::feasible)
                    .map(point -> point.values.csv).toList();
            output.add(rows);
            accepted += rows.size();
            if (rows.size() < k) {
                shortfalls.add(new SamplingReport.Shortfall(inputs.get(i).name(), k, rows.size()));
            }
        }
        int total = Math.multiplyExact(k, inputs.size());
        int skipped = total - accepted;
        return new Result(output, new SamplingReport(total, accepted, rejected, evaluations, options.fallback(),
                paired, remaining - afterSwaps, afterSwaps - skipped, skipped, shortfalls));
    }

    private void prepare(Slice input) {
        Map<String, Parameter> byName = new LinkedHashMap<>();
        Set<String> numeric = new LinkedHashSet<>();
        for (Parameter parameter : input.parameters()) {
            byName.put(parameter.getName(), parameter);
            switch (SampleValues.type(parameter)) {
                case "int", "float", "double", "boolean", "distribution" -> numeric.add(parameter.getName());
                default -> { /* Not available in numeric expressions. */ }
            }
        }
        parameters.add(byName);
        List<ConstraintEvaluator.Compiled> constraints = new ArrayList<>();
        var evaluator = new ConstraintEvaluator();
        for (String expression : input.constraints()) {
            constraints.add(evaluator.compile(expression, input.sourceTexts().getOrDefault(expression, expression), numeric));
        }
        Constraints index = new Constraints(constraints);
        List<Point> points = new ArrayList<>(input.size());
        for (int i = 0; i < input.size(); i++) {
            points.add(new Point(index, i));
        }
        slices.add(points);
        for (Parameter parameter : input.parameters()) {
            if (SampleValues.stratified(parameter)) {
                String name = parameter.getName();
                ParameterId id = input.identities().getOrDefault(name, new ParameterId(List.of(), name));
                Column column = columns.computeIfAbsent(id, ignored -> new Column());
                List<Cell> local = new ArrayList<>();
                column.slices.add(local);
                for (Point point : points) {
                    Cell cell = new Cell(point, parameter, column, local);
                    local.add(cell);
                    point.cells.put(name, cell);
                }
            }
        }
    }

    private void evaluateDesign() {
        for (int i = 0; i < slices.size(); i++) {
            for (Point point : slices.get(i)) {
                for (Parameter parameter : parameters.get(i).values()) {
                    if (!point.cells.containsKey(parameter.getName())) {
                        point.values.map(parameter, 0, random);
                    }
                }
                if (point.constraints.all.isEmpty()) {
                    evaluations++; // An unconstrained row has one implicit acceptance check.
                }
                evaluate(point, point.constraints.all);
            }
        }
    }

    private void evaluate(Point point, BitSet selected) {
        for (int i = selected.nextSetBit(0); i >= 0; i = selected.nextSetBit(i + 1)) {
            point.satisfied[i] = point.constraints.compiled.get(i).matches(point.values.numeric);
            evaluations++;
        }
    }

    private int failures() {
        return (int) slices.stream().flatMap(List::stream).filter(point -> !point.feasible()).count();
    }

    private void repairPairings() {
        for (List<Point> slice : slices) {
            List<Point> rejected = slice.stream().filter(point -> !point.feasible()).toList();
            if (rejected.isEmpty()) {
                continue;
            }
            for (String name : rejected.get(0).cells.keySet()) {
                List<Integer> strata = new ArrayList<>();
                for (Point point : rejected) {
                    strata.add(point.cells.get(name).stratum);
                }
                Collections.shuffle(strata, random);
                for (int i = 0; i < rejected.size(); i++) {
                    Cell cell = rejected.get(i).cells.get(name);
                    cell.assign(strata.get(i));
                }
            }
            for (Point point : rejected) {
                for (Cell cell : point.cells.values()) {
                    cell.redraw(random);
                }
                evaluate(point, point.constraints.all);
            }
        }
    }

    private void repairBySwapping(Point point) {
        if (point.feasible() || options.swapAttempts() == 0) {
            return;
        }
        // Every unsuccessful attempt restores the same broken dimensions in the same order.
        var dimensions = point.broken().stream().map(point.cells::get).filter(Objects::nonNull).toList();
        if (dimensions.isEmpty()) {
            return;
        }
        for (int r = 0; r < options.swapAttempts() && !point.feasible(); r++) {
            Cell first = dimensions.get(random.nextInt(dimensions.size()));
            Cell second = first.partner(random);
            if (second == null) {
                continue;
            }
            if (!incremental) {
                swapAndEvaluateBoth(first, second);
                if (!point.feasible() || !second.point.feasible()) {
                    swapAndEvaluateBoth(first, second);
                }
                continue;
            }
            SavedCell beforeFirst = first.save();
            SavedCell beforeSecond = second.save();
            swap(first, second);
            evaluate(point, first.affected);
            if (point.feasible()) {
                evaluate(second.point, second.affected);
                if (second.point.feasible()) {
                    return;
                }
            }
            beforeFirst.restore();
            beforeSecond.restore();
        }
    }

    private void swapAndEvaluateBoth(Cell first, Cell second) {
        swap(first, second);
        evaluate(first.point, first.point.constraints.all);
        evaluate(second.point, second.point.constraints.all);
    }

    private void swap(Cell first, Cell second) {
        int stratum = first.stratum;
        first.assign(second.stratum);
        second.assign(stratum);
        first.map(random);
        second.map(random);
    }

    private void resample() {
        for (int i = 0; i < slices.size(); i++) {
            for (Point point : slices.get(i)) {
                for (int attempt = 0; !point.feasible() && attempt < options.attemptFactor(); attempt++) {
                    BitSet affected = new BitSet();
                    for (String name : point.broken()) {
                        point.values.map(parameters.get(i).get(name), random.nextDouble(), random);
                        affected.or(point.constraints.byName.get(name));
                    }
                    evaluate(point, incremental ? affected : point.constraints.all);
                }
            }
        }
    }
}
