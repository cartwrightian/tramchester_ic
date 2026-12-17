package com.tramchester.dataimport.data;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record StopTimeDataRecord(@JsonProperty("trip_id") String tripId,
                    @JsonProperty("arrival_time") String arrivalTime,
                    @JsonProperty("departure_time") String departureTime,
                    @JsonProperty("stop_id") String stopId,
                    @JsonProperty("stop_sequence") int stopSequence,
                    @JsonProperty("pickup_type") String pickupType,
                    @JsonProperty("drop_off_type") String dropOffType) {

    public boolean isValid() {
        // avoid parse code, performance
        if (arrivalTime==null || departureTime==null) {
            return false;
        }
        if (arrivalTime.isEmpty() || departureTime.isEmpty()) {
            return false;
        }
        return true;
    }
}
