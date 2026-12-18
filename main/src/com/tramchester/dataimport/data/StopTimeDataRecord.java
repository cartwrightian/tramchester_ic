package com.tramchester.dataimport.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

// NOTES:
// No arg constructor as JsonCreator gives best performance

@JsonIgnoreProperties(ignoreUnknown = true)
public final class StopTimeDataRecord {
    @JsonProperty("trip_id")
    private String trip_id;
    @JsonProperty("arrival_time")
    private String arrival_time;
    @JsonProperty("departure_time")
    private String departure_time;
    @JsonProperty("stop_id")
    private String stop_id;
    @JsonProperty("stop_sequence")
    private int stop_sequence;
    @JsonProperty("pickup_type")
    private String pickup_type;
    @JsonProperty("drop_off_type")
    private String drop_off_type;

    @JsonIgnore
    public StopTimeDataRecord(String trip_id,
                             String arrival_time,
                             String departure_time, String stop_id,
                             int stop_sequence,
                             String pickup_type,
                             String drop_off_type) {
        this.trip_id = trip_id;
        this.arrival_time = arrival_time;
        this.departure_time = departure_time;
        this.stop_id = stop_id;
        this.stop_sequence = stop_sequence;
        this.pickup_type = pickup_type;
        this.drop_off_type = drop_off_type;
    }

    @JsonCreator
    public StopTimeDataRecord() {
    }

    public boolean isValid() {
        // avoid parse code, performance
        if (arrival_time == null || departure_time == null) {
            return false;
        }
        if (arrival_time.isEmpty() || departure_time.isEmpty()) {
            return false;
        }
        return true;
    }

    public String trip_id() {
        return trip_id;
    }

    public String arrival_time() {
        return arrival_time;
    }

    public String departure_time() {
        return departure_time;
    }

    public String stop_id() {
        return stop_id;
    }

    public int stop_sequence() {
        return stop_sequence;
    }

    public String pickup_type() {
        return pickup_type;
    }

    public String drop_off_type() {
        return drop_off_type;
    }

    @Override
    public boolean equals(Object obj) {
        if (obj == this) return true;
        if (obj == null || obj.getClass() != this.getClass()) return false;
        var that = (StopTimeDataRecord) obj;
        return Objects.equals(this.trip_id, that.trip_id) &&
                Objects.equals(this.arrival_time, that.arrival_time) &&
                Objects.equals(this.departure_time, that.departure_time) &&
                Objects.equals(this.stop_id, that.stop_id) &&
                this.stop_sequence == that.stop_sequence &&
                Objects.equals(this.pickup_type, that.pickup_type) &&
                Objects.equals(this.drop_off_type, that.drop_off_type);
    }

    @Override
    public int hashCode() {
        return Objects.hash(trip_id, arrival_time, departure_time, stop_id, stop_sequence, pickup_type, drop_off_type);
    }

    @Override
    public String toString() {
        return "StopTimeDataRecord[" +
                "trip_id=" + trip_id + ", " +
                "arrival_time=" + arrival_time + ", " +
                "departure_time=" + departure_time + ", " +
                "stop_id=" + stop_id + ", " +
                "stop_sequence=" + stop_sequence + ", " +
                "pickup_type=" + pickup_type + ", " +
                "drop_off_type=" + drop_off_type + ']';
    }

}

