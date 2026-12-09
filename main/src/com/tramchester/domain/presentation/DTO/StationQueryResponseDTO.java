package com.tramchester.domain.presentation.DTO;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public class StationQueryResponseDTO {

    @JsonProperty("stops")
    private List<LocationRefDTO> stops;

    @JsonProperty("nearby")
    private List<LocationRefDTO> nearby;

    @JsonCreator
    public StationQueryResponseDTO() {
    }

    public StationQueryResponseDTO(List<LocationRefDTO> stops, List<LocationRefDTO> nearby) {
        this.stops = stops;
        this.nearby = nearby;
    }

    public List<LocationRefDTO> getStops() {
        return stops;
    }

    public List<LocationRefDTO> getNearby() {
        return nearby;
    }
}
