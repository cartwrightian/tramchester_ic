package com.tramchester.integration.repository;

import com.tramchester.ComponentContainer;
import com.tramchester.ComponentsBuilder;
import com.tramchester.config.TramchesterConfig;
import com.tramchester.domain.DataSourceID;
import com.tramchester.domain.Platform;
import com.tramchester.domain.Route;
import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.dates.TramDate;
import com.tramchester.domain.id.*;
import com.tramchester.domain.input.Trip;
import com.tramchester.domain.places.LocationType;
import com.tramchester.domain.places.NPTGLocality;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.presentation.LatLong;
import com.tramchester.domain.reference.TFGMRouteNames;
import com.tramchester.domain.reference.TransportMode;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.geo.CoordinateTransforms;
import com.tramchester.geo.GridPosition;
import com.tramchester.integration.testSupport.config.ConfigParameterResolver;
import com.tramchester.repository.InterchangeRepository;
import com.tramchester.repository.StationRepository;
import com.tramchester.repository.TripRepository;
import com.tramchester.repository.naptan.NaptanRepository;
import com.tramchester.testSupport.TestEnv;
import com.tramchester.testSupport.TramRouteHelper;
import com.tramchester.testSupport.conditional.DisabledUntilDate;
import com.tramchester.testSupport.reference.KnownLocality;
import com.tramchester.testSupport.testTags.AltrinchamLineTests;
import com.tramchester.testSupport.testTags.DataUpdateTest;
import com.tramchester.testSupport.testTags.MultiMode;
import org.apache.commons.collections4.SetUtils;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.*;
import java.util.stream.Collectors;

import static com.tramchester.domain.factory.TransportEntityFactoryForTFGM.METROLINK_ID_PREFIX;
import static com.tramchester.domain.reference.CentralZoneStation.StPetersSquare;
import static com.tramchester.domain.reference.TFGMRouteNames.*;
import static com.tramchester.domain.reference.TransportMode.Tram;
import static com.tramchester.domain.reference.TransportMode.TramReplacementBus;
import static com.tramchester.testSupport.reference.TramStations.*;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(ConfigParameterResolver.class)
@MultiMode
@DataUpdateTest
public class StationRepositoryTest {
    private static ComponentContainer componentContainer;

    private TramRouteHelper routeHelper;
    private TramDate when;
    private StationRepository stationRepository;
    private InterchangeRepository interchangeRepository;

    @BeforeAll
    static void onceBeforeAnyTestsRun(TramchesterConfig tramchesterConfig) {
        componentContainer = new ComponentsBuilder().create(tramchesterConfig, TestEnv.NoopRegisterMetrics());
        componentContainer.initialise();
    }

    @AfterAll
    static void OnceAfterAllTestsAreFinished() {
        componentContainer.close();
    }

    @BeforeEach
    void beforeEachTestRuns() {
        stationRepository = componentContainer.get(StationRepository.class);
        routeHelper = new TramRouteHelper(componentContainer);
        interchangeRepository = componentContainer.get(InterchangeRepository.class);

        when = TestEnv.testDay();
    }

    @AltrinchamLineTests
    @Test
    void shouldHaveExpectedStationsForRoute() {
        Route buryToAlty = routeHelper.getGreen(when);

        Set<Station> allStations = stationRepository.getStations(TransportMode.TramsOnly);

        IdSet<Station> dropOffs = allStations.stream().filter(station -> station.servesRouteDropOff(buryToAlty)).collect(IdSet.collector());

        int expectedNumStations = 26-1;

        assertEquals(expectedNumStations, dropOffs.size(), dropOffs.toString());

        assertTrue(dropOffs.contains(Altrincham.getId()));
        assertTrue(dropOffs.contains(Cornbrook.getId()));
        assertTrue(dropOffs.contains(Shudehill.getId()));

        assertTrue(dropOffs.contains(Bury.getId()));

        IdSet<Station> pickUps = allStations.stream().filter(station -> station.servesRoutePickup(buryToAlty)).collect(IdSet.collector());

        assertEquals(expectedNumStations, pickUps.size(), pickUps.toString());
        assertTrue(pickUps.contains(Bury.getId()));
        assertTrue(pickUps.contains(Cornbrook.getId()));
        assertTrue(pickUps.contains(Shudehill.getId()));
        assertTrue(pickUps.contains(Altrincham.getId()));
    }

