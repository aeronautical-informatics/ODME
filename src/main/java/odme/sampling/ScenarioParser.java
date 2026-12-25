package odme.sampling;

import odme.sampling.model.Parameter;
import odme.sampling.model.Scenario;
import org.yaml.snakeyaml.Yaml;

import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Parses a scenario .yaml file into a {@link Scenario} object.
 * Supports hierarchical YAML structures, categorical parameters, numerical
 * parameters with min/max, distribution parameters, and HasConstraint blocks.
 */
public class ScenarioParser {

    @SuppressWarnings("unchecked")
    public Scenario parse(String yamlFilePath) throws FileNotFoundException {
        Yaml yaml = new Yaml();
        try (InputStream inputStream = new FileInputStream(yamlFilePath)) {
            Object loaded = yaml.load(inputStream);

            if (!(loaded instanceof Map)) {
                Scenario empty = new Scenario();
                empty.setParameters(new ArrayList<>());
                return empty;
            }

            Map<String, Object> data = (Map<String, Object>) loaded;
            String rootKey = data.containsKey("Scenario") ? "Scenario" :
                    (data.isEmpty() ? null : data.entrySet().iterator().next().getKey());

            Scenario scenario = new Scenario();
            scenario.setParameters(new ArrayList<>());

            if (rootKey == null) return scenario;

            Object rootValue = data.get(rootKey);
            Map<String, Object> scenarioData;
            if (rootValue instanceof Map) {
                scenarioData = (Map<String, Object>) rootValue;
            } else {
                scenarioData = new LinkedHashMap<>();
            }

            // Remove annotations before deciding whether a node is a categorical option.
            readMetadata(scenarioData, scenario.getConstraint());
            for (Map.Entry<String, Object> entry : scenarioData.entrySet()) {
                parseEntity(entry.getKey(), entry.getValue(), scenario);
            }

            return scenario;

        } catch (IOException e) {
            throw new RuntimeException("Failed to read YAML file: " + yamlFilePath, e);
        }
    }

    private void readMetadata(Object node, List<String> constraints) {
        if (node instanceof Map<?, ?> map) {
            if (map.containsKey("HasConstraint")) {
                readConstraints(map.remove("HasConstraint"), constraints);
            }
            map.remove("HasSpecialization");
            map.remove("HasBehavior");
            for (Object child : map.values()) {
                readMetadata(child, constraints);
            }
        } else if (node instanceof List<?> list) {
            for (Object item : list) {
                readMetadata(item, constraints);
            }
        }
    }

    private void readConstraints(Object block, List<String> constraints) {
        if (!(block instanceof Map<?, ?> entries) || entries.isEmpty()) {
            throw new IllegalArgumentException("HasConstraint must contain IntraConstraint or InterConstraint.");
        }
        for (var entry : entries.entrySet()) {
            Object key = entry.getKey();
            if (!"IntraConstraint".equals(key) && !"InterConstraint".equals(key)) {
                throw new IllegalArgumentException("Unknown HasConstraint key: " + key);
            }
            Object value = entry.getValue();
            if (value instanceof List<?> list && !list.isEmpty()) {
                for (Object item : list) {
                    constraints.add(constraintText(key, item));
                }
            } else {
                constraints.add(constraintText(key, value));
            }
        }
    }

    private String constraintText(Object key, Object value) {
        if (value instanceof String text && !text.isBlank()) {
            return text;
        }
        throw new IllegalArgumentException("HasConstraint." + key + " requires text or a nonempty list of texts.");
    }

