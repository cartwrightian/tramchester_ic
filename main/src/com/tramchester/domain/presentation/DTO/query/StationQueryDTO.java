package com.tramchester.domain.presentation.DTO.query;

import com.fasterxml.jackson.annotation.*;
import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.presentation.LatLong;
import com.tramchester.domain.reference.TransportMode;

import java.util.EnumSet;
import java.util.Set;

@JsonTypeName("StationQuery")
public class StationQueryDTO {

    @JsonProperty("modes")
    private Set<TransportMode> modes;

    @JsonSetter(nulls = Nulls.SKIP)
    @JsonProperty("latLong")
    private LatLong latLong;

    @JsonCreator
    public StationQueryDTO() {
        modes = EnumSet.noneOf(TransportMode.class);
    }

    public StationQueryDTO(Set<TransportMode> modes, LatLong latLong) {
        this.modes = modes;
        this.latLong = latLong;
    }

    @JsonIgnore
    public ImmutableEnumSet<TransportMode> getModes() {
        return ImmutableEnumSet.copyOf(modes);
    }

    @JsonIgnore
    public LatLong getLatLong() {
        return latLong;
    }

    @Override
    public String toString() {
        return "StationQueryDTO{" +
                "modes=" + modes +
                ", latLong=" + latLong +
                '}';
    }
}
