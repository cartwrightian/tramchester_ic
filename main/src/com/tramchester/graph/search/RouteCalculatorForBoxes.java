package com.tramchester.graph.search;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.tramchester.config.TramchesterConfig;
import com.tramchester.domain.*;
import com.tramchester.domain.closures.ClosedStation;
import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.collections.RequestStopStream;
import com.tramchester.domain.collections.Running;
import com.tramchester.domain.dates.TramDate;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.reference.TransportMode;
import com.tramchester.domain.time.CreateQueryTimes;
import com.tramchester.domain.time.ProvidesNow;
import com.tramchester.domain.time.TimeRange;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.geo.BoundingBoxWithStations;
import com.tramchester.geo.StationsBoxSimpleGrid;
import com.tramchester.graph.RouteCostCalculator;
import com.tramchester.graph.core.GraphDatabase;
import com.tramchester.graph.core.GraphNodeId;
import com.tramchester.graph.core.GraphTransaction;
import com.tramchester.graph.search.diagnostics.CreateJourneyDiagnostics;
import com.tramchester.graph.search.diagnostics.ServiceReasons;
import com.tramchester.graph.search.inMemory.searchState.SearchStateFactoryProvider;
import com.tramchester.graph.search.stateMachine.TowardsDestination;
import com.tramchester.metrics.CacheMetrics;
import com.tramchester.repository.ClosedStationsRepository;
import com.tramchester.repository.InterchangeRepository;
import com.tramchester.repository.RunningRoutesAndServices;
import com.tramchester.repository.TransportData;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static java.lang.String.format;

public abstract class RouteCalculatorForBoxes extends RouteCalculatorSupport {
    private static final Logger logger = LoggerFactory.getLogger(RouteCalculatorForBoxes.class);

    protected final TramchesterConfig config;
    private final GraphDatabase graphDatabaseService;
    private final ClosedStationsRepository closedStationsRepository;
    private final RunningRoutesAndServices runningRoutesAndService;
    private final InterchangeRepository interchangeRepository;

    public RouteCalculatorForBoxes(TramchesterConfig config, TransportData transportData, GraphDatabase graphDatabaseService,
                                   PathToStages pathToStages, ProvidesNow providesNow, MapPathToLocations mapPathToLocations,
                                   BetweenRoutesCostRepository routeToRouteCosts, ClosedStationsRepository closedStationsRepository,
                                   RunningRoutesAndServices runningRoutesAndService, @SuppressWarnings("unused") RouteCostCalculator routeCostCalculator,
                                   CreateJourneyDiagnostics failedJourneyDiagnostics,
                                   NumberOfNodesAndRelationshipsRepository countsNodes, InterchangeRepository interchangeRepository,
                                   CacheMetrics cacheMetrics, CreateQueryTimes createQueryTimes, SearchStateFactoryProvider searchStateFactoryProvider) {
        super(pathToStages, graphDatabaseService,
                providesNow, mapPathToLocations,
                transportData, config, routeToRouteCosts, failedJourneyDiagnostics,
                countsNodes, closedStationsRepository, cacheMetrics,
                interchangeRepository, createQueryTimes, runningRoutesAndService, searchStateFactoryProvider);
        this.config = config;
        this.graphDatabaseService = graphDatabaseService;
        this.closedStationsRepository = closedStationsRepository;
        this.runningRoutesAndService = runningRoutesAndService;
        this.interchangeRepository = interchangeRepository;
    }

    public RequestStopStream<JourneysForBox> calculateRoutes(final StationsBoxSimpleGrid destinationBox, final JourneyRequest journeyRequest,
                                                             final List<StationsBoxSimpleGrid> startingBoxes) {

        final LocationSet<Station> destinations = destinationBox.getStations();

        TramNetworkTraverserFactory traverserFactory = getTraverserFactoryForGrids(destinationBox, startingBoxes);

        return calculateRoutes(journeyRequest, startingBoxes, traverserFactory, destinations);
    }

    @Override
    protected TramNetworkTraverserFactory getTraverserFactory(LocationCollection destinations, Set<GraphNodeId> destinationNodeIds) {
        // TODO more refactoring needed
        throw new RuntimeException("Not implemented for grid searches");
    }

