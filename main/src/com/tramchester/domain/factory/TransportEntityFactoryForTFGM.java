package com.tramchester.domain.factory;

import com.google.inject.Inject;
import com.netflix.governator.guice.lazy.LazySingleton;
import com.tramchester.dataimport.data.RouteData;
import com.tramchester.dataimport.data.StopData;
import com.tramchester.dataimport.data.StopTimeData;
import com.tramchester.dataimport.data.TripData;
import com.tramchester.domain.*;
import com.tramchester.domain.id.*;
import com.tramchester.domain.input.MutableTrip;
import com.tramchester.domain.places.MutableStation;
import com.tramchester.domain.places.NPTGLocality;
import com.tramchester.domain.places.NaptanRecord;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.presentation.LatLong;
import com.tramchester.domain.reference.GTFSTransportationType;
import com.tramchester.domain.reference.TFGMRouteNames;
import com.tramchester.domain.reference.TransportMode;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.geo.CoordinateTransforms;
import com.tramchester.geo.GridPosition;
import com.tramchester.repository.WriteableTransportData;
import com.tramchester.repository.naptan.NaptanRepository;
import com.tramchester.repository.naptan.NaptanStopType;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static com.tramchester.domain.reference.TransportMode.Tram;
import static com.tramchester.domain.reference.TransportMode.TramReplacementBus;

@LazySingleton
public class TransportEntityFactoryForTFGM extends TransportEntityDefaultFactory {

    public static final String METROLINK_ID_PREFIX = "9400ZZ";
    private static final String METROLINK_NAME_POSTFIX = "(Manchester Metrolink)";

    private static final Logger logger = LoggerFactory.getLogger(TransportEntityFactoryForTFGM.class);

    private final NaptanRepository naptanRepository;
    private boolean naptanEnabled;

    private final TramDuration minChangeDuration = TramDuration.ofMinutes(MutableStation.DEFAULT_MIN_CHANGE_TIME);

    private final Map<String, IdFor<Station>> stopIdToStationId; // stop_id -> stationId
    private final Map<String, PlatformId> platformIds; // stop_id -> platformId
    private final Map<String, String> tramPlatformActoToStopId; // full acto (inc platform suffix) -> stop id

    private final IdSet<Station> missingFromNaptan;
    private final IdSet<Station> missingAPlatform;
    private final EnumSet<TFGMRouteNames> usedNames;

    @Inject
    public TransportEntityFactoryForTFGM(final NaptanRepository naptanRepository) {
        super();
        this.naptanRepository = naptanRepository;

        this.stopIdToStationId = new HashMap<>();
        this.platformIds = new HashMap<>();
        this.tramPlatformActoToStopId = new HashMap<>();
        this.missingFromNaptan = new IdSet<>();
        this.missingAPlatform = new IdSet<>();
        this.usedNames = EnumSet.noneOf(TFGMRouteNames.class);
    }

    @PreDestroy
    public void stop() {
        missingFromNaptan.clear();
        missingAPlatform.clear();
        usedNames.clear();
        stopIdToStationId.clear();
        platformIds.clear();
        tramPlatformActoToStopId.clear();
    }

    @PostConstruct
    public void start() {
        this.naptanEnabled = naptanRepository.isEnabled();
        if (!naptanEnabled) {
            logger.info("naptan disabled");
        }
    }

    @Override
    public DataSourceID getDataSourceId() {
        return DataSourceID.tfgm;
    }

    @Override
    public IdFor<Station> createFrom(final StopData stopData) {
        return createStationIdAndPlatformId(stopData);
    }

    @Override
    public IdFor<Station> createFrom(final StopTimeData stopTimeData) {
        return stopIdToStationId.get(stopTimeData.getStopId());
    }

    @Override
    public MutableRoute createRoute(final GTFSTransportationType routeType, final RouteData routeData, final MutableAgency agency) {
        // tram replacement buses are marked as tram in the data
        final TransportMode transportMode = GTFSTransportationType.toTransportMode(routeType);

        final String longName = routeData.getLongName();
        final String routeNameText = routeData.getShortName().trim();
        final String idText = routeData.getId();

        if (transportMode.equals(Tram)) {
            final TFGMRouteNames routeName;
            if (routeNameText.equals(TFGMRouteNames.Constants.REPLACEMENT_BUS_PREFIX)) {
                // Workaround for replacement buses all having the same route_short_name
                routeName = TFGMRouteNames.parseFromSource(routeNameText+" "+longName.trim());
            } else {
                routeName = TFGMRouteNames.parseFromSource(routeNameText);
            }
            usedNames.add(routeName);
            final TramRouteId routeId = TramRouteId.create(routeName, idText);
            final TransportMode routeMode = routeName.isReplacementBus() ? TramReplacementBus : Tram;
            return new MutableRoute(routeId, longName, agency, routeMode);
        } else {
            // Buses
            return new MutableRoute(Route.createBasicRouteId(idText), routeNameText, longName, agency, transportMode);
        }

    }

