package com.tramchester.integration.resources;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tramchester.App;
import com.tramchester.GuiceContainerDependencies;
import com.tramchester.config.TramchesterConfig;
import com.tramchester.domain.StationClosures;
import com.tramchester.domain.id.IdForDTO;
import com.tramchester.domain.places.LocationType;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.presentation.DTO.*;
import com.tramchester.domain.presentation.DTO.query.StationQueryDTO;
import com.tramchester.domain.presentation.LatLong;
import com.tramchester.domain.presentation.RecentJourneys;
import com.tramchester.domain.presentation.Timestamped;
import com.tramchester.integration.testSupport.APIClient;
import com.tramchester.integration.testSupport.APIClientFactory;
import com.tramchester.integration.testSupport.IntegrationAppExtension;
import com.tramchester.integration.testSupport.tram.ResourceTramTestConfig;
import com.tramchester.repository.StationRepository;
import com.tramchester.resources.StationResource;
import com.tramchester.testSupport.TestEnv;
import com.tramchester.testSupport.TramAppTestExtension;
import com.tramchester.testSupport.reference.TramStations;
import com.tramchester.testSupport.testTags.TramApp;
import jakarta.ws.rs.core.Cookie;
import jakarta.ws.rs.core.GenericType;
import jakarta.ws.rs.core.Response;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

import static com.tramchester.domain.reference.TransportMode.Bus;
import static com.tramchester.domain.reference.TransportMode.Tram;
import static com.tramchester.testSupport.reference.KnownLocations.nearMarketStreet;
import static com.tramchester.testSupport.reference.TramStations.*;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(TramAppTestExtension.class)
class StationResourceTest {

    @TramApp
    private static IntegrationAppExtension appExtension =
            new IntegrationAppExtension(new ResourceTramTestConfig<>(StationResource.class));

    private static APIClientFactory factory;

    private final ObjectMapper mapper = new ObjectMapper();
    private StationRepository stationRepository;
    private TramchesterConfig config;

    @BeforeAll
    public static void onceBeforeAll() {
        factory =  appExtension.getApiClientFactory();
    }

    @BeforeEach
    void beforeEachTestRuns() {
        App app =  appExtension.getApplication();
        GuiceContainerDependencies dependencies = app.getDependencies();
        stationRepository = dependencies.get(StationRepository.class);
        config = dependencies.get(TramchesterConfig.class);
    }

    @AfterAll
    public static void onceAfterAllTestsRun() {
        appExtension.after();
        appExtension = null;
    }

    @Test
    void shouldGetSingleStationWithPlatforms() {
        TramStations stPetersSquare = TramStations.StPetersSquare;

        String stationId = stPetersSquare.getRawId();
        String endPoint = "stations/" + stationId;
        Response response = APIClient.getApiResponse(factory, endPoint);
        Assertions.assertEquals(200,response.getStatus());
        LocationDTO result = response.readEntity(LocationDTO.class);

        Assertions.assertEquals(stPetersSquare.getIdForDTO(), result.getId());

        List<PlatformDTO> platforms = result.getPlatforms();

        Assertions.assertEquals(4, platforms.size());
        List<String> platformIds = platforms.stream().
                map(PlatformDTO::getId).
                map(IdForDTO::getActualId).
                toList();

        Assertions.assertTrue(platformIds.contains(stationId+"1"));
        Assertions.assertTrue(platformIds.contains(stationId+"2"));

        Assertions.assertTrue(platformIds.contains(stationId+"3"));

        Assertions.assertTrue(platformIds.contains(stationId+"4"));

        List<RouteRefDTO> routeRefDTOS = result.getRoutes();

        assertFalse(routeRefDTOS.isEmpty());

        Station station = stationRepository.getStationById(stPetersSquare.getId());
        int stationRoutesNumber = station.getPickupRoutes().size() + station.getDropoffRoutes().size();

        assertEquals(routeRefDTOS.size(),stationRoutesNumber);

    }

