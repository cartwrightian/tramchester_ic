package com.tramchester.livedata.domain.liveUpdates;

public enum Carriages {
    Single, Double, Unknown;

    public static Carriages parse(final String carriagesText) {
        try {
            return valueOf(carriagesText);
        }
        catch(IllegalArgumentException e) {
            return Unknown;
        }
    }
}
