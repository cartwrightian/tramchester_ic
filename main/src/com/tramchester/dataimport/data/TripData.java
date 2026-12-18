package com.tramchester.dataimport.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.tramchester.domain.Service;
import com.tramchester.domain.id.IdFor;
import com.tramchester.domain.input.Trip;

@SuppressWarnings("unused")
@JsonIgnoreProperties(ignoreUnknown = true)
public class TripData {

    @JsonProperty("route_id")
    private String routeId;
    @JsonProperty("service_id")
    private String serviceId;
    @JsonProperty("trip_id")
    private String tripId;
    @JsonProperty("trip_headsign")
    private String headsign;

    @JsonCreator
    public TripData() {
    }

    private String removeSpaces(String text) {
        return text.replace(" ","");
    }

    public String getRouteId() {
        return removeSpaces(routeId);
    }

    public IdFor<Service> getServiceId() {
        return  Service.createId(serviceId);
    }

    public IdFor<Trip> getTripId() {
        return Trip.createId(tripId);
    }

    public String getHeadsign() {
        return headsign;
    }

    @Override
    public String toString() {
        return "TripData{" +
                "routeId='" + routeId + '\'' +
                ", serviceId='" + serviceId + '\'' +
                ", trip_id='" + tripId + '\'' +
                ", tripHeadsign='" + headsign + '\'' +
                '}';
    }
}