    /***
     * Assume stationId from formStationId method in this class
     * @param stationId a valid station ID created by this entity factory
     * @param stopData the underlying GTFS stop data for this station
     * @return a new station
     */
    @Override
    public MutableStation createStation(final IdFor<Station> stationId, final StopData stopData) {

        final boolean isMetrolink = isMetrolinkTram(stopData);
        final String stationCode = stopData.getCode();

        final boolean hasNaptanRecord = haveNaptanEntryFor(stationCode);
        final NaptanRecord naptanRecord = hasNaptanRecord ? naptanRepository.getForActo(stationId) : null;

        final boolean isInterchange;
        final IdFor<NPTGLocality> areaId;
        final LatLong latLong;
        final GridPosition gridPosition;
        final boolean isCentral;
        if (hasNaptanRecord) {
                isInterchange = NaptanStopType.isInterchange(naptanRecord.getStopType());
                areaId = naptanRecord.getLocalityId();
                gridPosition = naptanRecord.getGridPosition();
                latLong = naptanRecord.getLatLong();
                isCentral = naptanRecord.isLocalityCenter();
        } else {
            if (naptanEnabled) {
                // might be missing if naptan only enabled for some transport modes, but no way to know station
                // transport modes here
                missingFromNaptan.add(stationId);
            }
            isInterchange = false;
            areaId = NPTGLocality.InvalidId();
            latLong = stopData.getLatLong();
            gridPosition = CoordinateTransforms.getGridPosition(latLong);
            isCentral = false;
        }

        final String cleanedName = cleanStationName(stopData); // remove embedded quotes

        final String stationName;
        if (isMetrolink) {
            stationName = removeMetrolinkPostfix(cleanedName);
        } else {
            if (hasNaptanRecord) {
                stationName = naptanRecord.getDisplayName();
            } else {
                stationName = cleanedName;
            }
        }

        return new MutableStation(stationId, areaId, workAroundName(stationName), latLong, gridPosition,
                getDataSourceId(), isInterchange, minChangeDuration, isCentral);
    }

    /***
     * If naptan enabled check if an entry available for this acto code
     * @param acto full acto code including platform
     * @return true, iff naptan enabled && has entry for the acto code
     */
    private boolean haveNaptanEntryFor(final String acto) {
        if (naptanEnabled) {
            // needs to be full ID here, including platform postfix
            return naptanRepository.containsActo(Station.createId(acto));
        }
        return false;
    }

    @Override
    public Optional<MutablePlatform> maybeCreatePlatform(final StopData stopData, final Station station) {
        if (!isMetrolinkTram(stopData)) {
            if (logger.isDebugEnabled()) {
                logger.debug("maybeCreatePlatform called for a non tfgm platform? " + stopData);
            }
            return Optional.empty();
        }

        if (!platformIds.containsKey(stopData.getId())) {
            logger.error("Could not find platformId for %s and %s".formatted(stopData,station));
            return Optional.empty();
        }

        final PlatformId platformId = platformIds.get(stopData.getId());
        final String platformNumber = platformId.getNumber();

        IdFor<NPTGLocality> areaId = NPTGLocality.InvalidId();
        LatLong latLong = stopData.getLatLong();
        GridPosition gridPosition = CoordinateTransforms.getGridPosition(latLong);

        if (naptanEnabled) {
            if (naptanRepository.containsActo(platformId)) {
                final NaptanRecord naptanData = naptanRepository.getForActo(platformId);
                areaId = naptanData.getLocalityId();
                gridPosition = naptanData.getGridPosition(); // TODO Add logging if there is a big diff in position data?
                latLong = naptanData.getLatLong();
            }
        }

//        final String platformName = removeMetrolinkPostfix(cleanStationName(stopData));
        final String platformName = station.getName();

        final MutablePlatform platform = new MutablePlatform(platformId, station, platformName,
                getDataSourceId(), platformNumber, areaId, latLong, gridPosition, station.isMarkedInterchange());

        return Optional.of(platform);
    }

    @Override
    public PlatformId getPlatformId(final StopTimeData stopTimeData) {
        if (platformIds.containsKey(stopTimeData.getStopId())) {
            return platformIds.get(stopTimeData.getStopId());
        } else {
            throw new RuntimeException("Did not find a platform id for " + stopTimeData);
        }
    }

    /***
     * find the TRAM station id from the full platform acto, this should include the platform number suffix
     * @param tramStopActo full acto code for Tram Platform
     * @return stationId or InvalidId if not found or valid
     */
    public IdFor<Station> getStationIdFromPlatformAction(final String tramStopActo) {
        if (!tramPlatformActoToStopId.containsKey(tramStopActo)) {
            return Station.InvalidId();
        }
        final String stopId = tramPlatformActoToStopId.get(tramStopActo);
        return stopIdToStationId.get(stopId);
    }

