package com.tramchester.unit.graph.calculation;

import com.tramchester.ComponentContainer;
import com.tramchester.ComponentsBuilder;
import com.tramchester.config.GTFSSourceConfig;
import com.tramchester.domain.Journey;
import com.tramchester.domain.JourneyRequest;
import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.dates.TramDate;
import com.tramchester.domain.id.IdSet;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.presentation.TransportStage;
import com.tramchester.domain.reference.GTFSTransportationType;
import com.tramchester.domain.reference.TransportMode;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.domain.time.TramTime;
import com.tramchester.graph.core.GraphDatabase;
import com.tramchester.graph.core.GraphTransaction;
import com.tramchester.integration.testSupport.RouteCalculatorTestFacade;
import com.tramchester.integration.testSupport.TestGroupType;
import com.tramchester.integration.testSupport.config.IntegrationTestConfig;
import com.tramchester.integration.testSupport.tfgm.TFGMGTFSSourceTestConfig;
import com.tramchester.repository.TransportData;
import com.tramchester.testSupport.DiagramCreator;
import com.tramchester.testSupport.TestEnv;
import com.tramchester.testSupport.reference.MixedTransportTestDataFactory;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.*;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static com.tramchester.testSupport.reference.MixedTransportTestDataFactory.MixedTransportTestData.*;
import static org.junit.jupiter.api.Assertions.*;

class MixedRouteTest {

    private static MixedTransportTestDataFactory.MixedTransportTestData transportData;
    private static ComponentContainer componentContainer;
    private static GraphDatabase database;
    private static SimpleMixedRouteGraphConfig config;

    private TramDate queryDate;
    private TramTime queryTime;
    private GraphTransaction txn;
    private ImmutableEnumSet<TransportMode> modes;
    private RouteCalculatorTestFacade testFacade;

    @BeforeAll
    static void onceBeforeAllTestRuns() throws IOException {

        config = new SimpleMixedRouteGraphConfig();
        TestEnv.deleteDBIfPresent(config);

        componentContainer = new ComponentsBuilder().
                overrideProvider(MixedTransportTestDataFactory.class).
                create(config, TestEnv.NoopRegisterMetrics());
        componentContainer.initialise();

        transportData = (MixedTransportTestDataFactory.MixedTransportTestData) componentContainer.get(TransportData.class);
        database = componentContainer.get(GraphDatabase.class);
    }

    @AfterAll
    static void onceAfterAllTestsRun() throws IOException {
        TestEnv.clearDataCache(componentContainer);
        componentContainer.close();
        TestEnv.deleteDBIfPresent(config);
    }

    @BeforeEach
    void beforeEachTestRuns() {
        txn = database.beginTx();
        testFacade = new RouteCalculatorTestFacade(componentContainer, txn);

        queryDate = TramDate.of(2014,6,30);
        queryTime = TramTime.of(7, 57);

        modes = config.getTransportModesImmutable();
    }

    @AfterEach
    void afterEachTestRuns()
    {
        txn.close();
    }

    @NotNull
    private JourneyRequest createJourneyRequest(TramTime queryTime, int maxChanges) {
        return new JourneyRequest(queryDate, queryTime, false, maxChanges,
                TramDuration.ofMinutes(config.getMaxJourneyDuration()), 1, modes);
    }

    @Test
    void shouldTestSimpleJourneyIsPossible() {
        JourneyRequest journeyRequest = createJourneyRequest(queryTime, 0);

//        Set<Journey> journeys = calculator.calculateRoute(txn, transportData.getFirst(),
//                transportData.getSecond(), journeyRequest, () -> true).
//                collect(Collectors.toSet());

        List<Journey> journeys = testFacade.calculateRouteAsList(transportData.getFirst(), transportData.getSecond(), journeyRequest);

        assertEquals(1, journeys.size());
        assertFirstAndLastForOneStage(journeys, FIRST_STATION, SECOND_STATION, 0, queryTime);
    }

