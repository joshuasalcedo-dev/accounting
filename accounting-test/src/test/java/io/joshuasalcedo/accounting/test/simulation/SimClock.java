package io.joshuasalcedo.accounting.test.simulation;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** A clock the simulation moves by hand, one business day at a time. */
final class SimClock extends Clock {

    private volatile Instant now;

    SimClock(LocalDate start) {
        moveTo(start);
    }

    /** Morning of {@code day}. */
    void moveTo(LocalDate day) {
        now = day.atTime(8, 0).toInstant(ZoneOffset.UTC);
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }

    @Override
    public Instant instant() {
        return now;
    }
}
