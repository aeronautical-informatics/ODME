package odme.odmeeditor;

/** All requests and completions pass through the editor thread, even when workers finish out of order. */
final class TraceRefresh {
    private long revision;

    long begin() { return ++revision; }

    void publish(long request, Runnable apply) {
        if (request == revision) apply.run();
    }
}