    @DisabledUntilDate(year = 2026, month = 12, day = 15)
    @Test
    void shouldReproIssueWithShudehillAppearingOnRedRoute() {

        Station shudehill = Shudehill.from(stationRepository);

        @NotNull Set<TFGMRouteNames> lines = shudehill.getDropoffRoutes().stream().
                filter(route -> route.isAvailableOn(when)).
                filter(route -> route.getTransportMode()==Tram).
                map(route -> (TramRouteId)route.getId()).
                map(TramRouteId::getRouteName).
                collect(Collectors.toSet());

        assertEquals(5, lines.size(), lines.toString());

        assertFalse(lines.contains(Red), "Got " + Red.getShortName() + " in " + lines);

    }

    @Test
    void shouldHaveAtLeastOnePlatformForEveryStation() {
        Set<Station> stations = stationRepository.getStations(TransportMode.TramsOnly);
        Set<Station> noPlatforms = stations.stream().filter(station -> station.getPlatforms().isEmpty()).collect(Collectors.toSet());
        assertEquals(Collections.emptySet(),noPlatforms);
    }

    @Disabled("WIP - not clear if actually creates an issue")
    @Test
    void shouldCheckForTerminatingTripsAtNonInterchangeStations() {

        // some trips end at non-interchange stations i.e. early morning, late night, return to depots

        TripRepository repository = componentContainer.get(TripRepository.class);

        Set<Trip> allTips = repository.getTrips();

        List<Station> nonInterchanges = stationRepository.getAllStationStream().filter(station -> !interchangeRepository.isInterchange(station)).toList();

        Set<Station> results = new HashSet<>();

        nonInterchanges.forEach(station -> {
            IdFor<Station> stationId = station.getId();

            Set<Trip> tripsForStation = allTips.stream().
                    filter(trip -> trip.callsAt(stationId)).
                    collect(Collectors.toSet());

            long passingThroughOnly = tripsForStation.stream().
                    filter(trip -> !trip.firstStation().equals(stationId)).
                    filter(trip -> !trip.lastStation().equals(stationId)).count();

            List<Trip> terminatesHere = tripsForStation.stream().filter(trip -> trip.lastStation().equals(stationId)).toList();

            if ((passingThroughOnly!=0) && !terminatesHere.isEmpty()) {
                results.add(station);
            }
        });

        assertTrue(results.isEmpty(), HasId.asIds(results));
    }