    @Test
    void shouldGetTramStations() {
        Response result = APIClient.getApiResponse(factory, "stations/mode/Tram");

        assertEquals(200, result.getStatus());

        List<LocationRefDTO> results = result.readEntity(new GenericType<>() {});

        Set<IdForDTO> expectedIds = stationRepository.getStationsServing(Tram).stream().
                map(IdForDTO::createFor).
                collect(Collectors.toSet());

        assertEquals(expectedIds.size(), results.size());

        List<IdForDTO> resultIds = results.stream().
                map(LocationRefDTO::getId).
                toList();
        assertTrue(expectedIds.containsAll(resultIds));

        ArrayList<LocationRefDTO> sortedResults = new ArrayList<>(results);
        sortedResults.sort(Comparator.comparing(item -> item.getName().toLowerCase()));

        for (int i = 0; i < sortedResults.size(); i++) {
            assertEquals(results.get(i), sortedResults.get(i), "not sorted");
        }

    }

    @Test
    void shouldGetStationViaPost() {
        StationQueryDTO payload = new StationQueryDTO(EnumSet.of(Tram, Bus), null, true);
        Response result = APIClient.postAPIRequest(factory, "stations/mode", payload);

        StationQueryResponseDTO results = result.readEntity(StationQueryResponseDTO.class);

        Set<IdForDTO> expectedIds = stationRepository.getStationsServing(Tram).stream().
                map(IdForDTO::createFor).
                collect(Collectors.toSet());

        assertTrue(results.getNearby().isEmpty());

        List<LocationRefDTO> stops = results.getStops();
        assertEquals(expectedIds.size(), stops.size());

        List<IdForDTO> resultIds = stops.stream().
                map(LocationRefDTO::getId).
                toList();

        assertTrue(expectedIds.containsAll(resultIds));
    }

    @Test
    void shouldGetStationButExcludeViaPost() {
        StationQueryDTO payload = new StationQueryDTO(EnumSet.of(Tram, Bus), null, false);
        Response result = APIClient.postAPIRequest(factory, "stations/mode", payload);

        StationQueryResponseDTO results = result.readEntity(StationQueryResponseDTO.class);

        assertTrue(results.getNearby().isEmpty());

        List<LocationRefDTO> stops = results.getStops();
        assertTrue(stops.isEmpty());
    }

    @Test
    void shouldGetStationAndNearbyViaPost() {
        StationQueryDTO payload = new StationQueryDTO(EnumSet.of(Tram, Bus), nearMarketStreet.latLong(), true);
        Response result = APIClient.postAPIRequest(factory, "stations/mode", payload);

        StationQueryResponseDTO results = result.readEntity(StationQueryResponseDTO.class);

        Set<IdForDTO> expectedIds = stationRepository.getStationsServing(Tram).stream().
                map(IdForDTO::createFor).
                collect(Collectors.toSet());

        List<LocationRefDTO> stops = results.getStops();
        assertEquals(expectedIds.size(), stops.size());

        List<IdForDTO> resultIds = stops.stream().
                map(LocationRefDTO::getId).
                toList();

        assertTrue(expectedIds.containsAll(resultIds));

        List<LocationRefDTO> nearby = results.getNearby();
        assertFalse(nearby.isEmpty());

        Set<IdForDTO> nearbyIds = nearby.stream().map(LocationRefDTO::getId).collect(Collectors.toSet());
        assertTrue(nearbyIds.contains(MarketStreet.getIdForDTO()));
        assertTrue(nearbyIds.contains(PiccadillyGardens.getIdForDTO()));
    }

    @Test
    void shouldGetStationAndRecentViaPost() throws JsonProcessingException {
        Cookie cookie = createRecentsCookieFor(TramStations.Altrincham, TramStations.Bury, TramStations.ManAirport);

        StationQueryDTO payload = new StationQueryDTO(EnumSet.of(Tram, Bus), null, true);
        Response result = APIClient.postAPIRequest(factory, "stations/mode", payload, List.of(cookie));

        StationQueryResponseDTO results = result.readEntity(StationQueryResponseDTO.class);

        Set<IdForDTO> expectedIds = stationRepository.getStationsServing(Tram).stream().
                map(IdForDTO::createFor).
                collect(Collectors.toSet());

        List<LocationRefDTO> stops = results.getStops();
        assertEquals(expectedIds.size(), stops.size());

        List<IdForDTO> resultIds = stops.stream().
                map(LocationRefDTO::getId).
                toList();

        assertTrue(expectedIds.containsAll(resultIds));

        List<LocationRefDTO> recent = results.getRecent();
        assertFalse(recent.isEmpty());

        Set<IdForDTO> recentIds = recent.stream().map(LocationRefDTO::getId).collect(Collectors.toSet());
        assertTrue(recentIds.contains(Altrincham.getIdForDTO()));
        assertTrue(recentIds.contains(Bury.getIdForDTO()));
        assertTrue(recentIds.contains(ManAirport.getIdForDTO()));

    }

