package io.joshuasalcedo.accounting.test.simulation;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/** Times each phase of the simulation, and prints a table at the end. */
final class Benchmark {

    private static final class Phase {
        long calls;
        long nanos;
        long maxNanos;
    }

    private final Map<String, Phase> phases = new LinkedHashMap<>();
    private final long started = System.nanoTime();

    <T> T time(String phase, Supplier<T> work) {
        long start = System.nanoTime();
        try {
            return work.get();
        } finally {
            long took = System.nanoTime() - start;
            Phase p = phases.computeIfAbsent(phase, k -> new Phase());
            p.calls++;
            p.nanos += took;
            p.maxNanos = Math.max(p.maxNanos, took);
        }
    }

    void time(String phase, Runnable work) {
        time(phase, () -> {
            work.run();
            return null;
        });
    }

    String report(String title, Map<String, Object> facts) {
        StringBuilder out = new StringBuilder();
        double totalSeconds = (System.nanoTime() - started) / 1e9;
        out.append("\n==== ").append(title).append(String.format(" (%.1f s)%n", totalSeconds));
        facts.forEach((k, v) -> out.append(String.format("  %-28s %s%n", k, v)));
        out.append(String.format("%n  %-28s %10s %12s %12s %12s%n", "phase", "calls", "total s", "avg ms", "max ms"));
        phases.forEach((name, p) -> out.append(String.format("  %-28s %10d %12.2f %12.2f %12.2f%n", name, p.calls,
                p.nanos / 1e9, p.nanos / 1e6 / Math.max(1, p.calls), p.maxNanos / 1e6)));
        return out.toString();
    }
}