    @Test
    void shouldEndOfLineGetStation() {

        NaptanRepository naptanRepository = componentContainer.get(NaptanRepository.class);
        boolean naptanEnabled = naptanRepository.isEnabled();

        assertTrue(stationRepository.hasStationId(Altrincham.getId()));

        Station station = Altrincham.from(stationRepository);
        assertEquals("Altrincham", station.getName());

        assertEquals(LocationType.Station, station.getLocationType());
        assertTrue(station.servesMode(Tram));
        // true during closures
        assertFalse(station.servesMode(TramReplacementBus));
        assertTrue(station.isActive());
        assertFalse(station.isMarkedInterchange());

        assertTrue(station.hasDropoff());
        assertTrue(station.hasPickup());

        assertEquals(TramDuration.ofMinutes(1), station.getMinChangeDuration());

        double delta = naptanEnabled ? 0.01 : 0.0001;
        LatLong expectedLatLong = Altrincham.getLatLong();
        assertEquals(expectedLatLong.getLat(), station.getLatLong().getLat(), delta);
        assertEquals(expectedLatLong.getLon(), station.getLatLong().getLon(), delta);

        if (!naptanEnabled) {
            // naptan position differ from tfgm
            GridPosition expectedGrid = CoordinateTransforms.getGridPosition(expectedLatLong);
            assertEquals(expectedGrid, station.getGridPosition());
        }

        assertEquals(DataSourceID.tfgm, station.getDataSourceID());

        if (naptanEnabled) {
            assertEquals(KnownLocality.Altrincham.getLocalityId(), station.getLocalityId());
            assertTrue(station.isCentral());
        } else {
            // Next two depend on naptan for "real" results
            assertEquals(NPTGLocality.InvalidId(), station.getLocalityId());
            assertFalse(station.isCentral());
        }

        final IdFor<Platform> expectedId = PlatformId.createId(Altrincham.getId(), "1");

        // platform
        assertTrue(station.hasPlatforms());
        assertEquals(1, station.getPlatforms().size());
        final Optional<Platform> maybePlatformOne = station.getPlatforms().
                stream().filter(platform -> platform.getId().equals(expectedId))
                .findFirst();
        assertTrue(maybePlatformOne.isPresent());

        Platform platformOne = maybePlatformOne.get();

        assertEquals(expectedId, platformOne.getId());
        assertEquals( "1", platformOne.getPlatformNumber());
        assertEquals( "Altrincham platform 1", platformOne.getName());

        assertEquals(station.getDataSourceID(), platformOne.getDataSourceID());
        assertEquals(LocationType.Platform, platformOne.getLocationType());
    }

    @Test
    void shouldHaveExpectedPickupAndDropoffForCornbrook() {
        Station station = Cornbrook.from(stationRepository);

        assertTrue(station.hasDropoff());
        assertTrue(station.hasPickup());

        Set<TFGMRouteNames> expected = new HashSet<>(
                Arrays.asList(
                        Green,
                        //Blue,
                        Navy,
                        Red,
                        Purple,
                        Pink));

        // closures and changes, summer 2026
        expected.add(Yellow);

        Set<TFGMRouteNames> pickups = station.getPickupRoutes().stream().
                //filter(route -> route.isAvailableOn(when)).
                map(Route::getId).
                map(routeId -> ((TramRouteId) routeId).getRouteName()).
                filter(routeName -> !routeName.isReplacementBus()).
                collect(Collectors.toSet());

        Set<TFGMRouteNames> mismatch = SetUtils.disjunction(expected, pickups);

        assertEquals(Collections.emptySet(), mismatch, "expected " + expected + "\n found " + pickups);

        Set<TFGMRouteNames> dropOffs = station.getDropoffRoutes().stream().
                //filter(route -> route.isAvailableOn(when)).
                map(Route::getId).
                map(routeId -> ((TramRouteId) routeId).getRouteName()).
                filter(routeName -> !routeName.isReplacementBus()).
                collect(Collectors.toSet());

        assertEquals(expected.size(), dropOffs.size());
        assertTrue(pickups.containsAll(dropOffs));
    }

    @AltrinchamLineTests
    @Test
    void shouldHaveExpectedPickupAndDropoffForOneStation() {
        Station station = TraffordCentre.from(stationRepository);

        Route red = routeHelper.getRed(when);

        assertTrue(station.hasDropoff());
        assertTrue(station.hasPickup());

        IdSet<Route> pickups = station.getPickupRoutes().stream().
            filter(route -> route.isAvailableOn(when)).
            collect(IdSet.collector());
        assertEquals(1, pickups.size());
        assertTrue(pickups.contains(red.getId()), pickups.toString());

        ImmutableIdSet<Route> dropOffs = station.getDropoffRoutes().stream().
            filter(route -> route.isAvailableOn(when)).
            collect(IdSet.collector());
            
        assertEquals(1, dropOffs.size());
        assertTrue(pickups.contains(red.getId()));
    }