    @SuppressWarnings("unchecked")
    private void parseEntity(String entityName, Object entityValue, Scenario scenario) {
        if (entityValue == null) return;

        if (entityValue instanceof List) {
            for (Object item : (List<?>) entityValue) {
                if (item instanceof Map) {
                    Map<String, Object> paramMap = (Map<String, Object>) item;
                    if (!paramMap.isEmpty()) {
                        Map.Entry<String, Object> firstEntry = paramMap.entrySet().iterator().next();
                        parseParameter(entityName, firstEntry.getKey(), firstEntry.getValue(), scenario);
                    }
                }
            }
            return;
        }

        if (entityValue instanceof Map) {
            Map<String, Object> map = nodeContents((Map<String, Object>) entityValue);

            // Check if all values are null/empty-map → treat as a categorical parameter
            boolean allNullOrEmpty = true;
            for (Object v : map.values()) {
                if (!isEmptyOption(v)) {
                    allNullOrEmpty = false;
                    break;
                }
            }
            if (allNullOrEmpty && !map.isEmpty()) {
                Parameter p = new Parameter();
                p.setName(entityName);
                p.setType("categorical");
                p.setOptions(new ArrayList<>(map.keySet()));
                scenario.getParameters().add(p);
                return;
            }

            for (Map.Entry<String, Object> e : map.entrySet()) {
                String subKey = e.getKey();
                Object subVal = e.getValue();
                if (subVal == null) continue;

                if (subVal instanceof Map) {
                    Map<String, Object> subMap = nodeContents((Map<String, Object>) subVal);
                    if (isParameterDetailMap(subMap)) {
                        parseParameter(entityName, subKey, subMap, scenario);
                    } else {
                        boolean subAllNullOrEmpty = true;
                        for (Object vv : subMap.values()) {
                            if (!isEmptyOption(vv)) {
                                subAllNullOrEmpty = false;
                                break;
                            }
                        }
                        if (subAllNullOrEmpty && !subMap.isEmpty()) {
                            Parameter p = new Parameter();
                            p.setName(entityName + "_" + subKey);
                            p.setType("categorical");
                            p.setOptions(new ArrayList<>(subMap.keySet()));
                            scenario.getParameters().add(p);
                        } else {
                            parseEntity(entityName + "_" + subKey, subMap, scenario);
                        }
                    }
                } else if (subVal instanceof List) {
                    parseEntity(entityName + "_" + subKey, subVal, scenario);
                }
            }
        }
    }

    private Map<String, Object> nodeContents(Map<String, Object> source) {
        Map<String, Object> contents = new LinkedHashMap<>(source);
        contents.entrySet().removeIf(entry -> isScalarComment(entry.getKey(), entry.getValue()));
        return contents;
    }

    private boolean isScalarComment(String key, Object value) {
        return "comment".equals(key)
                && (value instanceof String || value instanceof Number || value instanceof Boolean);
    }

    private boolean isEmptyOption(Object value) {
        return value == null || value instanceof Map<?, ?> map && map.entrySet().stream()
                .allMatch(entry -> isScalarComment(String.valueOf(entry.getKey()), entry.getValue()));
    }

    private boolean isParameterDetailMap(Map<String, Object> map) {
        if (map == null || map.isEmpty()) return false;
        Set<String> indicatorKeys = new HashSet<>(Arrays.asList(
                "type", "min", "max", "options", "IntraConstraint", "InterConstraint",
                "distributionName", "distributionDetails"));
        for (String key : map.keySet()) {
            if (indicatorKeys.contains(key)) return true;
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private void parseParameter(String entityName, String paramKey, Object paramValue, Scenario scenario) {
        if (paramValue instanceof Map) {
            Map<String, Object> details = (Map<String, Object>) paramValue;

            Object optionsObj = details.get("options");
            if (optionsObj instanceof List) {
                Parameter param = new Parameter();
                param.setName(entityName + "_" + paramKey);
                param.setType("categorical");
                param.setOptions(new ArrayList<>((List<String>) optionsObj));
                scenario.getParameters().add(param);
                return;
            }

            Parameter param = new Parameter();
            param.setName(entityName + "_" + paramKey);

            Object typeObj = details.get("type");
            param.setType(typeObj instanceof String ? (String) typeObj : "numerical");

            Object minVal = details.get("min");
            if (minVal instanceof Number) {
                param.setMin(((Number) minVal).doubleValue());
            } else if (minVal instanceof String) {
                try { param.setMin(Double.parseDouble((String) minVal)); } catch (NumberFormatException ignored) {}
            }

            Object maxVal = details.get("max");
            if (maxVal instanceof Number) {
                param.setMax(((Number) maxVal).doubleValue());
            } else if (maxVal instanceof String) {
                try { param.setMax(Double.parseDouble((String) maxVal)); } catch (NumberFormatException ignored) {}
            }

            Object distName = details.get("distributionName");
            if (distName instanceof String) param.setDistributionName((String) distName);

            Object distDetails = details.get("distributionDetails");
            if (distDetails instanceof String) param.setDistributionDetails((String) distDetails);

            scenario.getParameters().add(param);
        }
    }
}
