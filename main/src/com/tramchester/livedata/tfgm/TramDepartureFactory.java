package com.tramchester.livedata.tfgm;


import com.netflix.governator.guice.lazy.LazySingleton;
import com.tramchester.domain.Agency;
import com.tramchester.domain.MutableAgency;
import com.tramchester.domain.Platform;
import com.tramchester.domain.factory.TransportEntityFactoryForTFGM;
import com.tramchester.domain.id.IdFor;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.reference.TransportMode;
import com.tramchester.domain.time.TramTime;
import com.tramchester.livedata.domain.liveUpdates.Carriages;
import com.tramchester.livedata.domain.liveUpdates.LineDirection;
import com.tramchester.livedata.domain.liveUpdates.TravelStatus;
import com.tramchester.livedata.domain.liveUpdates.UpcomingDeparture;
import com.tramchester.repository.AgencyRepository;
import com.tramchester.repository.PlatformRepository;
import com.tramchester.repository.StationRepositoryPublic;
import jakarta.inject.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.PostConstruct;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Optional;

@LazySingleton
public class TramDepartureFactory {
    private static final Logger logger = LoggerFactory.getLogger(TramDepartureFactory.class);
    public static final String TRAFFORD_CENTER_PLATFORM1 = "9400ZZMATRC1";
    public static final String TRAFFORD_CENTER_PLATFORM2 = "9400ZZMATRC2";

    private final AgencyRepository agencyRepository;
    private final StationRepositoryPublic stationRepository;
    private final PlatformRepository platformRepository;
    private final TransportEntityFactoryForTFGM transportEntityFactoryForTFGM;
    private Agency agency;

    @Inject
    public TramDepartureFactory(AgencyRepository agencyRepository, StationRepositoryPublic stationRepository,
                                PlatformRepository platformRepository, TransportEntityFactoryForTFGM transportEntityFactoryForTFGM) {
        this.agencyRepository = agencyRepository;
        this.stationRepository = stationRepository;
        this.platformRepository = platformRepository;
        this.transportEntityFactoryForTFGM = transportEntityFactoryForTFGM;
    }

    @PostConstruct
    public void start() {
        agency = agencyRepository.get(MutableAgency.METL);
    }

    public TramStationDepartureInfo createStationDeparture(BigDecimal displayId, OverheadDisplayLines line, LineDirection direction,
                                                           String atcoCode, String message, LocalDateTime updateTime) {
        final Optional<Station> maybeStation = getStationByAtcoCode(atcoCode);
        return maybeStation.map(station -> createDepartureInfo(displayId, line, direction, message, updateTime, station, atcoCode)).orElse(null);
    }

    private TramStationDepartureInfo createDepartureInfo(BigDecimal displayId, OverheadDisplayLines line, LineDirection direction,
                                                         final String message, LocalDateTime updateTime, Station station,
                                                         final String atcoCode) {
        final Platform platform = getPlatform(atcoCode);
        if (platform == null) {
            return new TramStationDepartureInfo(displayId.toString(), line, direction, station, message, updateTime);
        } else {
            return new TramStationDepartureInfo(displayId.toString(), line, direction, station, message, updateTime, platform);
        }
    }

    private Platform getPlatform(final String atcoCode) {

        final IdFor<Platform> platformId = Platform.createId(atcoCode);
        if (platformRepository.hasPlatformId(platformId)) {
            return platformRepository.getPlatformById(platformId);
        } else {
            logger.debug("Could not find platform for " + atcoCode + " and id " + platformId);
            return null;
        }
    }

    private Optional<Station> getStationByAtcoCode(final String atcoCodeIncludingPlatformNumber) {
        final IdFor<Station> stationId = transportEntityFactoryForTFGM.getStationIdByFullActo(atcoCodeIncludingPlatformNumber);
        if (stationRepository.hasStationId(stationId)) {
            return Optional.of(stationRepository.getStationById(stationId));
        } else {
            logger.warn("Could not find station for acto (missing platform?) " + atcoCodeIncludingPlatformNumber);
            return Optional.empty();
        }
    }

//    /***
//     *
//     * @param atcoCode the acto code, usually of form 9400ZZMAxxx1 for metrolink platforms
//     * @return the platformId if found, InvalidId otherwise
//     */
//    private IdFor<Platform> getPlatformIdFor(final String atcoCode) {
//        // TODO Log if this workaround is in use
//
//        final String lookupCode = TRAFFORD_CENTER_PLATFORM1.equals(atcoCode) ? TRAFFORD_CENTER_PLATFORM2 : atcoCode;
//
//        IdFor<Platform> possiblePlatformId = Platform.createId(atcoCode);
//        if (platformRepository.has(lookupCode)) {
//            return platformRepository.getPlatformByActo(lookupCode);
//        } else {
//            return Platform.InvalidId();
//        }
//
////        if (TRAFFORD_CENTER_PLATFORM1.equals(atcoCode)) {
////            // trafford park platform workaround
////            //return transportEntityFactoryForTFGM.getPlatformIdFrom(TRAFFORD_CENTER_PLATFORM2, station.getId());
////            return transportEntityFactoryForTFGM.getPlatformIdFrom(TRAFFORD_CENTER_PLATFORM2);
////        }
////        return transportEntityFactoryForTFGM.getPlatformIdFrom(atcoCode);
//    }

    public UpcomingDeparture createDueTram(TramStationDepartureInfo departureInfo, TravelStatus status, Station station,
                                           int waitInMinutes, Carriages carriages) {
        final LocalDateTime updateDateTime = departureInfo.getLastUpdate();
        final LocalTime updateTime = updateDateTime.toLocalTime();
        final LocalDate updateDate = updateDateTime.toLocalDate();
        final Station displayLocation = departureInfo.getStation();

        final TramTime when = TramTime.ofHourMins(updateTime.plusMinutes(waitInMinutes));

        final UpcomingDeparture dueTram = new UpcomingDeparture(updateDate, displayLocation, station, status,
                when, carriages, agency, TransportMode.Tram);
        if (departureInfo.hasStationPlatform()) {
            dueTram.setPlatform(departureInfo.getStationPlatform());
        }

        return dueTram;
    }
}
