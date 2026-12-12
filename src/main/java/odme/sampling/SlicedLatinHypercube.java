package odme.sampling;

import odme.sampling.model.Parameter;
import odme.sampling.model.Scenario;

import java.util.ArrayList;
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

    private static final class Point {
        final SampleValues values = new SampleValues();
        final Map<String, Cell> cells = new LinkedHashMap<>();
        final List<ConstraintEvaluator.Compiled> constraints;
        final Set<String> broken = new LinkedHashSet<>();
        final int index;
        boolean feasible;

        Point(List<ConstraintEvaluator.Compiled> constraints, int index) {
            this.constraints = constraints;
            this.index = index;
        }

        void evaluate() {
            feasible = true;
            broken.clear();
            for (var constraint : constraints) {
                if (!constraint.matches(values.numeric)) {
                    feasible = false;
                    broken.addAll(constraint.arguments().keySet());
                }
            }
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
        int stratum;
        double jitter;

        Cell(Point point, Parameter parameter, Column column, List<Cell> slice) {
            this.point = point;
            this.parameter = parameter;
            this.column = column;
            this.slice = slice;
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

    private final Random random;
    private final SamplingOptions options;
    private final Map<ParameterId, Column> columns = new LinkedHashMap<>();
    private final List<List<Point>> slices = new ArrayList<>();
    private final List<Map<String, Parameter>> parameters = new ArrayList<>();
    private long evaluations;

    private SlicedLatinHypercube(SamplingOptions options, Random random) {
        this.random = Objects.requireNonNull(random);
        this.options = Objects.requireNonNull(options);
    }

    public static Result generate(List<Slice> inputs, SamplingOptions options, Random random) {
        return new SlicedLatinHypercube(options, random).run(inputs);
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
        for (int i = 0; i < slices.size(); i++) {
            for (Point point : slices.get(i)) {
                for (Parameter parameter : parameters.get(i).values()) {
                    if (!point.cells.containsKey(parameter.getName())) {
                        point.values.map(parameter, 0, random);
                    }
                }
                evaluate(point);
            }
        }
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
            var rows = slices.get(i).stream().filter(point -> point.feasible)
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
        List<Point> points = new ArrayList<>(input.size());
        for (int i = 0; i < input.size(); i++) {
            points.add(new Point(constraints, i));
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

    private void evaluate(Point point) {
        point.evaluate();
        evaluations++;
    }

    private int failures() {
        return (int) slices.stream().flatMap(List::stream).filter(point -> !point.feasible).count();
    }

    private void repairPairings() {
        for (List<Point> slice : slices) {
            List<Point> rejected = slice.stream().filter(point -> !point.feasible).toList();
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
                evaluate(point);
            }
        }
    }

    private void repairBySwapping(Point point) {
        for (int r = 0; !point.feasible && r < options.swapAttempts(); r++) {
            var dimensions = point.broken.stream().map(point.cells::get).filter(Objects::nonNull).toList();
            if (dimensions.isEmpty()) {
                return;
            }
            Cell first = dimensions.get(random.nextInt(dimensions.size()));
            Cell second = first.partner(random);
            if (second == null) {
                continue;
            }
            swap(first, second);
            evaluate(point);
            evaluate(second.point);
            if (!point.feasible || !second.point.feasible) {
                swap(first, second);
                evaluate(point);
                evaluate(second.point);
            }
        }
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
                for (int attempt = 0; !point.feasible && attempt < options.attemptFactor(); attempt++) {
                    for (String name : point.broken) {
                        point.values.map(parameters.get(i).get(name), random.nextDouble(), random);
                    }
                    evaluate(point);
                }
            }
        }
    }
}