    @Override
    public MutableTrip createTrip(final TripData tripData, final MutableService service, final Route route, final TransportMode transportMode) {
        final String headSign = removeMetrolinkPostfix(tripData.getHeadsign());
        final MutableTrip trip = new MutableTrip(tripData.getTripId(), headSign, service, route, transportMode);
        service.addTrip(trip);
        return trip;
    }

    @Override
    public void logDiagnostics(final WriteableTransportData writeableTransportData) {
        ImmutableIdSet<Station> relevantMissing = missingFromNaptan.stream().
                filter(writeableTransportData::hasStationId).
                collect(IdSet.idCollector());
        if (!relevantMissing.isEmpty()) {
            logger.warn("The following stations ids were not found in naptan " + relevantMissing);
            missingFromNaptan.clear();
        }
        final EnumSet<TFGMRouteNames> names = EnumSet.allOf(TFGMRouteNames.class);
        names.removeAll(usedNames);
        if (!names.isEmpty()) {
            logger.warn("Unused TFGMRouteNames " + names);
        }
        if (!missingAPlatform.isEmpty()) {
            logger.error("The following stations id's did not have a platform (present as platform and non-platform maybe??) "
                + missingAPlatform);
        }

    }

    private String cleanStationName(final StopData stopData) {
        String text = stopData.getName();
        text = text.replace("\"", "").trim();
        return text;
    }

    @NotNull
    private static String removeMetrolinkPostfix(final String text) {
        if (text.endsWith(METROLINK_NAME_POSTFIX)) {
            return text.replace(METROLINK_NAME_POSTFIX, "").trim();
        } else {
            return text;
        }
    }

    public IdFor<Station> createStationIdAndPlatformId(final StopData stopData) {

        final String stopid = stopData.getId(); // numeric GTFS id
        final String acto = stopData.getCode(); // textual, for TFGM corresponds to ACTO i.e. 9400ZZMAALT1

        final IdFor<Station> result;
        if (isMetrolinkTram(stopData)) {
            tramPlatformActoToStopId.put(acto, stopid);
            // metrolink platform ids include platform as final digit, remove to give id of station itself
            final int index = acto.length()-1;
            char platformDigit = acto.charAt(index);
            if (Character.isDigit(platformDigit)) {
                // tfgm tram platform acto
                result = Station.createId(acto.substring(0, index));
                final PlatformId platformId = PlatformId.createId(result, platformDigit);
                platformIds.put(stopid, platformId);
            } else {
                // tfgm tram platform, but missing platform suffix
                logger.warn("Did not see numeric platform suffix for " + stopData);
                result = Station.createId(acto);
            }
        } else {
            // non tram, so just a plain station/stop acto
            result = Station.createId(acto);
        }

        stopIdToStationId.put(stopid, result);

        return result;
    }

    private boolean isMetrolinkTram(final StopData stopData) {
        return stopData.getCode().startsWith(METROLINK_ID_PREFIX);
    }

    // TODO Consolidate handling of various TFGM mappings and monitor if still needed
    // spelt different ways within data
    private String workAroundName(final String name) {
        if ("St Peters Square".equals(name)) {
            return "St Peter's Square";
        }
        return name;
    }

    @Override
    public GTFSTransportationType getRouteType(final RouteData routeData, final IdFor<Agency> agencyId) {
        final GTFSTransportationType routeType = routeData.getRouteType();
        final boolean isMetrolink = Agency.IsMetrolink(agencyId);
        final String shortName = routeData.getShortName();

        // NOTE: this data issue has been reported to TFGM
        if (isMetrolink && routeType!=GTFSTransportationType.tram) {
            if (shortName.equals(TFGMRouteNames.Constants.EXT2_IS_A_BUS)) {
                logger.warn("Ignoring route with metrolink agency but not a tram " + routeData);
                return routeType;
            } else {
                logger.error("METROLINK Agency seen with transport type " + routeType.name() + " for " + routeData);
                logger.warn("Setting transport type to " + GTFSTransportationType.tram.name() + " for " + routeData);
                return GTFSTransportationType.tram;
            }
        }

        // else if not caught about
        if (shortName.equals(TFGMRouteNames.Constants.EXT2_IS_A_BUS)) {
            throw new RuntimeException(TFGMRouteNames.Constants.EXT2_IS_A_BUS+" seen as a tram route?");
        }

        // NOTE: this data issue has been reported to TFGM
        if ( (routeType==GTFSTransportationType.tram) && (!isMetrolink) ) {
            logger.error("Tram transport type seen for non-metrolink agency for " + routeData);
            logger.warn("Setting transport type to " + GTFSTransportationType.bus.name() + " for " + routeData);
            return GTFSTransportationType.bus;
        }

        return routeType;

    }

}
