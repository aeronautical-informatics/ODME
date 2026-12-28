package odme.odmeeditor;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.Multimap;
import odme.core.EditorContext;
import odme.core.XmlJTree;
import odme.domain.coverage.ParameterCoverageMapAnalyzer;
import odme.sampling.CurrentModelScenarioBuilder;
import odme.sampling.model.Parameter;

import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class StructuralCoverageSupport {

    private static final int MAX_UNIFORM_BINS = 10_000;

    private static final Pattern CUSTOM_BIN_PATTERN =
            Pattern.compile("^\\s*([-+]?\\d*\\.?\\d+)\\s*-\\s*([-+]?\\d*\\.?\\d+)\\s*$");
    private static final String AUTO_GENERATED_REMARKS_PREFIX =
            "Automatically generated specialization combination:";

    private StructuralCoverageSupport() {
    }

    static CoverageContext loadCoverageContext(List<String[]> scenarioRows) throws Exception {
        String projectName = EditorContext.getInstance().getProjName();
        Path projectDirectory = Path.of(EditorContext.getInstance().getFileLocation(), projectName);
        return loadCoverageContext(projectName, projectDirectory, scenarioRows);
    }

    static CoverageContext loadCoverageContext(String projectName, Path projectDirectory, List<String[]> scenarioRows)
            throws Exception {
        Path projectTreePath = projectDirectory.resolve(projectName + ".xml");

        if (!Files.exists(projectTreePath)) {
            throw new IOException("Domain model not found: " + projectTreePath);
        }

        var root = (DefaultMutableTreeNode) XmlJTree.readModel(projectTreePath.toString()).getRoot();
        Multimap<TreePath, String> domainVariables = readSerializedMultimap(projectDirectory.resolve(projectName + ".ssdvar").toFile());

        CurrentModelScenarioBuilder builder = new CurrentModelScenarioBuilder();
        CurrentModelScenarioBuilder.SamplingModel samplingModel =
                builder.buildFromMetadata(domainVariables, ArrayListMultimap.create());

        List<ParameterDefinition> parameterDefinitions = buildParameterDefinitions(samplingModel.bindings());
        List<StructuralOption> structuralOptions = new ArrayList<>();
        collectStructuralOptions(root, new ArrayList<>(), structuralOptions);
        List<ScenarioReference> scenarioReferences = buildScenarioReferences(scenarioRows);

        return new CoverageContext(projectName, projectDirectory, parameterDefinitions, structuralOptions, scenarioReferences);
    }

    static List<ParameterSelectionRow> defaultSelectionRows(CoverageContext context) {
        List<ParameterSelectionRow> rows = new ArrayList<>();
        for (ParameterDefinition definition : context.parameterDefinitions()) {
            rows.add(new ParameterSelectionRow(
                    definition.id(),
                    definition.pathDisplay(),
                    definition.variableName(),
                    definition.type(),
                    definition.min(),
                    definition.max(),
                    formatNumber(defaultBinSize(definition)),
                    ""
            ));
        }
        return rows;
    }

    static CoverageReport analyze(CoverageContext context, List<ParameterSelectionRow> selectionRows) {
        return analyze(context, selectionRows, snapshots(context));
    }

    static List<ScenarioSnapshot> snapshots(CoverageContext context) {
        return loadScenarioSnapshots(context.projectDirectory(), context.projectName(), context.scenarioReferences());
    }

    static CoverageReport analyze(CoverageContext context, List<ParameterSelectionRow> selectionRows,
                                  List<ScenarioSnapshot> scenarios) {
        Map<String, ParameterSelectionRow> selectionsById = new LinkedHashMap<>();
        for (ParameterSelectionRow row : selectionRows) {
            selectionsById.put(row.parameterId(), row);
        }

        List<StructuralCoverageResult> structuralResults = new ArrayList<>();
        int coveredStructural = 0;
        for (StructuralOption option : context.structuralOptions()) {
            boolean covered = scenarios.stream().anyMatch(scenario ->
                    scenario.selectedStructuralKeys().contains(option.key())
                            || intersects(scenario.treePathVariants(), option.coveragePathVariants()));
            if (covered) {
                coveredStructural++;
            }
            structuralResults.add(new StructuralCoverageResult(
                    option.decisionNode(),
                    option.optionLabel(),
                    option.pathDisplay(),
                    covered
            ));
        }

        List<ParameterCoverageResult> parameterResults = new ArrayList<>();
        int totalBins = 0;
        int coveredBins = 0;
        for (ParameterDefinition definition : context.parameterDefinitions()) {
            ParameterSelectionRow row = selectionsById.get(definition.id());
            List<CoverageBin> bins = buildBins(definition, row);

            List<Double> matchingValues = new ArrayList<>();
            for (ScenarioSnapshot scenario : scenarios) {
                for (ScenarioVariableValue value : scenario.variableValues()) {
                    if (!definition.variableName().equals(value.variableName())) {
                        continue;
                    }
                    if (!intersects(definition.coveragePathVariants(), value.pathVariants())) {
                        continue;
                    }
                    matchingValues.add(value.numericValue());
                }
            }

            List<String> coveredLabels = new ArrayList<>();
            List<String> uncoveredLabels = new ArrayList<>();
            for (CoverageBin bin : bins) {
                String label = bin.label("int".equals(definition.type()));
                boolean covered = bin.matchesAny(matchingValues);
                if (covered) {
                    coveredLabels.add(label);
                    coveredBins++;
                } else {
                    uncoveredLabels.add(label);
                }
                totalBins++;
            }

            parameterResults.add(new ParameterCoverageResult(
                    definition.pathDisplay(),
                    definition.variableName(),
                    definition.type(),
                    definition.min(),
                    definition.max(),
                    bins.size(),
                    coveredLabels.size(),
                    percentage(coveredLabels.size(), bins.size()),
                    String.join("; ", coveredLabels),
                    String.join("; ", uncoveredLabels)
            ));
        }

        double structuralCoverage = percentage(coveredStructural, structuralResults.size());
        double parameterCoverage = percentage(coveredBins, totalBins);
        double overallCoveragePercent = overallCoverage(
                structuralCoverage, structuralResults.size(), parameterCoverage, totalBins);

        return new CoverageReport(
                context.projectName(),
                scenarios.size(),
                structuralResults.size(),
                coveredStructural,
                structuralCoverage,
                totalBins,
                coveredBins,
                parameterCoverage,
                overallCoveragePercent,
                structuralResults,
                parameterResults
        );
    }

    static ParameterCoverageMapAnalyzer.Result analyzeCoverageMap(
            CoverageContext context,
            ParameterDefinition definition,
            List<Double> regionEdges,
            ParameterCoverageMapAnalyzer.Kernel kernel,
            double bandwidth,
            double adequacyTarget,
            double coldThreshold,
            ParameterCoverageMapAnalyzer.Weighting weighting,
            List<Double> priorityWeights) {
        List<ScenarioSnapshot> scenarios = loadScenarioSnapshots(
                context.projectDirectory(), context.projectName(), context.scenarioReferences());
        List<ParameterCoverageMapAnalyzer.Sample> samples = new ArrayList<>();
        for (ScenarioSnapshot scenario : scenarios) {
            for (ScenarioVariableValue value : scenario.variableValues()) {
                if (definition.variableName().equals(value.variableName())
                        && intersects(definition.coveragePathVariants(), value.pathVariants())) {
                    samples.add(new ParameterCoverageMapAnalyzer.Sample(scenario.scenarioName(), value.numericValue()));
                }
            }
        }
        ParameterCoverageMapAnalyzer.Configuration configuration = new ParameterCoverageMapAnalyzer.Configuration(
                definition.min(), definition.max(), regionEdges, kernel, bandwidth, adequacyTarget,
                coldThreshold, weighting, priorityWeights);
        return new ParameterCoverageMapAnalyzer().analyze(configuration, samples);
    }

    static List<Double> defaultRegionEdges(ParameterDefinition definition) {
        List<Double> edges = new ArrayList<>();
        double step = (definition.max() - definition.min()) / 5.0;
        for (int index = 0; index < 5; index++) {
            edges.add(definition.min() + index * step);
        }
        edges.add(definition.max());
        return edges;
    }

    record MapOverviewRow(ParameterDefinition definition, ParameterCoverageMapAnalyzer.Result result) { }

    static List<MapOverviewRow> analyzeAllCoverageMaps(CoverageContext context, double bandwidthFraction,
                                                       double adequacyTarget) {
        if (!Double.isFinite(bandwidthFraction) || bandwidthFraction <= 0 || bandwidthFraction > 1
                || !Double.isFinite(adequacyTarget) || adequacyTarget <= 0) {
            throw new IllegalArgumentException("Bandwidth must be 0–100% of range and adequacy must be positive.");
        }
        List<ScenarioSnapshot> scenarios = loadScenarioSnapshots(
                context.projectDirectory(), context.projectName(), context.scenarioReferences());
        List<MapOverviewRow> rows = new ArrayList<>();
        for (ParameterDefinition definition : context.parameterDefinitions()) {
            List<ParameterCoverageMapAnalyzer.Sample> samples = new ArrayList<>();
            for (ScenarioSnapshot scenario : scenarios) {
                for (ScenarioVariableValue value : scenario.variableValues()) {
                    if (definition.variableName().equals(value.variableName())
                            && intersects(definition.coveragePathVariants(), value.pathVariants())) {
                        samples.add(new ParameterCoverageMapAnalyzer.Sample(scenario.scenarioName(), value.numericValue()));
                    }
                }
            }
            var configuration = new ParameterCoverageMapAnalyzer.Configuration(
                    definition.min(), definition.max(), defaultRegionEdges(definition),
                    ParameterCoverageMapAnalyzer.Kernel.TRIANGULAR,
                    (definition.max() - definition.min()) * bandwidthFraction,
                    adequacyTarget, 0.25, ParameterCoverageMapAnalyzer.Weighting.GEOMETRIC, List.of());
            rows.add(new MapOverviewRow(definition, new ParameterCoverageMapAnalyzer().analyze(configuration, samples)));
        }
        return List.copyOf(rows);
    }

    /** Per-parameter bin counts using the same bins as the coverage estimate (analyze). */
    static List<BinMapRow> analyzeBinCoverageMaps(CoverageContext context, List<ParameterSelectionRow> selectionRows) {
        List<ScenarioSnapshot> scenarios = loadScenarioSnapshots(
                context.projectDirectory(), context.projectName(), context.scenarioReferences());
        Map<String, ParameterSelectionRow> selectionsById = new LinkedHashMap<>();
        for (ParameterSelectionRow row : selectionRows) {
            selectionsById.put(row.parameterId(), row);
        }
        List<BinMapRow> rows = new ArrayList<>();
        for (ParameterDefinition definition : context.parameterDefinitions()) {
            List<CoverageBin> bins = buildBins(definition, selectionsById.get(definition.id()));
            List<Double> values = new ArrayList<>();
            for (ScenarioSnapshot scenario : scenarios) {
                for (ScenarioVariableValue value : scenario.variableValues()) {
                    if (definition.variableName().equals(value.variableName())
                            && intersects(definition.coveragePathVariants(), value.pathVariants())) {
                        values.add(value.numericValue());
                    }
                }
            }
            int[] counts = new int[bins.size()];
            List<List<Double>> binValues = new ArrayList<>();
            for (int i = 0; i < bins.size(); i++) {
                binValues.add(new ArrayList<>());
            }
            for (Double value : values) {
                for (int i = 0; i < bins.size(); i++) {
                    if (bins.get(i).matchesAny(List.of(value))) {
                        counts[i]++;
                        binValues.get(i).add(value);
                        break;
                    }
                }
            }
            rows.add(new BinMapRow(definition, List.copyOf(bins), counts, List.copyOf(binValues), values.size()));
        }
        return List.copyOf(rows);
    }

    record BinMapRow(ParameterDefinition definition, List<CoverageBin> bins, int[] counts,
                     List<List<Double>> binValues, int sampleCount) {
        int coveredBins() {
            int covered = 0;
            for (int count : counts) {
                if (count > 0) {
                    covered++;
                }
            }
            return covered;
        }

        double coveredFraction() {
            return bins.isEmpty() ? 1.0 : (double) coveredBins() / bins.size();
        }

        String emptyBinLabels() {
            List<String> labels = new ArrayList<>();
            for (int i = 0; i < bins.size(); i++) {
                if (counts[i] == 0) {
                    labels.add(bins.get(i).label("int".equals(definition.type())));
                }
            }
            return String.join("; ", labels);
        }
    }

    static List<Double> parseRegionEdges(String rawEdges, ParameterDefinition definition) {
        if (rawEdges == null || rawEdges.isBlank()) {
            return defaultRegionEdges(definition);
        }
        List<Double> edges = new ArrayList<>();
        for (String token : rawEdges.split("[,;\\s]+")) {
            if (!token.isBlank()) {
                try {
                    edges.add(Double.parseDouble(token));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Invalid region edge for " + definition.variableName() + ": " + token);
                }
            }
        }
        return edges;
    }

    private static List<ParameterDefinition> buildParameterDefinitions(List<CurrentModelScenarioBuilder.VariableBinding> bindings) {
        List<ParameterDefinition> definitions = new ArrayList<>();
        for (CurrentModelScenarioBuilder.VariableBinding binding : bindings) {
            Parameter parameter = binding.parameter();
            if (!isNumericRangeParameter(parameter)) {
                continue;
            }

            LinkedHashSet<String> pathVariants = new LinkedHashSet<>(buildPathVariants(binding.pathSegments()));
            definitions.add(new ParameterDefinition(
                    parameter.getName(),
                    String.join(" > ", binding.pathSegments()),
                    binding.variableName(),
                    parameter.getType(),
                    parameter.getMin(),
                    parameter.getMax(),
                    pathVariants
            ));
        }
        return definitions;
    }

    private static void collectStructuralOptions(DefaultMutableTreeNode node,
                                                 List<String> parentPath,
                                                 List<StructuralOption> target) {
        String label = node.toString();
        List<String> currentPath = append(parentPath, label);

        if (isStructuralDecision(label)) {
            for (int i = 0; i < node.getChildCount(); i++) {
                DefaultMutableTreeNode child = (DefaultMutableTreeNode) node.getChildAt(i);
                List<String> childPath = append(currentPath, child.toString());
                target.add(new StructuralOption(
                        structuralKey(label, child.toString()),
                        label,
                        child.toString(),
                        String.join(" > ", childPath),
                        buildPathVariants(childPath)
                ));
            }
        }

        for (int i = 0; i < node.getChildCount(); i++) {
            collectStructuralOptions((DefaultMutableTreeNode) node.getChildAt(i), currentPath, target);
        }
    }

    private static List<ScenarioReference> buildScenarioReferences(List<String[]> scenarioRows) {
        List<ScenarioReference> references = new ArrayList<>();
        for (String[] row : scenarioRows) {
            if (row == null || row.length == 0) {
                continue;
            }
            String scenarioName = row[0];
            if (scenarioName == null || scenarioName.isBlank() || "InitScenario".equals(scenarioName)) {
                continue;
            }
            String remarks = row.length > 2 ? row[2] : "";
            references.add(new ScenarioReference(
                    scenarioName,
                    parseSelectedStructuralKeys(remarks)
            ));
        }
        return references;
    }

    private static List<ScenarioSnapshot> loadScenarioSnapshots(Path projectDirectory,
                                                               String projectName,
                                                               List<ScenarioReference> scenarioReferences) {
        List<ScenarioSnapshot> scenarios = new ArrayList<>();
        for (ScenarioReference reference : scenarioReferences) {
            if (reference == null || reference.scenarioName() == null || reference.scenarioName().isBlank()) {
                continue;
            }

            Path scenarioDirectory = projectDirectory.resolve(reference.scenarioName());
            if (!Files.isDirectory(scenarioDirectory)) {
                continue;
            }

            LinkedHashSet<String> pathVariants = new LinkedHashSet<>();
            if (reference.selectedStructuralKeys().isEmpty()) {
                Path scenarioTreePath = scenarioDirectory.resolve(projectName + ".xml");
                if (Files.exists(scenarioTreePath)) {
                    try {
                        var root = (DefaultMutableTreeNode) XmlJTree.readModel(scenarioTreePath.toString()).getRoot();
                        collectScenarioPathVariants(root, new ArrayList<>(), pathVariants);
                    } catch (Exception ignored) {
                        // Keep coverage estimation resilient for partially generated/manual scenarios.
                    }
                }
            }

            Multimap<TreePath, String> scenarioVariables;
            try {
                scenarioVariables = readSerializedMultimap(scenarioDirectory.resolve(projectName + ".ssdvar").toFile());
            } catch (IOException | ClassNotFoundException ex) {
                continue;
            }

            List<ScenarioVariableValue> values = new ArrayList<>();
            for (Map.Entry<TreePath, Collection<String>> entry : scenarioVariables.asMap().entrySet()) {
                Set<String> variants = buildPathVariants(toSegments(entry.getKey()));
                for (String rawVariable : entry.getValue()) {
                    ScenarioVariableValue value = toScenarioVariableValue(rawVariable, variants);
                    if (value != null) {
                        values.add(value);
                    }
                }
            }

            scenarios.add(new ScenarioSnapshot(reference.scenarioName(), reference.selectedStructuralKeys(), pathVariants, values));
        }
        return scenarios;
    }

    private static void collectScenarioPathVariants(DefaultMutableTreeNode node,
                                                    List<String> parentPath,
                                                    Set<String> target) {
        List<String> currentPath = append(parentPath, node.toString());
        target.addAll(buildPathVariants(currentPath));
        for (int i = 0; i < node.getChildCount(); i++) {
            collectScenarioPathVariants((DefaultMutableTreeNode) node.getChildAt(i), currentPath, target);
        }
    }

    private static ScenarioVariableValue toScenarioVariableValue(String rawVariable, Set<String> pathVariants) {
        if (rawVariable == null || rawVariable.isBlank()) {
            return null;
        }

        String[] parts = rawVariable.split(",", -1);
        if (parts.length < 3) {
            return null;
        }

        String type = parts[1].trim().toLowerCase(Locale.ROOT);
        if (!isNumericType(type)) {
            return null;
        }

        try {
            return new ScenarioVariableValue(parts[0].trim(), pathVariants, Double.parseDouble(parts[2].trim()));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static Set<String> parseSelectedStructuralKeys(String remarks) {
        if (remarks == null || remarks.isBlank()) {
            return Collections.emptySet();
        }

        String trimmed = remarks.trim();
        int prefixIndex = trimmed.indexOf(AUTO_GENERATED_REMARKS_PREFIX);
        if (prefixIndex < 0) {
            return Collections.emptySet();
        }

        String selections = trimmed.substring(prefixIndex + AUTO_GENERATED_REMARKS_PREFIX.length()).trim();
        int sampleIndex = selections.indexOf(" Variable sample ");
        if (sampleIndex >= 0) {
            selections = selections.substring(0, sampleIndex).trim();
        }

        LinkedHashSet<String> keys = new LinkedHashSet<>();
        for (String token : selections.split(";")) {
            String selection = token == null ? "" : token.trim();
            if (selection.isEmpty()) {
                continue;
            }

            int separatorIndex = selection.indexOf('=');
            if (separatorIndex <= 0 || separatorIndex >= selection.length() - 1) {
                continue;
            }

            String decisionNode = selection.substring(0, separatorIndex).trim();
            String optionLabel = selection.substring(separatorIndex + 1).trim();
            if (!decisionNode.isEmpty() && !optionLabel.isEmpty()) {
                keys.add(structuralKey(decisionNode, optionLabel));
            }
        }
        return keys;
    }

    static List<CoverageBin> buildBins(ParameterDefinition definition, ParameterSelectionRow row) {
        if (row != null && row.customBins() != null && !row.customBins().trim().isEmpty()) {
            return parseCustomBins(definition.variableName(), row.customBins(), "int".equals(definition.type()));
        }

        String rawBinSize = row == null ? "" : row.binSize();
        double binSize;
        try {
            binSize = rawBinSize == null || rawBinSize.trim().isEmpty()
                    ? defaultBinSize(definition)
                    : Double.parseDouble(rawBinSize.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid bin size for " + definition.variableName() + ": " + rawBinSize);
        }

        if (!Double.isFinite(binSize) || binSize <= 0.0) {
            throw new IllegalArgumentException("Bin size must be positive for " + definition.variableName());
        }

        if ("int".equals(definition.type())) {
            if (!isWholeNumber(binSize)) {
                throw new IllegalArgumentException("Bin size must be a positive whole number for " + definition.variableName());
            }
            double lo = Math.ceil(definition.min());
            double hi = Math.floor(definition.max());
            if (hi < lo) {
                throw new IllegalArgumentException("No integers in range for " + definition.variableName());
            }
            double required = Math.ceil((hi - lo + 1) / binSize);
            if (!Double.isFinite(required) || required > MAX_UNIFORM_BINS) {
                throw tooManyBins();
            }
            int count = (int) required;
            List<CoverageBin> bins = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                double lower = lo + i * binSize;
                bins.add(new CoverageBin(lower, Math.min(lower + binSize - 1, hi), true));
            }
            return bins;
        }
        return buildUniformBins(definition.min(), definition.max(), binSize);
    }

    // Package-private for testing.
    static List<CoverageBin> buildUniformBins(double min, double max, double binSize) {
        if (max < min) {
            throw new IllegalArgumentException("Upper bound must be >= lower bound.");
        }

        List<CoverageBin> bins = new ArrayList<>();
        if (Double.compare(min, max) == 0) {
            bins.add(new CoverageBin(min, max, true));
            return bins;
        }

        double ratio = (max - min) / binSize;
        double tolerance = Math.max(1e-9, 1e-9 * ratio);
        double roundedCount = Math.ceil(ratio - tolerance);
        if (ratio == Double.POSITIVE_INFINITY || roundedCount > MAX_UNIFORM_BINS) {
            throw tooManyBins();
        }

        int binCount = Math.max(1, (int) roundedCount);
        double lower = min;
        for (int i = 1; i <= binCount; i++) {
            boolean last = i == binCount;
            double upper = last ? max : min + i * binSize;
            bins.add(new CoverageBin(lower, upper, last));
            lower = upper;
        }

        return bins;
    }

    private static IllegalArgumentException tooManyBins() {
        return new IllegalArgumentException("Uniform coverage bins exceed the limit of " + MAX_UNIFORM_BINS + ".");
    }

    private static boolean isWholeNumber(double value) {
        return Double.isFinite(value) && value == Math.rint(value);
    }

    private static List<CoverageBin> parseCustomBins(String variableName, String rawCustomBins, boolean integer) {
        List<CoverageBin> bins = new ArrayList<>();
        String[] tokens = rawCustomBins.split("[;\\n\\r]+");
        for (String token : tokens) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                continue;
            }

            Matcher matcher = CUSTOM_BIN_PATTERN.matcher(trimmed);
            if (!matcher.matches()) {
                throw new IllegalArgumentException(
                        "Invalid custom bin for " + variableName + ": '" + trimmed + "'. Use format 0-2;3-5");
            }

            double lower = Double.parseDouble(matcher.group(1));
            double upper = Double.parseDouble(matcher.group(2));
            if (!Double.isFinite(lower) || !Double.isFinite(upper) || upper < lower) {
                throw new IllegalArgumentException(
                        "Custom bin upper bound must be >= lower bound for " + variableName + ": '" + trimmed + "'");
            }
            if (integer && (!isWholeNumber(lower) || !isWholeNumber(upper))) {
                throw new IllegalArgumentException("Custom bin edges must be whole numbers for " + variableName);
            }
            bins.add(new CoverageBin(lower, upper, integer));
        }

        if (bins.isEmpty()) {
            throw new IllegalArgumentException("At least one custom bin is required when custom bins are provided.");
        }

        bins.sort(Comparator.comparingDouble(CoverageBin::lower));
        for (int i = 1; i < bins.size(); i++) {
            CoverageBin previous = bins.get(i - 1);
            CoverageBin current = bins.get(i);
            // Integer ranges and singleton bins include their upper edge.
            if (current.lower() < previous.upper()
                    || (current.lower() == previous.upper() && (previous.upperClosed() || current.upperClosed()))) {
                throw new IllegalArgumentException(
                        "Overlapping custom bins for " + variableName + ": " + previous.label(integer) + " and " + current.label(integer));
            }
        }

        // Once overlaps are ruled out, the last bin also has the highest upper edge.
        int lastIndex = bins.size() - 1;
        CoverageBin last = bins.get(lastIndex);
        bins.set(lastIndex, new CoverageBin(last.lower(), last.upper(), true));
        return bins;
    }

    private static double defaultBinSize(ParameterDefinition definition) {
        double range = definition.max() - definition.min();
        if (range <= 0.0) {
            return 1.0;
        }
        if ("int".equals(definition.type())) {
            double values = Math.floor(definition.max()) - Math.ceil(definition.min()) + 1;
            return values <= 10 ? 1 : Math.ceil(values / 5);
        }
        return range / 5.0;
    }

    private static boolean isNumericRangeParameter(Parameter parameter) {
        if (parameter == null || parameter.getType() == null) {
            return false;
        }
        if (!isNumericType(parameter.getType())) {
            return false;
        }
        return parameter.getMax() > parameter.getMin();
    }

    private static boolean isNumericType(String type) {
        return switch (type) {
            case "int", "float", "double", "distribution" -> true;
            default -> false;
        };
    }

    private static boolean isStructuralDecision(String label) {
        return label.endsWith("Spec") || label.endsWith("MAsp");
    }

    private static Set<String> buildPathVariants(List<String> pathSegments) {
        LinkedHashSet<String> variants = new LinkedHashSet<>();
        variants.add(pathKey(pathSegments));
        variants.add(pathKey(normalizePrunedPath(pathSegments)));
        return variants;
    }

    private static List<String> normalizePrunedPath(List<String> pathSegments) {
        List<String> normalized = new ArrayList<>();
        for (String segment : pathSegments) {
            if (segment == null) {
                continue;
            }
            if (segment.isBlank() || "start".equalsIgnoreCase(segment)) {
                continue;
            }
            if (segment.endsWith("Spec") || segment.endsWith("MAsp") || segment.endsWith("Dec")) {
                continue;
            }
            normalized.add(segment);
        }
        return normalized;
    }

    private static List<String> append(List<String> path, String label) {
        List<String> next = new ArrayList<>(path);
        next.add(label);
        return next;
    }

    private static String pathKey(List<String> pathSegments) {
        return String.join(">", pathSegments);
    }

    private static String structuralKey(String decisionNode, String optionLabel) {
        return decisionNode.trim() + "=" + optionLabel.trim();
    }

    private static List<String> toSegments(TreePath path) {
        Object[] rawSegments = path.getPath();
        List<String> segments = new ArrayList<>(rawSegments.length);
        for (Object rawSegment : rawSegments) {
            segments.add(String.valueOf(rawSegment));
        }
        return segments;
    }

    private static boolean intersects(Set<String> left, Set<String> right) {
        return !Collections.disjoint(left, right);
    }

    private static double percentage(int covered, int total) {
        return total <= 0 ? 0.0 : (covered * 100.0) / total;
    }

    static double overallCoverage(double structuralPercent, int structuralTotal,
                                  double parameterPercent, int parameterTotal) {
        if (structuralTotal > 0) {
            return parameterTotal > 0 ? (structuralPercent + parameterPercent) / 2.0 : structuralPercent;
        }
        return parameterTotal > 0 ? parameterPercent : 0.0;
    }

    private static String formatRange(double lower, double upper, boolean upperClosed) {
        return "[" + formatNumber(lower) + " - " + formatNumber(upper) + (upperClosed ? "]" : ")");
    }

    private static String formatNumber(double value) {
        if (Math.abs(value - Math.rint(value)) < 1e-9) {
            return String.format(Locale.US, "%.0f", value);
        }
        return String.format(Locale.US, "%.4f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    @SuppressWarnings("unchecked")
    private static Multimap<TreePath, String> readSerializedMultimap(File file) throws IOException, ClassNotFoundException {
        if (!file.exists()) {
            return ArrayListMultimap.create();
        }

        try (ObjectInputStream objectInputStream = new ObjectInputStream(new FileInputStream(file))) {
            return (Multimap<TreePath, String>) objectInputStream.readObject();
        }
    }

    record CoverageContext(String projectName,
                           Path projectDirectory,
                           List<ParameterDefinition> parameterDefinitions,
                           List<StructuralOption> structuralOptions,
                           List<ScenarioReference> scenarioReferences) {
    }

    record ParameterDefinition(String id,
                               String pathDisplay,
                               String variableName,
                               String type,
                               double min,
                               double max,
                               Set<String> coveragePathVariants) {
    }

    record ParameterSelectionRow(String parameterId,
                                 String pathDisplay,
                                 String variableName,
                                 String type,
                                 double min,
                                 double max,
                                 String binSize,
                                 String customBins) {
    }

    record StructuralOption(String key,
                            String decisionNode,
                            String optionLabel,
                            String pathDisplay,
                            Set<String> coveragePathVariants) {
    }

    record ScenarioReference(String scenarioName,
                             Set<String> selectedStructuralKeys) {
    }

    record ScenarioSnapshot(String scenarioName,
                            Set<String> selectedStructuralKeys,
                            Set<String> treePathVariants,
                            List<ScenarioVariableValue> variableValues) {
    }

    record ScenarioVariableValue(String variableName,
                                 Set<String> pathVariants,
                                 double numericValue) {
    }

    record CoverageBin(double lower, double upper, boolean upperClosed) {
        CoverageBin {
            upperClosed = upperClosed || lower == upper;
        }

        String label(boolean integer) {
            return integer && lower == upper ? "[" + formatNumber(lower) + "]" : label();
        }

        String label() {
            return formatRange(lower, upper, upperClosed);
        }

        boolean matchesAny(List<Double> values) {
            for (Double value : values) {
                if (value == null) {
                    continue;
                }
                if (value >= lower && (value < upper || (upperClosed && value == upper))) {
                    return true;
                }
            }
            return false;
        }
    }

    record StructuralCoverageResult(String decisionNode,
                                    String optionLabel,
                                    String pathDisplay,
                                    boolean covered) {
    }

    record ParameterCoverageResult(String pathDisplay,
                                   String variableName,
                                   String type,
                                   double min,
                                   double max,
                                   int totalBins,
                                   int coveredBins,
                                   double coveragePercent,
                                   String coveredBinLabels,
                                   String uncoveredBinLabels) {
    }

    record CoverageReport(String projectName,
                          int scenarioCount,
                          int totalStructuralOptions,
                          int coveredStructuralOptions,
                          double structuralCoveragePercent,
                          int totalParameterBins,
                          int coveredParameterBins,
                          double parameterCoveragePercent,
                          double overallCoveragePercent,
                          List<StructuralCoverageResult> structuralResults,
                          List<ParameterCoverageResult> parameterResults) {
        int uncoveredStructuralOptions() {
            return Math.max(0, totalStructuralOptions - coveredStructuralOptions);
        }

        int uncoveredParameterBins() {
            return Math.max(0, totalParameterBins - coveredParameterBins);
        }
    }
}
