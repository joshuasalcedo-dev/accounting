package io.joshuasalcedo.accounting.domain;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Where the domain gets new ids. Random UUIDs unless replaced, so a simulation or a test can make
 * every run produce the same ids, the same way {@link DomainClock} controls time.
 */
public final class DomainIds {

    private static volatile Supplier<UUID> source = UUID::randomUUID;
    private static final ThreadLocal<Supplier<UUID>> onThisThread = new ThreadLocal<>();

    private DomainIds() {
    }

    public static UUID next() {
        Supplier<UUID> own = onThisThread.get();
        return (own != null ? own : source).get();
    }

    /** Uses {@code source} on the calling thread only; {@link #resetThisThread()} ends it. */
    public static void useOnThisThread(Supplier<UUID> source) {
        onThisThread.set(Objects.requireNonNull(source, "source"));
    }

    public static void resetThisThread() {
        onThisThread.remove();
    }

    /** Uses {@code source} from now on, e.g. ids made from a counter. */
    public static void use(Supplier<UUID> source) {
        DomainIds.source = Objects.requireNonNull(source, "source");
    }

    /** Goes back to random UUIDs. */
    public static void reset() {
        source = UUID::randomUUID;
    }
}
