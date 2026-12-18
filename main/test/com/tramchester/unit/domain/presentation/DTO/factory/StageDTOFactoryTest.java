package com.tramchester.unit.domain.presentation.DTO.factory;

import com.tramchester.domain.DataSourceID;
import com.tramchester.domain.MutableService;
import com.tramchester.domain.Route;
import com.tramchester.domain.Service;
import com.tramchester.domain.dates.TramDate;
import com.tramchester.domain.id.IdForDTO;
import com.tramchester.domain.id.StringIdFor;
import com.tramchester.domain.input.MutableTrip;
import com.tramchester.domain.input.Trip;
import com.tramchester.domain.places.Location;
import com.tramchester.domain.places.MyLocation;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.presentation.DTO.LocationRefWithPosition;
import com.tramchester.domain.presentation.DTO.SimpleStageDTO;
import com.tramchester.domain.presentation.DTO.VehicleStageDTO;
import com.tramchester.domain.presentation.DTO.factory.DTOFactory;
import com.tramchester.domain.presentation.DTO.factory.RailHeadsignFactory;
import com.tramchester.domain.presentation.DTO.factory.StageDTOFactory;
import com.tramchester.domain.presentation.TransportStage;
import com.tramchester.domain.presentation.TravelAction;
import com.tramchester.domain.reference.TransportMode;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.domain.time.TramTime;
import com.tramchester.domain.transportStages.ConnectingStage;
import com.tramchester.domain.transportStages.VehicleStage;
import com.tramchester.domain.transportStages.WalkingFromStationStage;
import com.tramchester.domain.transportStages.WalkingToStationStage;
import com.tramchester.testSupport.TestEnv;
import org.easymock.EasyMock;
import org.easymock.EasyMockSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static com.tramchester.testSupport.reference.KnownLocations.nearAltrincham;
import static com.tramchester.testSupport.reference.TramStations.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class StageDTOFactoryTest extends EasyMockSupport {

    private StageDTOFactory factory;
    private TramDate when;
    private DTOFactory stationDTOFactory;
    private RailHeadsignFactory railHeadsignFactory;
//    private BusReplacementRepository busReplacementRepository;

    @BeforeEach
    void beforeEachTestRun() {
        stationDTOFactory = createMock(DTOFactory.class);
        railHeadsignFactory = createMock(RailHeadsignFactory.class);
//        busReplacementRepository = createMock(BusReplacementRepository.class);
        factory = new StageDTOFactory(stationDTOFactory, railHeadsignFactory);
        when = TestEnv.testDay();
    }

    @SuppressWarnings("JUnitTestMethodWithNoAssertions")
    @Test
    void shouldCreateStageDTOCorrectlyForWalkingFromStation() {
        MyLocation location = nearAltrincham.location();

        WalkingFromStationStage stage = new WalkingFromStationStage(Altrincham.fake(), location, TramDuration.ofMinutes(15),
                TramTime.of(8,11));

        EasyMock.expect(stationDTOFactory.createLocationRefWithPosition(Altrincham.fake())).
                andReturn(new LocationRefWithPosition(Altrincham.fake()));
        EasyMock.expect(stationDTOFactory.createLocationRefWithPosition(Altrincham.fake())).
                andReturn(new LocationRefWithPosition(Altrincham.fake()));
        EasyMock.expect(stationDTOFactory.createLocationRefWithPosition(location)).
                andReturn(new LocationRefWithPosition(location));

        replayAll();
        SimpleStageDTO build = factory.build(stage, TravelAction.WalkTo, "Walk to", when);
        checkValues(stage, build, false, TravelAction.WalkTo, stage.getHeadSign());
        verifyAll();

        assertEquals("Walk to", build.getActionText());

    }

    @Test
    void shouldCreateStageDTOCorrectlyForWalkingToStation() {
        Location<?> location = nearAltrincham.location();

        WalkingToStationStage stage = new WalkingToStationStage(location, Altrincham.fake(), TramDuration.ofMinutes(15),
                TramTime.of(8,11));

        EasyMock.expect(stationDTOFactory.createLocationRefWithPosition(Altrincham.fake())).
                andReturn(new LocationRefWithPosition(Altrincham.fake()));
        EasyMock.expect(stationDTOFactory.createLocationRefWithPosition(Altrincham.fake())).
                andReturn(new LocationRefWithPosition(Altrincham.fake()));
        EasyMock.expect(stationDTOFactory.createLocationRefWithPosition(location)).
                andReturn(new LocationRefWithPosition(location));

        replayAll();
        SimpleStageDTO build = factory.build(stage, TravelAction.WalkTo, "Walk to", when);
        checkValues(stage, build, false, TravelAction.WalkTo, "");
        verifyAll();

        assertEquals("Walk to", build.getActionText());

    }

    @Test
    void shouldCreateStageDTOCorrectlyForConnection() {
        ConnectingStage<Station, Station> connectingStage = new ConnectingStage<>(Altrincham.fake(), NavigationRoad.fake(),
                TramDuration.ofMinutes(1), TramTime.of(10,42) );

        EasyMock.expect(stationDTOFactory.createLocationRefWithPosition(Altrincham.fake())).
                andReturn(new LocationRefWithPosition(Altrincham.fake()));
        EasyMock.expect(stationDTOFactory.createLocationRefWithPosition(Altrincham.fake())).
                andReturn(new LocationRefWithPosition(Altrincham.fake()));
        EasyMock.expect(stationDTOFactory.createLocationRefWithPosition(NavigationRoad.fake())).
                andReturn(new LocationRefWithPosition(NavigationRoad.fake()));

        replayAll();
        SimpleStageDTO build = factory.build(connectingStage, TravelAction.ConnectTo,"Walk to",when);
        checkValues(connectingStage, build, false, TravelAction.ConnectTo, connectingStage.getHeadSign());
        verifyAll();

        assertEquals("Walk to", build.getActionText());

    }

    @Test
    void shouldCreateStageDTOCorrectlyForTransportStage() {
        Route testRoute = TestEnv.getTramTestRoute();
        Service service = MutableService.build(Service.createId("svcId"), DataSourceID.tfgm);
        Trip trip = MutableTrip.build(Trip.createId("trip_id"), "headSign", service, testRoute);

        List<Integer> stopCallIndexes = Arrays.asList(1,2,3,4);

        Station firstStation = MarketStreet.fakeWithPlatform(1, when);

        VehicleStage vehicleStage = new VehicleStage(firstStation, testRoute,
                TransportMode.Tram, trip, TramTime.of(0, 0), Bury.fake(),
                stopCallIndexes
        );
        vehicleStage.setCost(TramDuration.ofMinutes(5));

        vehicleStage.setBoardingPlatform(TestEnv.findOnlyPlatform(firstStation));

        //EasyMock.expect(busReplacementRepository.isReplacement(testRoute.getId())).andReturn(false);

        EasyMock.expect(stationDTOFactory.createLocationRefWithPosition(firstStation)).
                andStubReturn(new LocationRefWithPosition(firstStation));
        EasyMock.expect(stationDTOFactory.createLocationRefWithPosition(Bury.fake())).
                andReturn(new LocationRefWithPosition(Bury.fake()));

        replayAll();
        SimpleStageDTO stageDTO = factory.build(vehicleStage, TravelAction.Board, "Board Tram", when);
        verifyAll();

        checkValues(vehicleStage, stageDTO, true, TravelAction.Board, "headSign");

        assertEquals("Board Tram", stageDTO.getActionText());

        assertInstanceOf(VehicleStageDTO.class, stageDTO);

        VehicleStageDTO vehicleStageDTO = (VehicleStageDTO) stageDTO;

        assertEquals(IdForDTO.createFor(trip), vehicleStageDTO.getTripId());
    }

    @Test
    void shouldCreateStageDTOCorrectlyForTrainTransportStage() {
        Route testRoute = TestEnv.getTrainTestRoute(StringIdFor.createId("railRouteId", Route.class),
                "train route A");

        Service service = MutableService.build(Service.createId("svcId"), DataSourceID.openRailData);
        Trip trip = MutableTrip.build(Trip.createId("trip_id"), "headSign", service, testRoute);

        List<Integer> stopCallIndexes = Arrays.asList(1,2,3,4);

        Station firstStation = MarketStreet.fakeWithPlatform(1, when);

        VehicleStage vehicleStage = new VehicleStage(firstStation, testRoute,
                TransportMode.Train, trip, TramTime.of(0, 0), Bury.fake(),
                stopCallIndexes
        );
        vehicleStage.setCost(TramDuration.ofMinutes(5));

        vehicleStage.setBoardingPlatform(TestEnv.findOnlyPlatform(firstStation));

        EasyMock.expect(stationDTOFactory.createLocationRefWithPosition(firstStation)).
                andStubReturn(new LocationRefWithPosition(firstStation));
        EasyMock.expect(stationDTOFactory.createLocationRefWithPosition(Bury.fake())).
                andReturn(new LocationRefWithPosition(Bury.fake()));

        EasyMock.expect(railHeadsignFactory.getFor(vehicleStage)).andReturn("trainHeadSign");

        replayAll();
        SimpleStageDTO stageDTO = factory.build(vehicleStage, TravelAction.Board, "Board Train",when);
        verifyAll();

        checkValues(vehicleStage, stageDTO, true, TravelAction.Board, "trainHeadSign");

        assertEquals("Board Train", stageDTO.getActionText());

        assertInstanceOf(VehicleStageDTO.class, stageDTO);

        VehicleStageDTO vehicleStageDTO = (VehicleStageDTO) stageDTO;

        assertEquals(IdForDTO.createFor(trip), vehicleStageDTO.getTripId());
    }

    @Test
    void shouldCreateStageDTOCorrectlyForBusReplacementStage() {
        Route testRoute = TestEnv.getTramTestRoute();

        Service service = MutableService.build(Service.createId("svcId"), DataSourceID.tfgm);
        Trip trip = MutableTrip.build(Trip.createId("trip_id"), "headSign", service, testRoute);

        List<Integer> stopCallIndexes = Arrays.asList(1,2,3,4);

        Station firstStation = MarketStreet.fakeWithPlatform(1, when);

        VehicleStage vehicleStage = new VehicleStage(firstStation, testRoute,
                TransportMode.TramReplacementBus, trip, TramTime.of(0, 0), Bury.fake(),
                stopCallIndexes
        );
        vehicleStage.setCost(TramDuration.ofMinutes(5));

        vehicleStage.setBoardingPlatform(TestEnv.findOnlyPlatform(firstStation));

        //EasyMock.expect(busReplacementRepository.isReplacement(testRoute.getId())).andReturn(true);

        EasyMock.expect(stationDTOFactory.createLocationRefWithPosition(firstStation)).
                andStubReturn(new LocationRefWithPosition(firstStation));
        EasyMock.expect(stationDTOFactory.createLocationRefWithPosition(Bury.fake())).
                andReturn(new LocationRefWithPosition(Bury.fake()));

        replayAll();
        SimpleStageDTO stageDTO = factory.build(vehicleStage, TravelAction.Board, "Board Replacement Bus",when);
        verifyAll();

        assertEquals(TransportMode.TramReplacementBus, stageDTO.getMode());
        assertEquals("Board Replacement Bus", stageDTO.getActionText());
    }

    private void checkValues(TransportStage<?,?> stage, SimpleStageDTO dto, boolean hasPlatform, TravelAction action,
                             String expectedHeadsign) {
        assertEquals(IdForDTO.createFor(stage.getActionStation()), dto.getActionStation().getId());
        assertEquals(stage.getTransportMode(), dto.getMode());
        assertEquals(stage.getFirstDepartureTime().toDate(when), dto.getFirstDepartureTime());
        assertEquals(IdForDTO.createFor(stage.getLastStation()), dto.getLastStation().getId());
        assertEquals(stage.getExpectedArrivalTime().toDate(when), dto.getExpectedArrivalTime());
        assertEquals(stage.getDuration(), TramDuration.ofMinutes(dto.getDuration()));
        assertEquals(IdForDTO.createFor(stage.getFirstStation()), dto.getFirstStation().getId());
        assertEquals(expectedHeadsign, dto.getHeadSign());

        assertEquals(stage.getRoute().getName(), dto.getRoute().getRouteName());
        assertEquals(stage.getRoute().getShortName(), dto.getRoute().getShortName());

        assertEquals(stage.getPassedStopsCount(), dto.getPassedStops());
        assertEquals(action.toString(), dto.getAction());
        assertEquals(hasPlatform, dto.getHasPlatform());
        assertEquals(when.toLocalDate(), dto.getQueryDate());
    }
}
