package com.tramchester.livedata.repository;

import com.netflix.governator.guice.lazy.LazySingleton;
import com.tramchester.config.TramchesterConfig;
import com.tramchester.domain.DestinationAndCallingPoints;
import com.tramchester.domain.Platform;
import com.tramchester.domain.StationGroup;
import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.id.HasId;
import com.tramchester.domain.places.Location;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.reference.TransportMode;
import com.tramchester.domain.time.TimeRange;
import com.tramchester.domain.time.TimeRangePartial;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.domain.time.TramTime;
import com.tramchester.geo.MarginInMeters;
import com.tramchester.geo.StationLocationsRepository;
import com.tramchester.livedata.domain.liveUpdates.UpcomingDeparture;
import com.tramchester.livedata.openLdb.TrainDeparturesRepository;
import com.tramchester.livedata.tfgm.TramDepartureRepository;
import jakarta.inject.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static java.lang.String.format;

@LazySingleton
public class DeparturesRepository {
    private static final Logger logger = LoggerFactory.getLogger(DeparturesRepository.class);
    public static final TramDuration TRAM_WINDOW = TramDuration.ofMinutes(20);
    public static final TramDuration TRAIN_WINDOW = TramDuration.ofMinutes(60);
    public static final TramDuration BUS_WINDOW = TramDuration.ofMinutes(30);
    public static final TramDuration DEFAULT_WINDOW = TramDuration.ofMinutes(45);

    private final StationLocationsRepository stationLocationsRepository;
    private final TramDepartureRepository tramDepartureRepository;
    private final TrainDeparturesRepository trainDeparturesRepository;
    private final TramchesterConfig config;

    @Inject
    public DeparturesRepository(StationLocationsRepository stationLocationsRepository,
                                TramDepartureRepository tramDepartureRepository, TrainDeparturesRepository trainDeparturesRepository, TramchesterConfig config) {
        this.stationLocationsRepository = stationLocationsRepository;
        this.tramDepartureRepository = tramDepartureRepository;
        this.trainDeparturesRepository = trainDeparturesRepository;
        this.config = config;
    }

    public List<UpcomingDeparture> getDueForLocation(final Set<Station> stations, final LocalDate date, final TramTime time,
                                                     final ImmutableEnumSet<TransportMode> modes,
                                                     final DestinationAndCallingPoints destinationAndCallingPoints) {
        final List<UpcomingDeparture> departures = stations.stream().
                flatMap(station -> getStationDepartures(station, modes, destinationAndCallingPoints).stream()).
                filter(departure -> departure.getDate().equals(date)).
                filter(departure -> isTimely(time, departure)).
                toList();

        if (departures.isEmpty()) {
            logger.warn("Departures list empty for " + HasId.asIds(stations) + " at " + time);
        }

        return departures;
    }

    public List<UpcomingDeparture> getDueForLocation(final Location<?> location, final LocalDate date, final TramTime time,
                                                     final ImmutableEnumSet<TransportMode> modes,
                                                     final DestinationAndCallingPoints destinationAndCallingPoints) {
        logger.info(format("Get due %s services %s at %s %s for %s %s",
                destinationAndCallingPoints, modes, location.getId(), location.getLocationType(), date, time));
        final List<UpcomingDeparture> departures = switch (location.getLocationType()) {
            case Station -> getStationDepartures((Station) location, modes, destinationAndCallingPoints);
            case StationGroup -> getStationGroupDepartures((StationGroup) location, modes, destinationAndCallingPoints);
            case MyLocation, Postcode -> getDeparturesNearTo(location, modes, destinationAndCallingPoints);
            case Platform -> getPlatformDepartures((Platform) location, modes, destinationAndCallingPoints);
        };

        List<UpcomingDeparture> results = departures.stream().
                filter(departure -> departure.getDate().equals(date)).
                filter(departure -> isTimely(time, departure)).
                collect(Collectors.toList());

        if (results.isEmpty()) {
            logger.warn("Departures list empty for " + location.getId() + " at " + time);
        }

        return results;
    }

    private boolean isTimely(final TramTime time, final UpcomingDeparture departure) {
        final TramDuration windowSize = getLiveDeparturesWindowFor(departure.getMode());
        final TimeRange timeRange = TimeRangePartial.of(time, windowSize, windowSize);
        return timeRange.contains(departure.getWhen());
    }

    private TramDuration getLiveDeparturesWindowFor(TransportMode mode) {
        return switch (mode) {
            case Tram -> TRAM_WINDOW;
            case Train -> TRAIN_WINDOW;
            case Bus -> BUS_WINDOW;
            default -> DEFAULT_WINDOW;
        };
    }

    private List<UpcomingDeparture> getPlatformDepartures(final Platform platform, final ImmutableEnumSet<TransportMode> modes, DestinationAndCallingPoints destinationAndCallingPoints) {
        if (!platform.anyOverlapWith(modes)) {
            logger.error(format("Platform %s does not match supplied modes %s", platform, modes));
            return Collections.emptyList();
        }
        return tramDepartureRepository.forStation(platform.getStation(), destinationAndCallingPoints).
                stream().
                filter(UpcomingDeparture::hasPlatform).
                filter(departure -> departure.getPlatform().equals(platform)).
                toList();
    }

    private List<UpcomingDeparture> getDeparturesNearTo(final Location<?> location, final ImmutableEnumSet<TransportMode> modes, DestinationAndCallingPoints destinationAndCallingPoints) {
        final MarginInMeters margin = MarginInMeters.ofKM(config.getNearestStopRangeKM());
        final int numOfNearestStopsToOffer = config.getNumOfNearestStopsToOffer();

        final List<Station> nearbyStations = stationLocationsRepository.nearestStationsSorted(location, numOfNearestStopsToOffer,
                margin, modes);

        return nearbyStations.stream().
                flatMap(station -> getStationDepartures(station, modes, destinationAndCallingPoints).stream()).
                distinct().
                collect(Collectors.toList());
    }

    private List<UpcomingDeparture> getStationGroupDepartures(final StationGroup stationGroup,
                                                              final ImmutableEnumSet<TransportMode> modes,
                                                              final DestinationAndCallingPoints destinationAndCallingPoints) {
        return stationGroup.getAllContained().stream().
                filter(station -> station.anyOverlapWith(modes)).
                flatMap(station -> getStationDepartures(station, modes, destinationAndCallingPoints).stream()).
                distinct().collect(Collectors.toList());

    }

    private List<UpcomingDeparture> getStationDepartures(final Station station, final ImmutableEnumSet<TransportMode> modes,
                                                         final DestinationAndCallingPoints destinationAndCallingPoints) {
        final Set<TransportMode> toFetch = station.getTransportModes().intersectionWith(modes);

        if (toFetch.isEmpty()) {
            logger.error(format("Station modes %s and filter modes %s do not overlap", station.getId(), modes));
        }

        return toFetch.stream().
                flatMap(mode -> getDeparturesFor(mode, station, destinationAndCallingPoints)).
                collect(Collectors.toList());
    }

    private Stream<UpcomingDeparture> getDeparturesFor(final TransportMode mode, final Station station, final DestinationAndCallingPoints destinationAndCallingPoints) {
        switch (mode) {
            case Tram -> {
                return tramDepartureRepository.forStation(station, destinationAndCallingPoints).stream();
            }
            case Train -> {
                return trainDeparturesRepository.forStation(station, destinationAndCallingPoints).stream();
            }
            default -> {
                //logger.debug("TODO - live data for " + mode + " is not implemented yet");
                return Stream.empty(); }
        }
    }


}
