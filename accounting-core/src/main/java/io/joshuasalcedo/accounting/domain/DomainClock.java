package io.joshuasalcedo.accounting.domain;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Where the domain reads the current time, e.g. for when an event occurred. It is the system
 * clock unless replaced, so tests (or an application with its own clock) can control time.
 */
public final class DomainClock {

    private static volatile Clock clock = Clock.systemUTC();
    private static final ThreadLocal<Clock> onThisThread = new ThreadLocal<>();

    private DomainClock() {
    }

    public static Instant now() {
        Clock own = onThisThread.get();
        return (own != null ? own : clock).instant();
    }

    /**
     * Uses {@code clock} on the calling thread only, leaving every other thread alone; e.g. in a
     * test that runs next to others. {@link #resetThisThread()} ends it.
     */
    public static void useOnThisThread(Clock clock) {
        onThisThread.set(Objects.requireNonNull(clock, "clock"));
    }

    public static void resetThisThread() {
        onThisThread.remove();
    }

    /** Uses {@code clock} from now on, e.g. {@code Clock.fixed(...)} in a test. */
    public static void use(Clock clock) {
        DomainClock.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Goes back to the system clock. */
    public static void reset() {
        clock = Clock.systemUTC();
    }
}