    private RequestStopStream<JourneysForBox> calculateRoutes(final JourneyRequest journeyRequest,
                                                              final List<StationsBoxSimpleGrid> startingBoxes,
                                                              final TramNetworkTraverserFactory tramNetworkTraverserFactory,
                                                              final LocationSet<Station> destinations) {
        logger.info("Finding routes from " + startingBoxes.size() + " bounding boxes");

        // TODO Compute over a range of times??

        final long maxNumberOfJourneys = journeyRequest.getMaxNumberOfJourneys();

        final TramDuration maxInitialWait = RouteCalculatorSupport.getMaxInitialWaitFor(startingBoxes, config);
        final TimeRange timeRange = journeyRequest.getJourneyTimeRange(maxInitialWait);


        final JourneyConstraints journeyConstraints = createJourneyConstraints(destinations, journeyRequest, timeRange);

        final RequestStopStream<JourneysForBox> result = new RequestStopStream<>();

        final ChangesForDestinations changesForDestinations = new ChangesForDestinations(destinations, journeyRequest);

        final ServiceReasons serviceReasons = createServiceReasons(journeyRequest);

        scheduleLogging(result, serviceReasons);

        final InterchangeGraphNodeLookup interchangeLookup;
        try (final GraphTransaction txn = graphDatabaseService.beginTx()) {
            interchangeLookup = new InterchangeGraphNodeLookup(txn, interchangeRepository, journeyRequest.getRequestedModes());
        }

        final SearchStateFactoryProvider.SearchStateDurationFactory searchStateDurationFactory =
                new SearchStateFactoryProvider.SearchStateDurationFactory();

        final Stream<JourneysForBox> stream = startingBoxes.parallelStream().
                filter(_ -> result.isRunning()).
                map(startBox -> {

            if (logger.isDebugEnabled()) {
                logger.debug(format("Finding shortest path for %s --> %s for %s", startBox, destinations, journeyRequest));
            }
            final LocationSet<Station> startingStations = startBox.getStations();
            final ArrivalHandler lowestCostSeenForBox = ArrivalHandler.create();

            final AtomicInteger journeyIndex = new AtomicInteger(0);


            try (final GraphTransaction txn = graphDatabaseService.beginTx()) {

                final TowardsDestination towardsDestination = new TowardsDestination(destinations, txn);
                towardsDestination.start();

                final Stream<Journey> journeys = startingStations.stream().
                        filter(start -> !destinations.contains(start)).
                        map(start -> createNodeAndStation(txn, start)).
                        flatMap(nodeAndStation -> changesForDestinations.getNumberOfChangesRange(startBox, timeRange).
                                map(numChanges -> createPathRequest(journeyRequest, nodeAndStation,  numChanges, journeyConstraints))).

                        filter(_ -> result.isRunning()).
                        flatMap(pathRequest -> findShortestPath(txn, serviceReasons, pathRequest, createPreviousVisits(journeyRequest),
                                lowestCostSeenForBox, result, tramNetworkTraverserFactory, towardsDestination, interchangeLookup,
                                searchStateDurationFactory)).
                        filter(_ -> result.isRunning()).

                        map(timedPath -> createJourney(journeyRequest, timedPath, towardsDestination, journeyIndex, txn));

                final Set<Journey> collect = journeys.
                        filter(journey -> !journey.getStages().isEmpty()).
                        limit(maxNumberOfJourneys).
                        collect(Collectors.toSet());

                // yielding
                return new JourneysForBox(startBox, collect);
            }
        });

        return result.setStream(stream);
    }

    private static void scheduleLogging(final Running results, final ServiceReasons serviceReasons) {
        final Timer timer = new Timer("GridSearchLoggingTimer");

        final long logFrequency = Duration.ofMinutes(1).toMillis();
        final TimerTask loggingTask = new TimerTask() {
            @Override
            public void run() {
                if (results.isRunning()) {
                    serviceReasons.logCounters();
                } else {
                    timer.cancel();
                }
            }
        };
        timer.scheduleAtFixedRate(loggingTask, logFrequency, logFrequency);
    }


    private class ChangesForDestinations {
        private final LocationSet<Station> destinations;
        private final JourneyRequest journeyRequest;
        private final Cache<BoundingBoxWithStations, Integer> cache;

        private ChangesForDestinations(final LocationSet<Station> destinations, final JourneyRequest journeyRequest) {
            this.destinations = destinations;
            this.journeyRequest = journeyRequest;
            cache = Caffeine.newBuilder().build();
        }

        public Stream<Integer> getNumberOfChangesRange(final BoundingBoxWithStations box, final TimeRange range) {
            final int possibleMinChanges = cache.get(box, _ -> computeNumberOfChanges(box, range));
            return numChangesRange(journeyRequest, possibleMinChanges);
        }

        private int computeNumberOfChanges(BoundingBoxWithStations box, TimeRange timeRange) {
            return routeToRouteCosts.getNumberOfChanges(box.getStations(), destinations, journeyRequest, timeRange);
        }

    }

    @NotNull
    private JourneyConstraints createJourneyConstraints(final LocationSet<Station> destinations, final JourneyRequest journeyRequest, TimeRange timeRange) {
        final TramDate date = journeyRequest.getDate();

        final LowestCostsForDestRoutes lowestCostForDestinations = routeToRouteCosts.getLowestCostCalculatorFor(destinations, journeyRequest,
                timeRange);
        final RunningRoutesAndServices.FilterForDate routeAndServicesFilter = runningRoutesAndService.getFor(journeyRequest);

        final Set<ClosedStation> closedStations = closedStationsRepository.getAnyWithClosure(date);

        ImmutableEnumSet<TransportMode> destinationsModes = interchangeRepository.getInterchangeModes(destinations);

        return new JourneyConstraints(config, routeAndServicesFilter, closedStations,
                destinationsModes, lowestCostForDestinations, journeyRequest.getMaxJourneyDuration());
    }


}
