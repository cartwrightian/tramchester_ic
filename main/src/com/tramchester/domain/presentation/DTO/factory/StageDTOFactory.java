package com.tramchester.domain.presentation.DTO.factory;

import com.netflix.governator.guice.lazy.LazySingleton;
import com.tramchester.domain.Route;
import com.tramchester.domain.dates.TramDate;
import com.tramchester.domain.id.IdForDTO;
import com.tramchester.domain.places.LocationType;
import com.tramchester.domain.presentation.DTO.*;
import com.tramchester.domain.presentation.TransportStage;
import com.tramchester.domain.presentation.TravelAction;
import com.tramchester.domain.reference.TransportMode;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.domain.transportStages.ConnectingStage;
import com.tramchester.domain.transportStages.WalkingStage;
import jakarta.inject.Inject;

import java.time.LocalDateTime;

import static com.tramchester.domain.reference.TransportMode.Train;
import static com.tramchester.domain.reference.TransportMode.Walk;

// TODO Use superclass and JSON annotations (see Note class) to handle presence or not of platform?

@LazySingleton
public class StageDTOFactory {

    private final DTOFactory stationDTOFactory;
    private final RailHeadsignFactory railHeadsignFactory;

    @Inject
    public StageDTOFactory(DTOFactory stationDTOFactory, RailHeadsignFactory railHeadsignFactory) {
        this.stationDTOFactory = stationDTOFactory;
        this.railHeadsignFactory = railHeadsignFactory;
    }

    public SimpleStageDTO build(final TransportStage<?,?> source, final TravelAction travelAction, final String actionText, final TramDate queryDate) {
        final Route route = source.getRoute();

        TransportMode mode = source.getTransportMode();

        final LocationRefWithPosition firstStation = stationDTOFactory.createLocationRefWithPosition(source.getFirstStation());
        final LocationRefWithPosition lastStation = stationDTOFactory.createLocationRefWithPosition(source.getLastStation());
        final LocationRefWithPosition actionStation = stationDTOFactory.createLocationRefWithPosition(source.getActionStation());
        final LocalDateTime firstDepartureTime = source.getFirstDepartureTime().toDate(queryDate);
        final LocalDateTime expectedArrivalTime = source.getExpectedArrivalTime().toDate(queryDate);

        final RouteRefDTO routeRefDTO = new RouteRefDTO(route);

        final String headsign = getHeadsignFor(source);

        final TramDuration duration = source.getDuration();
        if (source instanceof WalkingStage<?,?> || source instanceof ConnectingStage<?,?>) {
            return new SimpleStageDTO(firstStation,
                    lastStation,
                    actionStation,
                    firstDepartureTime, expectedArrivalTime, duration,
                    headsign, mode, source.getPassedStopsCount(),
                    routeRefDTO, travelAction, actionText, queryDate);
        }

        final IdForDTO tripId = new IdForDTO(source.getTripId());
        if (source.hasBoardingPlatform()) {
            final PlatformDTO boardingPlatform = new PlatformDTO(source.getBoardingPlatform());

            return new VehicleStageDTO(firstStation,
                    lastStation,
                    actionStation,
                    boardingPlatform,
                    firstDepartureTime, expectedArrivalTime,
                    duration, headsign,
                    mode,
                    source.getPassedStopsCount(), routeRefDTO, travelAction, actionText, queryDate, tripId);
        } else {
            return new VehicleStageDTO(firstStation,
                    lastStation,
                    actionStation,
                    firstDepartureTime, expectedArrivalTime,
                    duration, headsign,
                    mode,
                    source.getPassedStopsCount(), routeRefDTO, travelAction, actionText, queryDate, tripId);
        }
    }

    private String getHeadsignFor(final TransportStage<?, ?> transportStage) {
        final TransportMode transportMode = transportStage.getTransportMode();
        if (transportMode==Train) {
            return railHeadsignFactory.getFor(transportStage);
        } else if (transportMode==Walk) {
            if (transportStage.getFirstStation().getLocationType() == LocationType.MyLocation) {
                return "";
            } else {
                return transportStage.getHeadSign();
            }
        }
        else {
            return transportStage.getHeadSign();
        }
    }

}
