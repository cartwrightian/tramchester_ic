package com.tramchester.livedata.domain.liveUpdates;

public enum TravelStatus {
    OnTime, // train
    Due, Arrived, Departing, Approaching, // trams
    Delayed, // shared
    Unknown;

    public static TravelStatus parse(final String txt) {
        try {
            return TravelStatus.valueOf(txt);
        }
        catch(IllegalArgumentException e) {
            return TravelStatus.Unknown;
        }
    }

    public static boolean upcomingTram(final TravelStatus status) {
        return status==Due || status==Approaching;
    }
}
