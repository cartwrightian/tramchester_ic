package com.tramchester.unit.graph;

import com.tramchester.config.TramchesterConfig;
import com.tramchester.domain.DataSourceID;
import com.tramchester.domain.Journey;
import com.tramchester.domain.JourneyRequest;
import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.collections.Running;
import com.tramchester.domain.dates.TramDate;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.reference.TransportMode;
import com.tramchester.domain.time.InvalidDurationException;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.domain.time.TramTime;
import com.tramchester.graph.RouteCostCalculator;
import com.tramchester.graph.core.GraphTransaction;
import com.tramchester.graph.search.RouteCalculatorArriveBy;
import com.tramchester.graph.search.TramRouteCalculator;
import com.tramchester.graph.search.inMemory.searchState.NodeSearchStateFactory;
import com.tramchester.graph.search.inMemory.searchState.SearchStateFactoryProvider;
import com.tramchester.testSupport.TestEnv;
import com.tramchester.testSupport.reference.TramStations;
import org.easymock.EasyMock;
import org.easymock.EasyMockSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertSame;

class RouteCalculatorArriveByTest extends EasyMockSupport {

    private RouteCalculatorArriveBy routeCalculatorArriveBy;
    private TramRouteCalculator routeCalculator;
    private RouteCostCalculator costCalculator;
    private int costBetweenStartDest;
    private TramchesterConfig config;
    private GraphTransaction txn;

    @BeforeEach
    void onceBeforeEachTestRuns() {
        txn = createStrictMock(GraphTransaction.class);
        costCalculator = createStrictMock(RouteCostCalculator.class);
        routeCalculator = createStrictMock(TramRouteCalculator.class);
        config = createStrictMock(TramchesterConfig.class);
        routeCalculatorArriveBy = new RouteCalculatorArriveBy(costCalculator, routeCalculator, config);
        costBetweenStartDest = 15;
    }

    @Test
    void shouldArriveByTramNoWalk() throws InvalidDurationException {
        long maxNumberOfJourneys = 3;
        TramTime arriveByTime = TramTime.of(14,35);
        TramDate localDate = TestEnv.testDay();

        Station start = TramStations.Bury.fake();
        Station destinationId = TramStations.Cornbrook.fake();

        Running running = new IsRunning();

        Stream<Journey> journeyStream = Stream.empty();

        ImmutableEnumSet<TransportMode> modes = TransportMode.TramsOnly;

        TramDuration duration = TramDuration.ofMinutes(15);
        EasyMock.expect(costCalculator.getAverageCostBetween(txn, start, destinationId, localDate, modes)).andReturn(duration);
        TramTime requiredDepartTime = arriveByTime.minusMinutes(costBetweenStartDest).minusMinutes(17); // 17 = 34/2

        JourneyRequest.MaxNumberOfChanges maxChanges = JourneyRequest.MaxNumberOfChanges.of(2);

        NodeSearchStateFactory<?> searchStateFactory = new SearchStateFactoryProvider.SearchStateDurationFactory();

        JourneyRequest updatedWithComputedDepartTime = new JourneyRequest(localDate, requiredDepartTime, true,
                maxChanges, TramDuration.ofMinutes(120), maxNumberOfJourneys, modes);
        EasyMock.expect(routeCalculator.calculateRoute(txn, start, destinationId, updatedWithComputedDepartTime, running, searchStateFactory)).andReturn(journeyStream);
        EasyMock.expect(config.getInitialMaxWaitFor(DataSourceID.tfgm)).andReturn(TramDuration.ofMinutes(34));

        replayAll();
        JourneyRequest originalRequest = new JourneyRequest(localDate, arriveByTime, true, maxChanges,
                TramDuration.ofMinutes(120), maxNumberOfJourneys, modes);
        Stream<Journey> result = routeCalculatorArriveBy.calculateRoute(txn, start, destinationId, originalRequest, running, searchStateFactory);
        verifyAll();
        assertSame(journeyStream, result);
    }

    private static class IsRunning implements Running {

        @Override
        public boolean isRunning() {
            return true;
        }

        @Override
        public boolean equals(Object obj) {
            return super.equals(obj);
        }
    }

}