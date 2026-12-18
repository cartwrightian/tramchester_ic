package com.tramchester.livedata.openLdb;

import com.netflix.governator.guice.lazy.LazySingleton;
import com.thalesgroup.rtti._2015_11_27.ldb.types.ArrayOfServiceLocations;
import com.thalesgroup.rtti._2015_11_27.ldb.types.BaseStationBoard;
import com.thalesgroup.rtti._2015_11_27.ldb.types.ServiceLocation;
import com.thalesgroup.rtti._2021_11_01.ldb.types.*;
import com.tramchester.config.TramchesterConfig;
import com.tramchester.dataimport.rail.repository.CRSRepository;
import com.tramchester.domain.Agency;
import com.tramchester.domain.DataSourceID;
import com.tramchester.domain.DestinationAndCallingPoints;
import com.tramchester.domain.id.IdSet;
import com.tramchester.domain.places.MutableStation;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.reference.TransportMode;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.domain.time.TramTime;
import com.tramchester.livedata.domain.liveUpdates.Carriages;
import com.tramchester.livedata.domain.liveUpdates.TravelStatus;
import com.tramchester.livedata.domain.liveUpdates.UpcomingDeparture;
import com.tramchester.livedata.repository.DeparturesRepository;
import com.tramchester.livedata.repository.UpcomingDeparturesCache;
import com.tramchester.livedata.repository.UpcomingDeparturesSource;
import com.tramchester.metrics.CacheMetrics;
import com.tramchester.repository.AgencyRepository;
import com.tramchester.repository.StationRepository;
import jakarta.inject.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.PostConstruct;
import javax.xml.datatype.XMLGregorianCalendar;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

@LazySingleton
public class TrainDeparturesRepository implements UpcomingDeparturesSource {
    private static final Logger logger = LoggerFactory.getLogger(TrainDeparturesRepository.class);
    public static final String ON_TIME_ETD = "On time";

    private final UpcomingDeparturesCache departuresCache;
    private final LiveTrainDepartures liveTrainDepartures;
    private final TramchesterConfig config;

    @Inject
    public TrainDeparturesRepository(TrainDeparturesDataFetcher dataFetcher, AgencyRepository agencyRepository,
                                     CRSRepository crsRepository, StationRepository stationRepository, CacheMetrics cacheMetrics,
                                     TramchesterConfig config) {
        this.config = config;
        final TramDuration cacheDuration = DeparturesRepository.TRAIN_WINDOW;
        long cacheSize = stationRepository.getNumberOfStations(DataSourceID.openRailData, TransportMode.Train);

        liveTrainDepartures = new LiveTrainDepartures(dataFetcher, agencyRepository, crsRepository);
        departuresCache = new UpcomingDeparturesCache(cacheSize, cacheDuration, cacheMetrics);
    }

    @PostConstruct
    public void start() {
        if (config.liveTrainDataEnabled()) {
            logger.info("starting");
            departuresCache.start();
            logger.info("started");
        } else {
            logger.info("Disabled");
        }
    }

    @Override
    public List<UpcomingDeparture> forStation(final Station station, final DestinationAndCallingPoints destinationAndCallingPoints) {
        if (!config.liveTrainDataEnabled()) {
            String message = "Live train data is not enabled";
            logger.error(message);
            throw new RuntimeException(message);
        }
        final UpcomingDeparturesCache.CacheUpdateStrategy strategy = new UpcomingDeparturesCache.CacheUpdateStrategy() {
            @Override
            public List<UpcomingDeparture> fetchFor(final Station station) {
                return liveTrainDepartures.forStation(station, destinationAndCallingPoints);
            }

            @Override
            public boolean isDetailed() {
                return !destinationAndCallingPoints.isNone();
            }
        };
        return departuresCache.getOrUpdate(station, strategy);
        //return departuresCache.getOrUpdate(station, key -> liveTrainDepartures.forStation(key, destinationAndCallingPoints));
    }

    private static class LiveTrainDepartures implements UpcomingDeparturesSource {
        private final TrainDeparturesDataFetcher dataFetcher;
        private final AgencyRepository agencyRepository;
        private final CRSRepository crsRepository;

        private LiveTrainDepartures(TrainDeparturesDataFetcher dataFetcher, AgencyRepository agencyRepository, CRSRepository crsRepository) {
            this.dataFetcher = dataFetcher;
            this.agencyRepository = agencyRepository;
            this.crsRepository = crsRepository;
        }

