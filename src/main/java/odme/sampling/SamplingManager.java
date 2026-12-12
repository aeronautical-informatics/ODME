package odme.sampling;

import odme.sampling.model.Parameter;
import odme.sampling.model.Scenario;

import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

/**
 * Orchestrates constrained Latin Hypercube Sampling and CSV export.
 */
public class SamplingManager {

    private static final java.security.SecureRandom SEEDS = new java.security.SecureRandom();
    private final ScenarioParser parser = new ScenarioParser();
    private final long seed;
    private final Random random;
    private final CurrentModelScenarioBuilder currentModelBuilder = new CurrentModelScenarioBuilder();

    public SamplingManager() {
        this(SEEDS.nextLong());
    }

    public SamplingManager(long seed) {
        this.seed = seed;
        random = new Random(seed);
    }

    public long getSeed() {
        return seed;
    }

    public void generateSamples(String yamlFilePath, int numberOfSamples, String outputCsvPath) throws Exception {
        generateSamples(yamlFilePath, numberOfSamples, outputCsvPath, SamplingOptions.DEFAULT);
    }

    public SamplingResult generateSamples(String yamlFilePath, int numberOfSamples, String outputCsvPath,
            SamplingOptions options) throws Exception {
        return export(parser.parse(yamlFilePath), numberOfSamples, outputCsvPath, true, options);
    }

    public void generateSamplesforDomainModel(String yamlFilePath, int numberOfSamples, String outputCsvPath) throws Exception {
        generateSamplesforDomainModel(yamlFilePath, numberOfSamples, outputCsvPath, SamplingOptions.DEFAULT);
    }

    public SamplingResult generateSamplesforDomainModel(String yamlFilePath, int numberOfSamples, String outputCsvPath,
            SamplingOptions options) throws Exception {
        return export(parser.parse(yamlFilePath), numberOfSamples, outputCsvPath, false, options);
    }

    public void generateSamplesForCurrentModel(int numberOfSamples, String outputCsvPath) throws Exception {
        generateSamplesForCurrentModel(numberOfSamples, outputCsvPath, SamplingOptions.DEFAULT);
    }

    public SamplingResult generateSamplesForCurrentModel(int numberOfSamples, String outputCsvPath,
            SamplingOptions options) throws Exception {
        return export(currentModelBuilder.buildFromCurrentContext(), numberOfSamples, outputCsvPath, false, options);
    }

    void generateSamplesForCurrentModel(Path workingDir, String modelName, int numberOfSamples, String outputCsvPath) throws Exception {
        generateSamplesForCurrentModel(workingDir, modelName, numberOfSamples, outputCsvPath, SamplingOptions.DEFAULT);
    }

    SamplingResult generateSamplesForCurrentModel(Path workingDir, String modelName, int numberOfSamples, String outputCsvPath,
            SamplingOptions options) throws Exception {
        return export(currentModelBuilder.build(workingDir, modelName), numberOfSamples, outputCsvPath, false, options);
    }

    private SamplingResult export(Scenario scenario, int count, String path, boolean includeDistributions,
                                  SamplingOptions options) throws Exception {
        SamplingResult result = generateSampleRows(scenario, count, includeDistributions, options);
        writeToCsv(result.rows(), outputParameters(scenario, includeDistributions), path);
        return result;
    }

    private List<Parameter> outputParameters(Scenario scenario, boolean includeDistributions) {
        return scenario.getParameters().stream()
                .filter(parameter -> includeDistributions || !"distribution".equals(SampleValues.type(parameter))).toList();
    }

    public List<Map<String, String>> generateSampleRows(Scenario scenario, int numberOfSamples,
                                                        boolean includeDistributionParameters) throws Exception {
        return new ArrayList<>(generateSampleRows(scenario, numberOfSamples, includeDistributionParameters,
                SamplingOptions.DEFAULT).rows());
    }

    public SamplingResult generateSampleRows(Scenario scenario, int numberOfSamples,
                                             boolean includeDistributionParameters, SamplingOptions options) {
        List<Parameter> parameters = outputParameters(scenario, includeDistributionParameters);
        var slice = new SlicedLatinHypercube.Slice("Current model", scenario, parameters, Map.of(), numberOfSamples);
        var result = SlicedLatinHypercube.generate(List.of(slice), options, random);
        if (parameters.isEmpty()) {
            throw new IllegalStateException("No sampleable or exportable parameters were found.");
        }
        return new SamplingResult(result.rows().get(0), result.report());
    }

    private void writeToCsv(List<Map<String, String>> samples, List<Parameter> outputParameters, String outputCsvPath)
            throws IOException {
        try (PrintWriter writer = new PrintWriter(new FileWriter(outputCsvPath, StandardCharsets.UTF_8))) {
            List<String> headers = outputParameters.stream()
                    .map(Parameter::getName)
                    .collect(Collectors.toList());
            writer.println(String.join(",", headers));

            for (Map<String, String> sample : samples) {
                List<String> row = outputParameters.stream()
                        .map(parameter -> escapeCsv(sample.getOrDefault(parameter.getName(), "")))
                        .collect(Collectors.toList());
                writer.println(String.join(",", row));
            }
        }
    }

    private String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
