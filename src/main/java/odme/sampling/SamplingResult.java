package odme.sampling;

import java.util.List;
import java.util.Map;

public record SamplingResult(List<Map<String, String>> rows, SamplingReport report) {
    public SamplingResult {
        rows = List.copyOf(rows);
    }
}
