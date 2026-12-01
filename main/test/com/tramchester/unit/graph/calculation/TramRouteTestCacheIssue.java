package com.tramchester.unit.graph.calculation;

import com.tramchester.ComponentContainer;
import com.tramchester.ComponentsBuilder;
import com.tramchester.domain.Journey;
import com.tramchester.domain.JourneyRequest;
import com.tramchester.domain.dates.TramDate;
import com.tramchester.domain.reference.TransportMode;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.domain.time.TramTime;
import com.tramchester.graph.core.GraphDatabase;
import com.tramchester.graph.core.GraphTransaction;
import com.tramchester.integration.testSupport.RouteCalculatorTestFacade;
import com.tramchester.repository.TransportData;
import com.tramchester.testSupport.TestEnv;
import com.tramchester.testSupport.UnitTestOfGraphConfig;
import com.tramchester.testSupport.reference.TramTransportDataForTestFactory;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@Disabled("for diagnosing cache issue, repeat until fail")
class TramRouteTestCacheIssue {
    private static ComponentContainer componentContainer;
    private static UnitTestOfGraphConfig config;

    private TramTransportDataForTestFactory.TramTransportDataForTest transportData;
    private RouteCalculatorTestFacade calculator;

    private TramDate queryDate;
    private GraphTransaction txn;

    @BeforeEach
    void beforeEachTestRuns() throws IOException {
        config = new UnitTestOfGraphConfig();
        TestEnv.deleteDBIfPresent(config);

        componentContainer = new ComponentsBuilder().
                overrideProvider(TramTransportDataForTestFactory.class).
                create(config, TestEnv.NoopRegisterMetrics());
        componentContainer.initialise();

        transportData = (TramTransportDataForTestFactory.TramTransportDataForTest) componentContainer.get(TransportData.class);
        GraphDatabase database = componentContainer.get(GraphDatabase.class);

        queryDate = TramDate.of(2014,6,30);

        txn = database.beginTx();

        calculator = new RouteCalculatorTestFacade(componentContainer, txn);

    }

    @AfterEach
    void afterEachTestRuns() throws IOException {
        componentContainer.close();
        TestEnv.deleteDBIfPresent(config);
        txn.close();
    }

    @NotNull
    private JourneyRequest createJourneyRequest(TramTime queryTime, int maxChanges) {
        return new JourneyRequest(queryDate, queryTime, false, maxChanges,
                TramDuration.ofMinutes(config.getMaxJourneyDuration()), 3, TransportMode.TramsOnly);
    }

    @Test
    void shouldTestSimpleJourneyIsNotPossible() {

        JourneyRequest journeyRequest = createJourneyRequest(TramTime.of(10, 0), 1);

        List<Journey> journeys = calculator.calculateRouteAsList(transportData.getFirst(),
                transportData.getInterchange(), journeyRequest);

        assertEquals(Collections.emptySet(), journeys);
    }

    @Test
    void shouldTestJourneyInterchangeToFive() {
        JourneyRequest journeyRequest = createJourneyRequest(TramTime.of(7,56), 0);
        //journeyRequest.setDiag(true);

        List<Journey> journeys = calculator.calculateRouteAsList(transportData.getInterchange(),
                transportData.getFifthStation(), journeyRequest);
        assertTrue(journeys.isEmpty());

        JourneyRequest journeyRequestB = createJourneyRequest(TramTime.of(8, 10), 3);
        journeys = calculator.calculateRouteAsList(transportData.getInterchange(),
                transportData.getFifthStation(), journeyRequestB);
        assertFalse(journeys.isEmpty());
        journeys.forEach(journey-> assertEquals(1, journey.getStages().size()));
    }

}