    @Disabled("Need a resource test where can inject closed station config")
    @Test
    void shouldGetClosedStations() {
        Response result = APIClient.getApiResponse(factory, "stations/closures");

        assertEquals(200, result.getStatus());

        List<StationClosureDTO> response = result.readEntity(new GenericType<>() {});

        Set<StationClosures> expected = config.getGtfsSourceConfig().stream().
                flatMap(source -> source.getStationClosures().stream()).
                collect(Collectors.toSet());

        // TODO going to need to move this into own test fixture with config for closed stations
        assertFalse(expected.isEmpty());

        assertEquals(expected.size(), response.size());

        response.forEach(stationClosureDTO -> {
            assertNotNull(stationClosureDTO.getAllDay());
            assertTrue(stationClosureDTO.getAllDay());

            assertNull(stationClosureDTO.getBeginTime());
            assertNull(stationClosureDTO.getEndTime());

            assertEquals(LocalDate.of(2024,7,24), stationClosureDTO.getBegin());
            assertEquals(LocalDate.of(2024,8,19), stationClosureDTO.getEnd());
        });

    }

    @Test
    void shouldGetTramStation304response() {
        Response resultA = APIClient.getApiResponse(factory, "stations/mode/Tram");
        assertEquals(200, resultA.getStatus());

        final Date lastMod = resultA.getLastModified();

        Response resultB = APIClient.getApiResponse(factory, "stations/mode/Tram", lastMod);
        assertEquals(304, resultB.getStatus());
    }

    @Test
    void shouldGetAllStationsWithDetails() {
        Response response = APIClient.getApiResponse(factory, "stations/all");
        assertEquals(200, response.getStatus());

        List<LocationDTO> results = response.readEntity(new GenericType<>() {});

        assertEquals(stationRepository.getStationsServing(Tram).size(), results.size());

        Station stPeters = TramStations.StPetersSquare.from(stationRepository);
        IdForDTO expected = new IdForDTO(stPeters.getId());

        Optional<LocationDTO> found = results.stream().
                filter(item -> item.getId().equals(expected)).findFirst();

        assertTrue(found.isPresent());

        LocationDTO result = found.get();

        assertEquals(LocationType.Station, result.getLocationType());
        assertEquals(stPeters.getPlatforms().size(), result.getPlatforms().size());

        // WIP
        //assertTrue(result.getIsInterchange());
    }

    @Test
    void shouldGetBusStations() {
        Response result = APIClient.getApiResponse(factory, "stations/mode/Bus");

        assertEquals(200, result.getStatus());

        // buses disabled, but should still get a list back, albeit empty
        List<LocationRefDTO> results = result.readEntity(new GenericType<>() {});
        assertEquals(0, results.size());
    }

    @Test
    void should404ForUnknownMode() {
        Response result = APIClient.getApiResponse(factory, "stations/mode/Jumping");
        assertEquals(404, result.getStatus());
    }

