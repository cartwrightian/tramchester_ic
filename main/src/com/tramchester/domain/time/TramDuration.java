package com.tramchester.domain.time;

import com.fasterxml.jackson.annotation.*;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.WRAPPER_OBJECT)
@JsonTypeName("duration")
public class TramDuration implements Comparable<TramDuration> {

    private static final Factory factory;

    public static final TramDuration ZERO;
    public static final TramDuration MAX_VALUE;

    static {
        factory = new Factory();
        ZERO = factory.fromSeconds(0L);
        MAX_VALUE = factory.fromSeconds(Long.MAX_VALUE);
    }

    @JsonProperty("seconds")
    private final Long duration;

    @JsonCreator
    private TramDuration(@JsonProperty("seconds") final Long duration) {
        this.duration = duration;
    }

    public static TramDuration ofMinutes(final long minutes) {
        return factory.fromSeconds(minutes*60L);
    }

    public static TramDuration ofSeconds(final Long seconds) {
        return factory.fromSeconds(seconds);
    }

    public static TramDuration ofHours(final long hours) {
        return factory.fromSeconds(hours*60L*60L);
    }

    @JsonIgnore
    public static TramDuration getInvalid() {
        return factory.getInvalid();
    }

    public static TramDuration of(int minutes, int seconds) {
        return ofSeconds((minutes*60L) + seconds);
    }

    public Long toSeconds() {
        return duration;
    }

    public Duration toDuration() {
        return Duration.ofSeconds(duration);
    }

    @JsonIgnore
    public int getMinutesSafe() {
        final int mod = Math.floorMod(duration, 60);
        if (mod!=0) {
            throw new RuntimeException("Accuracy lost attempting to convert " + duration + " to minutes");
        }
        return (int) Math.floorDiv(duration, 60);
    }

    @JsonIgnore
    public boolean isZero() {
        return this==ZERO;
    }

    @JsonIgnore
    public boolean isValid() {
        return duration>=0L;
    }

    @Override
    public int compareTo(@NotNull TramDuration other) {
        return Long.compare(duration, other.duration);
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) return false;
        TramDuration that = (TramDuration) o;
        return Objects.equals(duration, that.duration);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(duration);
    }

    @Override
    public String toString() {
        if (!isValid()) {
            return "TramDuration{INVALID}";
        }
        if (this.duration==Long.MAX_VALUE) {
            return "TramDuration{MAX}";
        }
        return "TramDuration{" + duration + '}';
    }

    public TramDuration truncateToMinutes() {
        long minutes = Math.floorDivExact(duration, 60L);
        return ofMinutes(minutes);
    }

    public long toMinutes() {
        return Math.floorDiv(duration, 60L);
    }

    // MATH

    public TramDuration minus(final TramDuration other) {
        final long result = duration-other.duration;
        return factory.fromSeconds(result);
    }

    public TramDuration plusMinutes(final int minutes) {
        return factory.fromSeconds(duration+(60L*minutes));
    }

    public TramDuration plus(final TramDuration other) {
        if (other==MAX_VALUE) {
            throw new RuntimeException("other is Max");
        }
        if (this==MAX_VALUE) {
            throw new RuntimeException("this is Max");
        }
        return factory.fromSeconds(duration+other.duration);
    }

    @JsonIgnore
    public boolean isMax() {
        return this==MAX_VALUE;
    }

    public TramDuration plusSeconds(final long seconds) {
        return factory.fromSeconds(duration+seconds);
    }

    public boolean lessThan(final TramDuration other) {
        return duration.compareTo(other.duration) < 0;
    }

    public boolean moreThan(final TramDuration other) {
        return duration.compareTo(other.duration) > 0;
    }

    public boolean moreThanOrEquals(final TramDuration other) {
        return duration.compareTo(other.duration) >= 0;
    }

    // Factory

    private static class Factory {

        private final ConcurrentMap<Long, TramDuration> secondsToDuration;


        private Factory() {
            secondsToDuration = new ConcurrentHashMap<>();
        }

        public TramDuration fromSeconds(final Long seconds) {
           return secondsToDuration.computeIfAbsent(seconds, key -> new TramDuration(seconds));
        }

        public TramDuration getInvalid() {
            return fromSeconds(-999L);
        }
    }

}