        public List<UpcomingDeparture> forStation(final Station station, final DestinationAndCallingPoints destinationAndCallingPoints) {
            logger.debug("Get live departures at " + station.getId() + " and " + destinationAndCallingPoints);

            final List<UpcomingDeparture> result;
            if (destinationAndCallingPoints.isNone()) {
                result = fetchAllDeparturesFrom(station);
            } else {
                result = fetchSpecificDeparturesFrom(station, destinationAndCallingPoints);
            }
            logger.info("Got " + result.size() + " departures for " + station.getId());
            return result;
        }

        private List<UpcomingDeparture> fetchSpecificDeparturesFrom(final Station station, final DestinationAndCallingPoints destinationAndCallingPoints) {
            final Optional<DeparturesBoardWithDetails> maybeBoard = dataFetcher.getFor(station, destinationAndCallingPoints);

            if (maybeBoard.isPresent()) {
                final DeparturesBoardWithDetails board = maybeBoard.get();
                final LocalDateTime generatedAt = getDate(board);
                final ArrayOfDepartureItemsWithCallingPoints departures = board.getDepartures();
                if (departures == null) {
                    logger.warn("specific departures are null for StationBoard, station: " + station.getId());
                    return Collections.emptyList();
                } else {
                   return departures.getDestination().stream().
                            filter(departureItem -> departureItem.getService()!=null).
                            map(departureItem -> mapToDeparture(departureItem, station, generatedAt)).
                            toList();
                }
            }
            logger.warn("No board for " + station.getId());
            return Collections.emptyList();
        }

        private List<UpcomingDeparture> fetchAllDeparturesFrom(final Station station) {
            final Optional<StationBoard> maybeBoard = dataFetcher.getFor(station);

            if (maybeBoard.isPresent()) {
                StationBoard board = maybeBoard.get();
                final LocalDateTime generated = getDate(board);
                final ArrayOfServiceItems trainServices = board.getTrainServices();
                if (trainServices == null) {
                    logger.warn("train services are null for StationBoard, station: " + station.getId());
                    return Collections.emptyList();
                }
                return trainServices.getService().stream().
                        map(serviceItem -> mapToDeparture(serviceItem, station, generated)).
                        toList();
            }
            logger.warn("No board for " + station.getId());
            return Collections.emptyList();

        }

        private LocalDateTime getDate(final BaseStationBoard board) {
            final XMLGregorianCalendar generated = board.getGeneratedAt();

            final LocalDate date = LocalDate.of(generated.getYear(), generated.getMonth(), generated.getDay());
            final LocalTime time = LocalTime.of(generated.getHour(), generated.getMinute(), generated.getSecond());

            return LocalDateTime.of(date, time);
        }

        private UpcomingDeparture mapToDeparture(final ServiceItem serviceItem, final Station displayLocation,
                                                 final LocalDateTime dateTime) {

            final Carriages carridges = carridgesFrom(serviceItem.getFormation());
            final Agency agency = agencyFrom(serviceItem.getOperatorCode());
            final Station destination = destinationFrom(serviceItem.getDestination());
            final TramTime scheduled = getScheduled(serviceItem);

            final TravelStatus status = getStatus(serviceItem, scheduled);
            final TramTime when = getActual(serviceItem, scheduled);

            return new UpcomingDeparture(dateTime.toLocalDate(), displayLocation,
                    destination, status, when, carridges, agency, TransportMode.Train);

        }

        private TramTime getScheduled(ServiceItem serviceItem) {
            final String std = serviceItem.getStd();

            try {
                LocalTime scheduledLocal = LocalTime.parse(std);
                return TramTime.ofHourMins(scheduledLocal);
            }
            catch (DateTimeParseException exception) {
                logger.error("Unable to parse std time " + std, exception);
                return TramTime.INVALID;
            }

        }