    @Test
    void shouldGetNearestStationsNoModeGiven() {

        LatLong place = nearMarketStreet.latLong();
        Response result = APIClient.getApiResponse(factory, String.format("stations/near?lat=%s&lon=%s",
                place.getLat(), place.getLon()));
        assertEquals(200, result.getStatus());

        List<LocationRefDTO> stationList = result.readEntity(new GenericType<>() {});

        assertEquals(5,stationList.size());
        Set<IdForDTO> ids = stationList.stream().
                map(LocationRefDTO::getId).
                collect(Collectors.toSet());

        assertTrue(ids.contains(TramStations.PiccadillyGardens.getIdForDTO()), ids.toString());
//        assertTrue(ids.contains(TramStations.Piccadilly.getIdForDTO()), ids.toString());

        assertTrue(ids.contains(TramStations.StPetersSquare.getIdForDTO()), ids.toString());
        assertTrue(ids.contains(TramStations.ExchangeSquare.getIdForDTO()), ids.toString());

        assertTrue(ids.contains(TramStations.Shudehill.getIdForDTO()));
        assertTrue(ids.contains(MarketStreet.getIdForDTO()));
    }

    @Test
    void shouldGetNearestStationsWithModeGiven() {

        LatLong place = nearMarketStreet.latLong();
        Response result = APIClient.getApiResponse(factory, String.format("stations/near/Tram?lat=%s&lon=%s",
                place.getLat(), place.getLon()));
        assertEquals(200, result.getStatus());

        List<LocationRefDTO> stationList = result.readEntity(new GenericType<>() {});

        assertEquals(5,stationList.size());
        Set<IdForDTO> ids = stationList.stream().
                map(LocationRefDTO::getId).
                collect(Collectors.toSet());

        assertTrue(ids.contains(TramStations.PiccadillyGardens.getIdForDTO()), ids.toString());

        assertTrue(ids.contains(TramStations.StPetersSquare.getIdForDTO()), ids.toString());
        assertTrue(ids.contains(TramStations.ExchangeSquare.getIdForDTO()), ids.toString());

        assertTrue(ids.contains(TramStations.Shudehill.getIdForDTO()));
        assertTrue(ids.contains(MarketStreet.getIdForDTO()));

    }

    @Test
    void shouldGetRecentStationsNoModes() throws JsonProcessingException {
        Cookie cookie = createRecentsCookieFor(TramStations.Altrincham, TramStations.Bury, TramStations.ManAirport);

        // All
        Response result = APIClient.getApiResponse(factory, "stations/recent", List.of(cookie));
        assertEquals(200, result.getStatus());

        List<LocationRefDTO> stationDtos = result.readEntity(new GenericType<>() {});

        assertEquals(3, stationDtos.size());

        Set<IdForDTO> ids = stationDtos.stream().
                map(LocationRefDTO::getId).
                collect(Collectors.toSet());

        assertTrue(ids.contains(TramStations.Altrincham.getIdForDTO()));
        assertTrue(ids.contains(TramStations.Bury.getIdForDTO()));
        assertTrue(ids.contains(TramStations.ManAirport.getIdForDTO()));
    }

    @Test
    void shouldGetRecentStationsWithModes() throws JsonProcessingException {
        Cookie cookie = createRecentsCookieFor(TramStations.Altrincham, TramStations.Bury, TramStations.ManAirport);

        // same mode, but tests list parsing
        Response result = APIClient.getApiResponse(factory, "stations/recent?modes=Tram,Tram", List.of(cookie));
        assertEquals(200, result.getStatus());

        List<LocationRefDTO> stationDtos = result.readEntity(new GenericType<>() {});

        assertEquals(3, stationDtos.size());

        Set<IdForDTO> ids = stationDtos.stream().
                map(LocationRefDTO::getId).
                collect(Collectors.toSet());

        assertTrue(ids.contains(TramStations.Altrincham.getIdForDTO()));
        assertTrue(ids.contains(TramStations.Bury.getIdForDTO()));
        assertTrue(ids.contains(TramStations.ManAirport.getIdForDTO()));
    }

    @NotNull
    private Cookie createRecentsCookieFor(TramStations... stations) throws JsonProcessingException {
        RecentJourneys recentJourneys = new RecentJourneys();

        Set<Timestamped> recents = new HashSet<>();
        for (TramStations station : stations) {
            Timestamped timestamped = new Timestamped(station.getLocationId(), TestEnv.LocalNow(), LocationType.Station);
            recents.add(timestamped);
        }
        recentJourneys.setTimestamps(recents);

        String recentAsString = RecentJourneys.encodeCookie(mapper,recentJourneys);
        return new Cookie("tramchesterRecent", recentAsString);
    }

}
