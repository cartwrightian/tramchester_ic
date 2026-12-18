package com.tramchester.dataimport.data;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record StopTimeDataRecord(String trip_id,
                    String arrival_time,
                    String departure_time,
                    String stop_id,
                    int stop_sequence,
                    String pickup_type,
                    String drop_off_type) {

    public boolean isValid() {
        // avoid parse code, performance
        if (arrival_time ==null || departure_time ==null) {
            return false;
        }
        if (arrival_time.isEmpty() || departure_time.isEmpty()) {
            return false;
        }
        return true;
    }
}
