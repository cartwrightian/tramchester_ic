package com.tramchester.graph.search.inMemory.searchState;

import com.tramchester.domain.time.TramDuration;
import com.tramchester.graph.core.inMemory.GraphPathInMemory;
import com.tramchester.graph.core.inMemory.SearchStateKey;
import com.tramchester.graph.search.stateMachine.journeyState.JourneyState;

public interface NodeSearchStateFactory<T> {

    NodeSearchState<T> createNodeSearchState (final SearchStateKey stateKey,
                                              final TramDuration tramDuration,
                                              final GraphPathInMemory path, final boolean towardsDest,
                                              final JourneyState journeyState);

    NodeSearchState<T> createInitialState ( final SearchStateKey stateKey, final GraphPathInMemory pathToHere);
}