    @Test
    void shouldHaveExpectedPickupAndDropOffsForMediaCity() {

        //TramDate date = TramDate.of(2026, 8, 22);
        // seen issues here
        Station mediaCity = MediaCityUK.from(stationRepository);

        Set<TFGMRouteNames> dropOffs = mediaCity.getDropoffRoutes().stream().
                map(route -> (TramRouteId)route.getId()).
                map(TramRouteId::getRouteName).
                collect(Collectors.toSet());

        // 1->3 closures
        assertEquals(1, dropOffs.size(), dropOffs.toString());
        assertTrue(dropOffs.contains(Yellow), "Missing from " + dropOffs);

        Set<Route> availableDropoffs = mediaCity.getDropoffRoutes().stream().
                filter(route -> route.isAvailableOn(when)).collect(Collectors.toSet());

        assertFalse(availableDropoffs.isEmpty());

        Set<TFGMRouteNames> pickUps = mediaCity.getPickupRoutes().stream().
                map(route -> (TramRouteId)route.getId()).
                map(TramRouteId::getRouteName).
                collect(Collectors.toSet());

        // 1->2 closures
        assertEquals(1, pickUps.size(), pickUps.toString());
        assertTrue(pickUps.contains(Yellow), "Missing from " + pickUps);

        Set<Route> availablePickups = mediaCity.getPickupRoutes().stream().
                filter(route -> route.isAvailableOn(when)).collect(Collectors.toSet());

        assertFalse(availablePickups.isEmpty());

    }

    @Test
    void reproIssueWithSaleAppearingWithAndWithoutPlatformNumbers() {
        assertTrue(stationRepository.hasStationId(Sale.getId()));
        assertFalse(stationRepository.hasStationId(Station.createId("9400ZZMASL")));
    }

    @Test
    void shouldNotHaveDuplicatedNames() {
        Map<String, IdSet<Station>> map = new HashMap<>();
        stationRepository.getStations().forEach(station -> {
            String name = station.getName();
            if (!map.containsKey(name)) {
                map.put(name, new IdSet<>());
            }
            map.get(name).add(station.getId());
        });

        Map<String, IdSet<Station>> results = map.entrySet().stream().
                filter(entry -> entry.getValue().size() > 1).
                collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

        assertTrue(results.isEmpty(), "Too many stations " + results);

    }

    @Test
    void shouldHaveExpectedFormatAndLengthForAllTramStationIds() {

        // TODO similar test for train?

        Set<Station> stations = stationRepository.getStations(ImmutableEnumSet.of(Tram));

        Set<String> rawIds = stations.stream().
                map(station -> station.getId().getGraphId()).collect(Collectors.toSet());

        String prefix = METROLINK_ID_PREFIX + "MA";

        assertTrue(rawIds.stream().allMatch(txt -> txt.startsWith(prefix)));

        Set<String> wrongLen = stations.stream().
                map(station -> station.getId().getGraphId()).
                filter(text -> text.length() != prefix.length() + 3).
                collect(Collectors.toSet());

        assertTrue(wrongLen.isEmpty(), "Wrong length: " + wrongLen);
    }

    @AltrinchamLineTests
    @Test
    void shouldHaveOverlapRoutesForAshtonAndEtihad() {
        Station etihad = Etihad.from(stationRepository);
        Station ashton = Ashton.from(stationRepository);

        Set<Route> etihadRoutes = etihad.getPickupRoutes();
        Set<Route> ashtonRoutes = ashton.getDropoffRoutes();

        SetUtils.SetView<Route> both = SetUtils.intersection(etihadRoutes, ashtonRoutes);
        assertFalse(both.isEmpty());

        // tram map show blue, data says yellow
        Route expected = routeHelper.getBlue(when);
        assertTrue(both.contains(expected), "Did not find " + expected.getId() + " in " + HasId.asIds(both));
    }

    @Test
    @Disabled("naptan load is disabled for trams")
    void shouldHaveLocalityForCityCenterStop() {
        Station station = stationRepository.getStationById(StPetersSquare.getId());
        assertEquals(KnownLocality.ManchesterCityCentre.getId(), station.getLocalityId());
    }

}