    @Test
    void shouldTestMultiStopJourneyIsPossible() {
        JourneyRequest journeyRequest = createJourneyRequest(queryTime, 0);

//        Set<Journey> journeys = calculator.calculateRoute(txn, transportData.getFirst(), transportData.getLast(),
//                journeyRequest, () -> true).collect(Collectors.toSet());

        List<Journey> journeys = testFacade.calculateRouteAsList(transportData.getFirst(), transportData.getLast(), journeyRequest);

        assertEquals(1, journeys.size());
        assertFirstAndLastForOneStage(journeys, FIRST_STATION, LAST_STATION, 2, queryTime);
    }

    @Test
    void shouldTestMultiStopJourneyFerryIsPossible() {
        ///
        // Note relies on multi-mode stations automatically being seen as interchanges
        // Change at Interchange ONLY is enabled in config below
        //
        assertTrue(config.getChangeAtInterchangeOnly(),"valid precondition");
        JourneyRequest journeyRequest = createJourneyRequest(queryTime, 1);

//        Set<Journey> journeys = calculator.calculateRoute(txn, transportData.getFirst(),
//                transportData.getFourthStation(), journeyRequest, () -> true).collect(Collectors.toSet());

        List<Journey> journeys = testFacade.calculateRouteAsList(transportData.getFirst(), transportData.getFourthStation(), journeyRequest);

        assertFalse(journeys.isEmpty());

        journeys.forEach(journey -> {
            List<TransportStage<?,?>> stages = journey.getStages();
            assertEquals(2, stages.size(), journey.toString());

            TransportStage<?,?> first = stages.get(0);
            assertEquals(Station.createId(FIRST_STATION), first.getFirstStation().getId(), journey.toString());

            TransportStage<?,?> last = stages.get(1);
            assertEquals(Station.createId(STATION_FOUR), last.getLastStation().getId(), journey.toString());
        });
    }

    @Test
    void createDiagramOfTestNetwork() {
        DiagramCreator creator = componentContainer.get(DiagramCreator.class);
        Assertions.assertAll(() -> creator.create(Path.of("mixed_test_network.dot"), transportData.getFirst(),
                Integer.MAX_VALUE, false));
    }

    private static void assertFirstAndLastForOneStage(List<Journey> journeys, String firstStation, String secondStation,
                                                      int passedStops, TramTime queryTime) {
        Journey journey = journeys.getFirst(); // (Journey)journeys.toArray()[0]; // TODO YUCK!
        List<TransportStage<?,?>> stages = journey.getStages();

        TransportStage<?,?> vehicleStage = stages.getFirst();
        assertEquals(Station.createId(firstStation), vehicleStage.getFirstStation().getId());
        assertEquals(Station.createId(secondStation), vehicleStage.getLastStation().getId());
        assertEquals(passedStops,  vehicleStage.getPassedStopsCount());
        Assertions.assertFalse(vehicleStage.hasBoardingPlatform());

        TramTime departTime = vehicleStage.getFirstDepartureTime();
        assertTrue(departTime.isAfter(queryTime));

        assertTrue(vehicleStage.getDuration().isValid());
        assertFalse(vehicleStage.getDuration().isZero());
    }

    private static class SimpleMixedRouteGraphConfig extends IntegrationTestConfig {

        public SimpleMixedRouteGraphConfig() {
            super(TestGroupType.unit);
        }

        @Override
        protected List<GTFSSourceConfig> getDataSourceFORTESTING() {
            ImmutableEnumSet<GTFSTransportationType> modes = ImmutableEnumSet.of(GTFSTransportationType.bus,
                    GTFSTransportationType.tram, GTFSTransportationType.ferry);

            //EnumSet<TransportMode> modesWithPlatforms = EnumSet.of(TransportMode.Tram);

            TFGMGTFSSourceTestConfig tfgmTestDataSourceConfig = new TFGMGTFSSourceTestConfig(
                    modes, TransportMode.Tram.singleton(),
                    IdSet.emptySet(), Collections.emptySet(), Collections.emptyList(), TramDuration.ofMinutes(13), Collections.emptyList());
            return Collections.singletonList(tfgmTestDataSourceConfig);
        }

        @Override
        public int getNumberQueries() { return 1; }

        @Override
        public int getQueryInterval() {
            return 6;
        }

        @Override
        public Path getCacheFolder() {
            return TestEnv.CACHE_DIR.resolve("mixedRouteTest");
        }
    }
}
