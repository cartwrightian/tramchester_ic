package com.tramchester.metrics;

import org.slf4j.event.Level;

import java.time.Duration;
import java.time.Instant;

public class Timing implements AutoCloseable {
    private final String name;
    private final Instant start;
    private final org.slf4j.Logger logger;
    private long millis;
    private final Level level;

    public Timing(final org.slf4j.Logger logger, final String name) {
        this(logger, Level.INFO, name);
    }

    public Timing(final org.slf4j.Logger logger, final Level level, final String name) {
        this.name = name;
        this.logger = logger;
        this.start = Instant.now();
        this.millis = -1;
        this.level = level;

        logAtLevel("Start " + name);
    }

    private void logAtLevel(final String msg) {
        if (logger.isEnabledForLevel(level)) {
            logger.atLevel(level).log(msg);
        }
    }

    @Override
    public void close() {
        final Instant finish = Instant.now();
        millis = Duration.between(start, finish).toMillis();
        logAtLevel( "TIMING: " + name + " TOOK: " + millis + " ms");
    }

    @Override
    public String toString() {
        return "Timing{" +
                "name='" + name + '\'' +
                ", start=" + start +
                ", millis=" + millis +
                '}';
    }
}
