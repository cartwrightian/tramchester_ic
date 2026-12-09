package com.tramchester.domain.presentation.DTO.query;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.reference.TransportMode;

import java.util.EnumSet;
import java.util.Set;

@JsonTypeName("StationQuery")
public class StationQueryDTO {

    @JsonProperty("modes")
    private Set<TransportMode> modes;

    @JsonCreator
    public StationQueryDTO() {
        modes = EnumSet.noneOf(TransportMode.class);
    }

    public StationQueryDTO(Set<TransportMode> modes) {
        this.modes = modes;
    }

    @JsonIgnore
    public ImmutableEnumSet<TransportMode> getModes() {
        return ImmutableEnumSet.copyOf(modes);
    }

    @Override
    public String toString() {
        return "StationQueryDTO{" +
                "modes=" + modes +
                '}';
    }
}
