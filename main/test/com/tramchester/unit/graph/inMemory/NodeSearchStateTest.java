package com.tramchester.unit.graph.inMemory;

import com.tramchester.config.TramchesterConfig;
import com.tramchester.domain.places.Location;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.graph.core.inMemory.GraphIdListInMem;
import com.tramchester.graph.core.inMemory.GraphPathInMemory;
import com.tramchester.graph.core.inMemory.NodeIdInMemory;
import com.tramchester.graph.core.inMemory.SearchStateKey;
import com.tramchester.graph.search.inMemory.searchState.NodeSearchState;
import com.tramchester.graph.search.inMemory.searchState.SearchStateFactoryProvider;
import com.tramchester.graph.search.stateMachine.journeyState.JourneyState;
import com.tramchester.mappers.Geography;
import com.tramchester.repository.LocationRepository;
import com.tramchester.testSupport.TestEnv;
import com.tramchester.testSupport.reference.KnownLocations;
import com.tramchester.testSupport.reference.TramStations;
import org.easymock.EasyMock;
import org.easymock.EasyMockSupport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.util.PriorityQueue;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class NodeSearchStateTest extends EasyMockSupport {

    private JourneyState journeyState;

    @BeforeEach
    void onceBeforeEachTestRuns() {
        journeyState = EasyMock.createMock(JourneyState.class);
    }

    @Test
    void shouldOrderOnDurationPathFirst() {
        SearchStateFactoryProvider.SearchStateDurationFactory nodeSearchStateFactory = new SearchStateFactoryProvider.SearchStateDurationFactory();

        GraphPathInMemory path = createMockPathOfLength(1);

        replayAll();
        NodeSearchState<Long> stateA = nodeSearchStateFactory.createNodeSearchState(getStateKey(1), TramDuration.ofMinutes(8), path, false, journeyState);
        NodeSearchState<Long> stateB = nodeSearchStateFactory.createNodeSearchState(getStateKey(2), TramDuration.ofMinutes(2), path, false, journeyState);
        NodeSearchState<Long> stateC = nodeSearchStateFactory.createNodeSearchState(getStateKey(3), TramDuration.ofMinutes(11), path, false, journeyState);

        PriorityQueue<NodeSearchState<Long>> queue = new PriorityQueue<>();
        queue.add(stateA);
        queue.add(stateB);
        queue.add(stateC);

        NodeSearchState<Long> first = queue.poll();
        NodeSearchState<Long> second = queue.poll();
        NodeSearchState<Long> thrid = queue.poll();

        verifyAll();

        assertEquals(stateC, first);
        assertEquals(stateA, second);
        assertEquals(stateB, thrid);

    }

    @Disabled("no longer using path length")
    @Test
    void shouldOrderOnDurationAfterLongestPath() {
        SearchStateFactoryProvider.SearchStateDurationFactory nodeSearchStateFactory = new SearchStateFactoryProvider.SearchStateDurationFactory();

        GraphPathInMemory pathA = createMockPathOfLength(8);
        GraphPathInMemory pathB = createMockPathOfLength(8);
        GraphPathInMemory pathC = createMockPathOfLength(4);

        replayAll();
        NodeSearchState<Long> stateA = nodeSearchStateFactory.createNodeSearchState(getStateKey(1), TramDuration.ofSeconds(50L), pathA, false, journeyState);
        NodeSearchState<Long> stateB = nodeSearchStateFactory.createNodeSearchState(getStateKey(2), TramDuration.ofSeconds(45L), pathB, false, journeyState);
        NodeSearchState<Long> stateC = nodeSearchStateFactory.createNodeSearchState(getStateKey(3), TramDuration.ofSeconds(60L), pathC, false, journeyState);

        PriorityQueue<NodeSearchState<Long>> queue = new PriorityQueue<>();
        queue.add(stateA);
        queue.add(stateB);
        queue.add(stateC);

        NodeSearchState<Long> first = queue.poll();
        NodeSearchState<Long> second = queue.poll();
        NodeSearchState<Long> third = queue.poll();

        verifyAll();

        assertEquals(stateB, first);
        assertEquals(stateA, second);
        assertEquals(stateC, third);

    }

    @Test
    void shouldOrderOnShortestPathFirstWhenMultipleJumpQueue() {
        SearchStateFactoryProvider.SearchStateDurationFactory nodeSearchStateFactory = new SearchStateFactoryProvider.SearchStateDurationFactory();

        GraphPathInMemory path = createMockPathOfLength(8);

        replayAll();
        NodeSearchState<Long> stateA = nodeSearchStateFactory.createNodeSearchState(getStateKey(1), TramDuration.ofMinutes(8), path, true, journeyState);
        NodeSearchState<Long> stateB = nodeSearchStateFactory.createNodeSearchState(getStateKey(2), TramDuration.ofMinutes(2), path, true, journeyState);
        NodeSearchState<Long> stateC = nodeSearchStateFactory.createNodeSearchState(getStateKey(3), TramDuration.ofMinutes(11), path, true, journeyState);

        PriorityQueue<NodeSearchState<Long>> queue = new PriorityQueue<>();
        queue.add(stateA);
        queue.add(stateB);
        queue.add(stateC);

        NodeSearchState<Long> first = queue.poll();
        NodeSearchState<Long> second = queue.poll();
        NodeSearchState<Long> thrid = queue.poll();

        verifyAll();

        assertEquals(stateB, first);
        assertEquals(stateA, second);
        assertEquals(stateC, thrid);
    }

    @Disabled("no longer using path length")
    @Test
    void shouldOrderOnDurationWhenSamePathLenAndMultipleJumpQueue() {

        SearchStateFactoryProvider.SearchStateDurationFactory nodeSearchStateFactory = new SearchStateFactoryProvider.SearchStateDurationFactory();

        GraphPathInMemory pathA = createMockPathOfLength(2);
        GraphPathInMemory pathB = createMockPathOfLength(2);
        GraphPathInMemory pathC = createMockPathOfLength(11);

        replayAll();
        NodeSearchState<Long> stateA = nodeSearchStateFactory.createNodeSearchState(getStateKey(1), TramDuration.ofSeconds(40L), pathA, true, journeyState);
        NodeSearchState<Long> stateB = nodeSearchStateFactory.createNodeSearchState(getStateKey(2), TramDuration.ofSeconds(30L), pathB, true, journeyState);
        NodeSearchState<Long> stateC = nodeSearchStateFactory.createNodeSearchState(getStateKey(3), TramDuration.ofSeconds(10L), pathC, true, journeyState);

        PriorityQueue<NodeSearchState<Long>> queue = new PriorityQueue<>();
        queue.add(stateA);
        queue.add(stateB);
        queue.add(stateC);

        NodeSearchState<Long> first = queue.poll();
        NodeSearchState<Long> second = queue.poll();
        NodeSearchState<Long> thrid = queue.poll();

        verifyAll();

        assertEquals(stateB, first);
        assertEquals(stateA, second);
        assertEquals(stateC, thrid);
    }

    @Test
    void shouldJumpQueue() {
        SearchStateFactoryProvider.SearchStateDurationFactory nodeSearchStateFactory = new SearchStateFactoryProvider.SearchStateDurationFactory();

        GraphPathInMemory path = createMockPathOfLength(8);

        replayAll();
        NodeSearchState<Long> stateA = nodeSearchStateFactory.createNodeSearchState(getStateKey(1), TramDuration.ofMinutes(8), path, false, journeyState);
        NodeSearchState<Long> stateB = nodeSearchStateFactory.createNodeSearchState(getStateKey(2), TramDuration.ofMinutes(8), path, true, journeyState);
        NodeSearchState<Long> stateC = nodeSearchStateFactory.createNodeSearchState(getStateKey(3), TramDuration.ofMinutes(8), path, false, journeyState);

        PriorityQueue<NodeSearchState<Long>> queue = new PriorityQueue<>();
        queue.add(stateA);
        queue.add(stateB);
        queue.add(stateC);

        NodeSearchState<Long> first = queue.poll();
        NodeSearchState<Long> second = queue.poll();
        NodeSearchState<Long> thrid = queue.poll();

        verifyAll();

        assertEquals(stateB, first);
        assertEquals(stateC, second);
        assertEquals(stateA, thrid);
    }

    @Test
    void shouldTestForDistance() {

        TramchesterConfig config = TestEnv.GET();
        Geography geography = new Geography(config);
        LocationRepository locationRepository = createMock(LocationRepository.class);

        Location<?> start = KnownLocations.nearBury.location();
        Location<?> destination = KnownLocations.nearAltrincham.location();

        JourneyState journeyStateA = createMock(JourneyState.class);
        JourneyState journeyStateB = createMock(JourneyState.class);
        JourneyState journeyStateC = createMock(JourneyState.class);

        expectLocationQuery(locationRepository, journeyStateA, TramStations.Cornbrook);
        expectLocationQuery(locationRepository, journeyStateB, TramStations.Shudehill);
        expectLocationQuery(locationRepository, journeyStateC, TramStations.NavigationRoad);

        GraphPathInMemory path = createMockPathOfLength(8);

        replayAll();
        SearchStateFactoryProvider.SearchStateDistanceFactory nodeSearchStateFactory =
                new SearchStateFactoryProvider.SearchStateDistanceFactory(geography, locationRepository, start, destination);

        NodeSearchState<?> stateA = nodeSearchStateFactory.createNodeSearchState(getStateKey(1), TramDuration.ofMinutes(8), path, false, journeyStateA);
        NodeSearchState<?> stateB = nodeSearchStateFactory.createNodeSearchState(getStateKey(2), TramDuration.ofMinutes(8), path, false, journeyStateB);
        NodeSearchState<?> stateC = nodeSearchStateFactory.createNodeSearchState(getStateKey(3), TramDuration.ofMinutes(8), path, false, journeyStateC);

        PriorityQueue<NodeSearchState<?>> queue = new PriorityQueue<>();
        queue.add(stateA);
        queue.add(stateB);
        queue.add(stateC);

        NodeSearchState<?> first = queue.poll();
        NodeSearchState<?> second = queue.poll();
        NodeSearchState<?> thrid = queue.poll();

        verifyAll();

        assertEquals(stateC, first);
        assertEquals(stateA, second);
        assertEquals(stateB, thrid);

    }

    private static void expectLocationQuery(LocationRepository locationRepository, JourneyState journeyStateA, TramStations victoria) {
        EasyMock.expect(journeyStateA.approxPosition()).andReturn(victoria.getLocationId());
        EasyMock.expect(locationRepository.getLatLong(victoria.getLocationId())).andReturn(victoria.fake());
    }

    private GraphPathInMemory createMockPathOfLength(final int len) {
        GraphPathInMemory path = createMock(GraphPathInMemory.class);
        EasyMock.expect(path.length()).andStubReturn(len);
        EasyMock.expect(path.duplicate()).andStubReturn(path);
        return path;
    }

    private static @NotNull SearchStateKey getStateKey(final int id) {
        return new SearchStateKey(new NodeIdInMemory(id), new GraphIdListInMem());
    }
}
