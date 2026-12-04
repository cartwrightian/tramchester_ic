package com.tramchester.graph.search.inMemory;

import com.tramchester.domain.time.TramDuration;
import com.tramchester.graph.core.inMemory.GraphPathInMemory;
import com.tramchester.graph.core.inMemory.SearchStateKey;
import com.tramchester.graph.search.inMemory.searchState.NodeSearchState;
import com.tramchester.graph.search.stateMachine.journeyState.JourneyState;
import com.tramchester.graph.search.PathRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

public class PathSearchState<M> {
    private static final Logger logger = LoggerFactory.getLogger(PathSearchState.class);

    // remaining working
    private final PriorityQueue<NodeSearchState<M>> nodeQueue;
    // state
    private final Map<SearchStateKey, TramDuration> currentCost;
    private final Map<SearchStateKey, JourneyState> journeyStates;
    // results
    final List<GraphPathInMemory> foundPaths;
    private final long numberJourneys;
    private final PathRequest diagnostics;

    PathSearchState(final SearchStateKey searchStateKey, final long numberJourneys, final PathRequest diagnostics,
                    final NodeSearchState<M> initial) {
        this.numberJourneys = numberJourneys;
        this.diagnostics = diagnostics;
        nodeQueue = new PriorityQueue<>();

        nodeQueue.add(initial);

        currentCost = new HashMap<>();
        currentCost.put(searchStateKey, TramDuration.ZERO);

        foundPaths = new ArrayList<>();
        journeyStates = new HashMap<>();
    }

    public void clear() {
        nodeQueue.clear();
        currentCost.clear();
        journeyStates.clear();
        foundPaths.clear();
    }

    public NodeSearchState<M> getNext() {
        return nodeQueue.poll();
    }

    public TramDuration getCurrentCost(final SearchStateKey stateKey) {
        return currentCost.getOrDefault(stateKey, FindPathsForJourney.NotVisitedDuration);
    }

    public void updateCost(final SearchStateKey stateKey, final TramDuration duration) {
        synchronized (nodeQueue) {
            currentCost.put(stateKey, duration);
        }
    }

    public boolean hasSeen(final SearchStateKey stateKey) {
        // can this get out of sink with the nodeQueue? i.e. have a cost but not corresponding node in the queue?
        synchronized (nodeQueue) {
            return currentCost.containsKey(stateKey);
        }
    }

    void updateCostAndUpdateQueue(final NodeSearchState<M> update) {
        synchronized (nodeQueue) {
            // clunky, relies on NodeSearchState defining equals to be on NodeId only
            if (nodeQueue.contains(update)) {
                nodeQueue.remove(update);
                nodeQueue.add(update);
            } else {
                String message = "Node was not in the queue " + update.getStateKey() + " for " + update;
                logger.error(message);
                throw new RuntimeException(message);
            }
            currentCost.put(update.getStateKey(), update.getDuration());
        }
    }

    void addCostAndQueue(final NodeSearchState<M> update) {
        synchronized (nodeQueue) {
            // doing this check causes a significant O(queueSize) overhead
//            if (nodeQueue.contains(update)) {
//                String message = "Already in queue " + update.getStateKey();
//                logger.error(message);
//                throw new RuntimeException(message);
//            }
            nodeQueue.add(update);
            currentCost.put(update.getStateKey(), update.getDuration());
        }
    }

    public List<GraphPathInMemory> getFoundPaths() {
        return new LinkedList<>(foundPaths);
    }

    public void addFoundPath(final GraphPathInMemory path) {
        synchronized (foundPaths) {
            foundPaths.add(path);
        }
    }

    @Override
    public String toString() {
        return "SearchState{" +
                "nodeQueue=" + nodeQueue +
                ", currentCost=" + currentCost +
                ", foundPaths=" + foundPaths +
                '}';
    }

    public void setJourneyState(final SearchStateKey id, final JourneyState journeyState) {
        journeyStates.put(id, journeyState);
    }

    public JourneyState getJourneyStateFor(final SearchStateKey stateKey) {
        if (!journeyStates.containsKey(stateKey)) {
            String message = "No journey state for " + stateKey;
            logger.error(message);
            throw new RuntimeException(message);
        }
        return journeyStates.get(stateKey);
    }

    public boolean continueSearch() {
        if (nodeQueue.isEmpty()) {
            logger.warn("Queue was empty for " + diagnostics);
            return false;
        }
        synchronized (foundPaths) {
            if (foundPaths.size()>=numberJourneys) {
                logger.info("Matched " + numberJourneys + " journeys for " + diagnostics);
                return false;
            }
        }
        return true;
    }


}
