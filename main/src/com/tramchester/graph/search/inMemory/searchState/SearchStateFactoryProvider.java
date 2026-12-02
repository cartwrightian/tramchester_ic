package com.tramchester.graph.search.inMemory.searchState;

import com.google.inject.Inject;
import com.netflix.governator.guice.lazy.LazySingleton;
import com.tramchester.config.TramchesterConfig;
import com.tramchester.domain.places.Location;
import com.tramchester.domain.places.LocationId;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.graph.core.inMemory.GraphPathInMemory;
import com.tramchester.graph.core.inMemory.SearchStateKey;
import com.tramchester.graph.search.stateMachine.journeyState.JourneyState;
import com.tramchester.mappers.Geography;
import com.tramchester.repository.LocationRepository;
import tech.units.indriya.ComparableQuantity;

import javax.measure.quantity.Length;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@LazySingleton
public class SearchStateFactoryProvider {

    private final TramchesterConfig config;
    private final Geography geography;
    private final LocationRepository locationRepository;

    @Inject
    public SearchStateFactoryProvider(TramchesterConfig config, Geography geography, LocationRepository locationRepository) {
        this.config = config;
        this.geography = geography;
        this.locationRepository = locationRepository;
    }

    public NodeSearchStateFactory<?> getFactory(final Location<?> start, final Location<?> dest) {
        return new SearchStateDistanceFactory(geography, locationRepository, start, dest);

//        if (config.hasRailConfig()) {
//            return new SearchStateDistanceFactory(geography, locationRepository, start, dest);
//        } else {
//            return new SearchStateDurationFactory();
//        }
    }

    public static class SearchStateDurationFactory implements NodeSearchStateFactory<Long> {
        public SearchStateDurationFactory() {

        }

        @Override
        public NodeSearchState<Long> createNodeSearchState(SearchStateKey stateKey, TramDuration tramDuration, GraphPathInMemory path, boolean towardsDest,
                                                           JourneyState journeyState) {
            return NodeSearchState.createNodeSearchState(stateKey, tramDuration, path, towardsDest, tramDuration.toSeconds(),
                    Long::compare);
        }

        @Override
        public NodeSearchState<Long> createInitialState(SearchStateKey stateKey, GraphPathInMemory pathToHere) {
            return NodeSearchState.createInitialState(stateKey, pathToHere, 0L, Long::compare);
        }
    }

    public static class SearchStateDistanceFactory implements NodeSearchStateFactory<ComparableQuantity<Length>> {

        private final Geography geography;
        private final LocationRepository locationRepository;
        private final Location<?> destination;
        private final ComparableQuantity<Length> initialDistance;
        private final ConcurrentMap<LocationId<?>, ComparableQuantity<Length>> cache;

        public SearchStateDistanceFactory(Geography geography, LocationRepository locationRepository, Location<?> start, Location<?> destination) {
            this.geography = geography;
            this.locationRepository = locationRepository;
            this.destination = destination;
            initialDistance = geography.getDistanceBetweenInMeters(start, destination);
            cache =  new ConcurrentHashMap<>();
        }

        @Override
        public NodeSearchState<ComparableQuantity<Length>> createNodeSearchState(final SearchStateKey stateKey, final TramDuration tramDuration, final GraphPathInMemory path,
                                                                                 final boolean towardsDest, final JourneyState journeyState) {
            final LocationId<?> approxPosition = journeyState.approxPosition();

            final ComparableQuantity<Length> distance;
            if (approxPosition.isValid()) {
                distance = cache.computeIfAbsent(approxPosition, _ -> findDistance(approxPosition));
            } else {
                // ASSUME if not valid assume because at start, hence use initial distance
                distance = initialDistance;
            }

            return NodeSearchState.createNodeSearchState(stateKey, tramDuration, path, towardsDest, distance, Comparable::compareTo);
        }

        private ComparableQuantity<Length> findDistance(final LocationId<?> approxPosition) {
            final Location<?> currentLocation = locationRepository.getLocation(approxPosition);
            return geography.getDistanceBetweenInMeters(destination, currentLocation);
        }

        @Override
        public NodeSearchState<ComparableQuantity<Length>> createInitialState(SearchStateKey stateKey, GraphPathInMemory pathToHere) {
            return NodeSearchState.createInitialState(stateKey, pathToHere, initialDistance, Comparable::compareTo);
        }
    }

}
