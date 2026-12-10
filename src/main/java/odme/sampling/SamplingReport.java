package odme.sampling;

/** Attempts count evaluated candidates, excluding unused points at the end of a batch. */
public record SamplingReport(int requested, int accepted, int rejected, int attempts, Fallback fallback) {
}