        private UpcomingDeparture mapToDeparture(final DepartureItemWithCallingPoints departureItem,
                                                 final Station displayLocation, final LocalDateTime generatedAt) {
            final ServiceItemWithCallingPoints serviceItem = departureItem.getService();

            final Carriages carriages = carridgesFrom(serviceItem.getFormation());
            final Agency agency = agencyFrom(serviceItem.getOperatorCode());
            final Station destination = destinationFrom(serviceItem.getDestination());
            final TramTime scheduled = getScheduled(serviceItem);

            final TravelStatus status = getStatus(serviceItem, scheduled);
            final TramTime when = getActual(serviceItem, scheduled);

            final ArrayOfArrayOfCallingPoints subsequent = serviceItem.getSubsequentCallingPoints();
            final List<ArrayOfCallingPoints> callingPointList = subsequent.getCallingPointList();

            if (callingPointList.isEmpty()) {
                logger.warn("No calling points for " + serviceItem);
            }

            final List<String> callingCRS = callingPointList.stream().
                    flatMap(list -> list.getCallingPoint().stream()).
                    map(CallingPoint::getCrs).toList();

            final IdSet<Station> callingIds = callingCRS.stream().
                    filter(crsRepository::hasCRSCode).
                    map(crsRepository::getStationFor).
                    collect(IdSet.collector());

            // this might be common issue?
            if (callingIds.size()!=callingCRS.size()) {
                List<String> missingIds = callingCRS.stream().filter(crs -> !crsRepository.hasCRSCode(crs)).toList();
                logger.warn("Mismatch on calling points, could not find stationIds for " + missingIds);
            }

            return new UpcomingDeparture(generatedAt.toLocalDate(), displayLocation,
                    destination, status, when, carriages, agency, TransportMode.Train, callingIds);

        }

        private TramTime getActual(final ServiceItem serviceItem, final TramTime scheduled) {
            final String etd = serviceItem.getEtd(); // estimated time of departure

            if (ON_TIME_ETD.equals(etd)) {
                return scheduled;
            }
            final LocalTime estimatedLocal = LocalTime.parse(etd);
            final TramTime estimated = TramTime.ofHourMins(estimatedLocal);

            if (scheduled.equals(estimated)) {
                return scheduled;
            } else {
                logger.info("Estimated %s and scheduled %s mismatch".formatted(estimated, scheduled));
                return estimated;
            }
        }

        private TravelStatus getStatus(final ServiceItem serviceItem, final TramTime scheduled) {
            final String etd = serviceItem.getEtd();
            logger.debug("Get status from " + etd);

            if (ON_TIME_ETD.equals(etd)) {
                return TravelStatus.OnTime;
            }

            try {
                final LocalTime estimated = LocalTime.parse(etd);
                if (estimated.equals(scheduled)) {
                    return TravelStatus.OnTime;
                }
                if (TramTime.ofHourMins(estimated).departsAfter(scheduled)) {
                    return TravelStatus.Delayed;
                }
            }
            catch (DateTimeParseException exception) {
                logger.warn("Unable to parse " + etd, exception);
            }

            return TravelStatus.Unknown;
        }

        // TODO Difference between wait and when above??
//        private Duration getWait(final LocalDateTime generated, final ServiceItem serviceItem) {
//            final String std = serviceItem.getStd();
//            logger.info("Get wait from " + std);
//            LocalTime departure_time = LocalTime.parse(std);
//
//            final Duration duration = Duration.between(generated.toLocalTime(), departure_time);
//            // TODO
//            // Right now don't store seconds in TramTime so need to round
//            long minutes = duration.toMinutes();
//            final long remainder = duration.minusMinutes(minutes).getSeconds();
//            if (remainder > 30) {
//                minutes = minutes + 1;
//            }
//            final Duration rounded = Duration.ofMinutes(minutes);
//            logger.info("Wait Duration is " + duration + " and rounded is " + rounded);
//            return rounded;
//        }

        private Station destinationFrom(final ArrayOfServiceLocations destination) {
            final List<ServiceLocation> dests = destination.getLocation();
            if (dests.size() > 1) {
                logger.warn("Number of destinations was " + dests.size());
            }
            final String crs = dests.getFirst().getCrs();

            if (!crsRepository.hasCRSCode(crs)) {
                logger.warn("Could not find station for " + crs);
                return MutableStation.Unknown(DataSourceID.openRailData);
            }

            final Station station = crsRepository.getStationFor(crs);
            logger.debug("Found station " + station.getId() + " for CRS " + crs);
            return station;
        }

        private Agency agencyFrom(final String operatorCode) {
            logger.debug("Find agency from " + operatorCode);
            return agencyRepository.get(Agency.createId(operatorCode));
        }

        private Carriages carridgesFrom(final FormationData formation) {
            // TODO always seems to be unknown
            return Carriages.Unknown;
//            if (formation == null) {
//                // common
//                logger.debug("Formation missing");
//                return Carriages.Unknown;
//            }
//            if (formation.getCoaches() == null) {
//                logger.info("Unknown formation, coaches");
//                return Carriages.Unknown;
//            }
//            // TODO Pass more detail here?
//            final List<CoachData> coaches = formation.getCoaches().getCoach();
//            return "Formed by " + coaches.size() + " coaches";
        }
    }


}
