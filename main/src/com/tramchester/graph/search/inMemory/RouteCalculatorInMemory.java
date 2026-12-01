package com.tramchester.graph.search.inMemory;

import com.netflix.governator.guice.lazy.LazySingleton;
import com.tramchester.config.TramchesterConfig;
import com.tramchester.domain.LocationCollection;
import com.tramchester.domain.time.CreateQueryTimes;
import com.tramchester.domain.time.ProvidesNow;
import com.tramchester.geo.StationsBoxSimpleGrid;
import com.tramchester.graph.core.GraphDatabase;
import com.tramchester.graph.core.GraphNodeId;
import com.tramchester.graph.search.*;
import com.tramchester.graph.search.diagnostics.CreateJourneyDiagnostics;
import com.tramchester.graph.search.inMemory.searchState.SearchStateFactoryProvider;
import com.tramchester.metrics.CacheMetrics;
import com.tramchester.repository.*;
import jakarta.inject.Inject;

import java.util.List;
import java.util.Set;

@LazySingleton
public class RouteCalculatorInMemory extends RouteCalculatorSupport {

    @Inject
    public RouteCalculatorInMemory(PathToStages pathToStages, GraphDatabase graphDatabaseService, ProvidesNow providesNow,
                                   MapPathToLocations mapPathToLocations, StationRepository stationRepository, TramchesterConfig config,
                                   BetweenRoutesCostRepository routeToRouteCosts, CreateJourneyDiagnostics failedJourneyDiagnostics,
                                   NumberOfNodesAndRelationshipsRepository countsNodes,
                                   ClosedStationsRepository closedStationsRepository, CacheMetrics cacheMetrics, InterchangeRepository interchangeRepository,
                                   CreateQueryTimes createQueryTimes, RunningRoutesAndServices runningRoutesAndServices,
                                   SearchStateFactoryProvider searchStateFactoryProvider) {
        super(pathToStages, graphDatabaseService, providesNow, mapPathToLocations, stationRepository, config, routeToRouteCosts,
                failedJourneyDiagnostics, countsNodes, closedStationsRepository,
                cacheMetrics, interchangeRepository, createQueryTimes, runningRoutesAndServices, searchStateFactoryProvider);
    }

    @Override
    protected TramNetworkTraverserFactory getTraverserFactoryForGrids(StationsBoxSimpleGrid destinationBox,
                                                                      List<StationsBoxSimpleGrid> startingBoxes) {
        // TODO Can route calc for boxes implementations depend on this instead of own super class??
        throw new RuntimeException("Not implemented for calculator");
    }

    @Override
    protected TramNetworkTraverserFactory getTraverserFactory(final LocationCollection destinations, final Set<GraphNodeId> destinationNodeIds) {
        return txn -> new TramNetworkTraverserInMemory(config, destinationNodeIds, txn, destinations);
    }
}
