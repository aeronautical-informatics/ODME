package odme.sampling;

import java.util.List;

/**
 * Rejected counts initial failures. Attempts counts individual constraint evaluations across
 * design, repair and fallback. An unconstrained row counts as one implicit acceptance check.
 */
public record SamplingReport(int requested, int accepted, int rejected, long attempts, Fallback fallback,
                             int repairedByPairing, int repairedBySwapping, int resampled, int skipped,
                             List<Shortfall> shortfalls) {
    public record Shortfall(String combination, int requested, int accepted) {}

    public SamplingReport {
        shortfalls = List.copyOf(shortfalls);
    }

    public SamplingReport(int requested, int accepted, int rejected, int attempts, Fallback fallback) {
        this(requested, accepted, rejected, attempts, fallback, 0, 0, 0, requested - accepted, List.of());
    }

    public String repairSummary() {
        return "Initially rejected: " + rejected + "\nRepaired by re-pairing: " + repairedByPairing
                + "\nRepaired by swapping: " + repairedBySwapping + "\nResampled successfully: " + resampled
                + "\nSkipped: " + skipped;
    }
}
