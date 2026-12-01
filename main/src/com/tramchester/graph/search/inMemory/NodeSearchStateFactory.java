package com.tramchester.graph.search.inMemory;

import com.tramchester.domain.places.Location;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.graph.core.inMemory.GraphPathInMemory;
import com.tramchester.graph.core.inMemory.SearchStateKey;
import com.tramchester.graph.search.stateMachine.journeyState.JourneyState;
import com.tramchester.mappers.Geography;
import com.tramchester.repository.LocationRepository;
import tech.units.indriya.ComparableQuantity;

import javax.measure.quantity.Length;
import java.util.function.BiFunction;

public interface NodeSearchStateFactory<T> {

    NodeSearchState<T> createNodeSearchState (final SearchStateKey stateKey,
                                                     final TramDuration tramDuration,
                                                     final GraphPathInMemory path, final boolean towardsDest,
                                                     final JourneyState journeyState);

    NodeSearchState<T> createInitialState ( final SearchStateKey stateKey, final GraphPathInMemory pathToHere);

    static NodeSearchStateFactory<Long> getNodeSearchStateFactory() {
        return new SearchStateDurationFactory();
    }

    class SearchStateDurationFactory implements NodeSearchStateFactory<Long> {
        private SearchStateDurationFactory() {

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

    class SearchStateDistanceFactory implements NodeSearchStateFactory<ComparableQuantity<Length>> {

        private final Geography geography;
        private final LocationRepository locationRepository;
        private final Location<?> destination;
        private final ComparableQuantity<Length> initial;

        private SearchStateDistanceFactory(Geography geography, LocationRepository locationRepository, Location<?> start, Location<?> destination) {
            this.geography = geography;
            this.locationRepository = locationRepository;
            this.destination = destination;
            initial = geography.getDistanceBetweenInMeters(start, destination);
        }

        @Override
        public NodeSearchState<ComparableQuantity<Length>> createNodeSearchState(SearchStateKey stateKey, TramDuration tramDuration, GraphPathInMemory path,
                                                           boolean towardsDest, JourneyState journeyState) {
            final Location<?> currentLocation = locationRepository.getLocation(journeyState.approxPosition());
            final ComparableQuantity<Length> distance = geography.getDistanceBetweenInMeters(destination, currentLocation);

            return NodeSearchState.createNodeSearchState(stateKey, tramDuration, path, towardsDest, distance, Comparable::compareTo);
        }

        @Override
        public NodeSearchState<ComparableQuantity<Length>> createInitialState(SearchStateKey stateKey, GraphPathInMemory pathToHere) {
            return NodeSearchState.createInitialState(stateKey, pathToHere, initial, Comparable::compareTo);
        }
    }

    class GenericSearchStateFactory<T>  implements NodeSearchStateFactory<T> {
        private final BiFunction<T, T, Integer> comparison;
        private final T initial;
        private final BiFunction<JourneyState, TramDuration, T> mapper;

        public GenericSearchStateFactory(BiFunction < T, T, Integer > comparison, T initial,
                BiFunction < JourneyState, TramDuration, T > mapper) {
            this.comparison = comparison;
            this.initial = initial;
            this.mapper = mapper;
        }

        public NodeSearchState<T> createNodeSearchState (final SearchStateKey stateKey,
            final TramDuration tramDuration,
            final GraphPathInMemory path, final boolean towardsDest,
            final JourneyState journeyState) {

            final T metric = mapper.apply(journeyState, tramDuration);
            return NodeSearchState.createNodeSearchState(stateKey, tramDuration, path, towardsDest, metric, comparison);
        }

        public NodeSearchState<T> createInitialState ( final SearchStateKey stateKey, final GraphPathInMemory pathToHere) {
            return NodeSearchState.createInitialState(stateKey, pathToHere, initial, comparison);
        }

    }
}
