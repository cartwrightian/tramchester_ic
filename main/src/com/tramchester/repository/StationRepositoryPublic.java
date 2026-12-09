package com.tramchester.repository;

import com.google.inject.ImplementedBy;
import com.tramchester.domain.StationIdPair;
import com.tramchester.domain.StationPair;
import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.id.IdFor;
import com.tramchester.domain.id.IdForDTO;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.reference.TransportMode;

import java.util.Set;
import java.util.stream.Stream;

@ImplementedBy(TransportData.class)
public interface StationRepositoryPublic {
    Set<Station> getStationsServing(TransportMode mode);
    Set<Station> getStationsServing(ImmutableEnumSet<TransportMode> modes);
    Station getStationById(IdFor<Station> stationId);
    Station getStationById(IdForDTO id);
    boolean hasStationId(IdFor<Station> stationId);
    Stream<Station> getActiveStationStream();

    StationPair getStationPair(StationIdPair idPair);

}
