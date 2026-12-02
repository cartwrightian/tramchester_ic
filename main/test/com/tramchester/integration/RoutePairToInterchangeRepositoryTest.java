package com.tramchester.integration;

import com.tramchester.ComponentContainer;
import com.tramchester.ComponentsBuilder;
import com.tramchester.config.TramchesterConfig;
import com.tramchester.domain.Route;
import com.tramchester.domain.RoutePair;
import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.dates.TramDate;
import com.tramchester.domain.id.IdSet;
import com.tramchester.domain.id.ImmutableIdSet;
import com.tramchester.domain.places.InterchangeStation;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.reference.TransportMode;
import com.tramchester.graph.search.routes.RoutePairToInterchangeRepository;
import com.tramchester.integration.testSupport.config.ConfigParameterResolver;
import com.tramchester.integration.testSupport.rail.RailStationIds;
import com.tramchester.testSupport.TestEnv;
import com.tramchester.testSupport.TramRouteHelper;
import com.tramchester.testSupport.reference.FakeStation;
import com.tramchester.testSupport.testTags.AltrinchamLineTests;
import com.tramchester.testSupport.testTags.MultiMode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.Set;

import static com.tramchester.domain.reference.TFGMRouteNames.Blue;
import static com.tramchester.domain.reference.TFGMRouteNames.Red;
import static com.tramchester.testSupport.reference.TramStations.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(ConfigParameterResolver.class)
@MultiMode
public class RoutePairToInterchangeRepositoryTest {

    private static ComponentContainer componentContainer;
    private static TramchesterConfig config;

    private TramRouteHelper routeHelper;
    private final ImmutableEnumSet<TransportMode> modes = TransportMode.TramsOnly;
    private TramDate date;
    private RoutePairToInterchangeRepository repository;

    @BeforeAll
    static void onceBeforeAnyTestRuns(TramchesterConfig tramchesterConfig) {
        componentContainer = new ComponentsBuilder().create(tramchesterConfig, TestEnv.NoopRegisterMetrics());
        componentContainer.initialise();

        // Clear Cache - test creation here
        TestEnv.clearDataCache(componentContainer);

        config = tramchesterConfig;
    }

    @AfterAll
    static void OnceAfterAllTestsAreFinished() {

        // Clear Cache
        TestEnv.clearDataCache(componentContainer); // => this removes the index cache
        componentContainer.close();
    }

    @BeforeEach
    void beforeEachTestRuns() {
        routeHelper = new TramRouteHelper(componentContainer);

        date = TestEnv.testDay();

        repository = componentContainer.get(RoutePairToInterchangeRepository.class);
    }

    @Test
    void shouldGetExpectedSingleInterchangesBetweenRoutes() {
        Route routeA = routeHelper.getOneRoute(Blue, date);
        Route routeB = routeHelper.getOneRoute(Red, date);

        RoutePair routePair = RoutePair.of(routeA, routeB);

        assertTrue(repository.hasAnyInterchangesFor(routePair));

        Set<InterchangeStation> interchanges = repository.getInterchanges(routePair, modes);

        IdSet<Station> stationIds = interchanges.stream().map(InterchangeStation::getStation).collect(IdSet.collector());

        assertTrue(stationIds.contains(Victoria.getId()), stationIds.toString());

        if (config.hasRailConfig()) {
            assertEquals(2, stationIds.size(), stationIds.toString());
            assertTrue(stationIds.contains(RailStationIds.ManchesterVictoria.getId()), stationIds.toString());

        } else {
            // +1 route changes??
            assertEquals(1+1, stationIds.size(), stationIds.toString());
        }

    }

    @AltrinchamLineTests
    @Test
    void shouldGetExpectedMultipleInterchangesBetweenRoutes() {
        Route routeA = routeHelper.getYellow(date);
        Route routeB = routeHelper.getPurple(date);

        RoutePair routeIndexPair = RoutePair.of(routeA, routeB);

        assertTrue(repository.hasAnyInterchangesFor(routeIndexPair));

        Set<InterchangeStation> interchanges = repository.getInterchanges(routeIndexPair, modes);

        IdSet<Station> stationIds = interchanges.stream().map(InterchangeStation::getStation).collect(IdSet.collector());

        IdSet<Station> expected = FakeStation.IdSetOf(Cornbrook, TraffordBar, StPetersSquare,
                 PiccadillyGardens, Victoria, MarketStreet);

        if (config.hasRailConfig()) {
            IdSet<Station> adds = FakeStation.IdSetOf(RailStationIds.ManchesterPiccadilly,
                    RailStationIds.ManchesterDeansgate, Piccadilly, Deansgate);
            expected.addAll(adds);
        }

        ImmutableIdSet<Station> diff = IdSet.disjunction(expected, stationIds);

        assertEquals(IdSet.emptySet(), diff, "mismatch between expected " + expected + " and " + stationIds);

    }


}
