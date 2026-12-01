package com.tramchester.graph.search.inMemory;


import com.tramchester.config.TramchesterConfig;
import com.tramchester.domain.collections.Running;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.domain.time.TramTime;
import com.tramchester.graph.core.*;
import com.tramchester.graph.core.inMemory.GraphPathInMemory;
import com.tramchester.graph.core.inMemory.GraphTransactionInMemory;
import com.tramchester.graph.core.inMemory.SearchStateKey;
import com.tramchester.graph.reference.GraphLabels;
import com.tramchester.graph.search.InterchangeGraphNodeLookup;
import com.tramchester.graph.search.PathRequest;
import com.tramchester.graph.search.diagnostics.GraphEvaluationAction;
import com.tramchester.graph.search.inMemory.searchState.NodeSearchState;
import com.tramchester.graph.search.inMemory.searchState.NodeSearchStateFactory;
import com.tramchester.graph.search.stateMachine.journeyState.JourneyState;
import com.tramchester.graph.search.stateMachine.states.ImmutableTraversalState;
import com.tramchester.graph.search.stateMachine.states.NotStartedState;
import com.tramchester.graph.search.stateMachine.states.TraversalStateFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedList;
import java.util.List;
import java.util.stream.Stream;

import static com.tramchester.graph.reference.TransportRelationshipTypes.DIVERSION;

public class FindPathsForJourney<METRIC> {

    public static final TramDuration NotVisitedDuration = TramDuration.MAX_VALUE;

    private static final Logger logger = LoggerFactory.getLogger(FindPathsForJourney.class);

    private final GraphTransactionInMemory txn;
    private final GraphNode startNode;
    private final boolean depthFirst;
    private final TramRouteEvaluator evaluator;
    private final TraversalStateFactory traversalStateFactory;
    private final long numberJourneys;
    private final InterchangeGraphNodeLookup interchangeGraphLookup;
    private final NodeSearchStateFactory<METRIC> nodeSearchStateFactory;

    public FindPathsForJourney(final GraphTransaction txn, final GraphNode startNode, final TramchesterConfig config,
                               final TramRouteEvaluator evaluator, final TraversalStateFactory traversalStateFactory,
                               final long numberJourneys, final InterchangeGraphNodeLookup interchangeGraphLookup,
                               final NodeSearchStateFactory<METRIC> nodeSearchStateFactory) {
        this.txn = (GraphTransactionInMemory) txn;
        this.startNode = startNode;
        this.depthFirst = config.getDepthFirst();
        this.evaluator = evaluator;
        this.traversalStateFactory = traversalStateFactory;
        this.numberJourneys = numberJourneys;
        this.interchangeGraphLookup = interchangeGraphLookup;
        this.nodeSearchStateFactory = nodeSearchStateFactory;
    }

    public Stream<GraphPath> findPaths(final TramTime actualQueryTime, final Running running, final PathRequest pathRequest) {

        final NotStartedState initialTraversalState = new NotStartedState(traversalStateFactory,
                startNode.getId(), txn, interchangeGraphLookup);

        final JourneyState journeyState = new JourneyState(actualQueryTime, initialTraversalState);

        final GraphPathInMemory initialPath = new GraphPathInMemory();

        final SearchStateKey stateKey = SearchStateKey.create(initialPath, startNode.getId());

        final NodeSearchState<METRIC> initial = nodeSearchStateFactory.createInitialState(stateKey, initialPath);

        final PathSearchState<METRIC> searchState = new PathSearchState<>(stateKey, numberJourneys, pathRequest, initial);
        searchState.setJourneyState(stateKey, journeyState);

        // TODO ideally want yield/stream here
        while (searchState.continueSearch() && running.isRunning()) {
            final NodeSearchState<METRIC> nodeSearchState = searchState.getNext();
            visitNodeOnPath(nodeSearchState, searchState);
        }

        final List<GraphPathInMemory> results = searchState.getFoundPaths();
        searchState.clear();

        // downcast
        return results.stream().map(item -> item);
    }

    private void visitNodeOnPath(final NodeSearchState<METRIC> nodeSearchState, final PathSearchState<METRIC> searchState) {

        final boolean debugEnabled = logger.isDebugEnabled();

        final SearchStateKey stateKey = nodeSearchState.getStateKey();
        final GraphNode currentNode = txn.getNodeById(stateKey.getNodeId());

        final GraphPathInMemory existingPath = nodeSearchState.getPathToHere();
        final GraphPathInMemory pathToCurrentNode = existingPath.duplicateWith(txn, currentNode);

        final JourneyState existingState = searchState.getJourneyStateFor(stateKey);

        final JourneyState graphStateForChildren = getNextState(existingPath, existingState, currentNode);

        final GraphEvaluationAction result = evaluator.evaluate(pathToCurrentNode, existingState);

        if (result==GraphEvaluationAction.EXCLUDE_AND_PRUNE) {
            if (debugEnabled) {
                logger.debug("Exclude and prune");
            }
            return;
        }

        if (evaluator.matchesDestination(stateKey.getNodeId())) {
            if (debugEnabled) {
                logger.debug("Found destination");
            }
            searchState.addFoundPath(pathToCurrentNode);
        }

        if (result==GraphEvaluationAction.INCLUDE_AND_PRUNE) {
            // have now added to reached dest if needed
            if (debugEnabled) {
                logger.info("Include and prune");
            }
            return;
        }

        final Stream<GraphRelationship> outgoing = expand(graphStateForChildren);
        final TramDuration currentCostToNode = searchState.getCurrentCost(stateKey);

        expandRelationshipsForNode(searchState, graphStateForChildren, outgoing, currentCostToNode, pathToCurrentNode);
    }

    private void expandRelationshipsForNode(final PathSearchState<METRIC> searchState, final JourneyState journeyStateForChildren,
                                            final Stream<GraphRelationship> outgoing,
                                            final TramDuration costToParentNode, final GraphPathInMemory pathToParentNode) {
        final List<NodeSearchState<METRIC>> updatedNodes = new LinkedList<>();
        final List<NodeSearchState<METRIC>> notVisitedYet = new LinkedList<>();

        outgoing.forEach(graphRelationship -> {
            final GraphNodeId endNodeId = graphRelationship.getEndNodeId(txn);

            final GraphPathInMemory continuePath;
            if (depthFirst) {
                continuePath = pathToParentNode.duplicateWith(txn, graphRelationship);
            } else {
                continuePath = pathToParentNode.duplicate();
            }

            final TramDuration relationshipCost = graphRelationship.getCost();
            final TramDuration newCost = relationshipCost.plus(costToParentNode);

            final SearchStateKey endStateKey = SearchStateKey.create(pathToParentNode, endNodeId);
            final boolean alreadySeen = searchState.hasSeen(endStateKey);

            // prioritise those Towards Dest
            final boolean towardsDest = evaluator.matchesDestination(endNodeId);
            final NodeSearchState<METRIC> nextSearchNodeState = nodeSearchStateFactory.createNodeSearchState(endStateKey, newCost,
                    continuePath, towardsDest, journeyStateForChildren);

            if (alreadySeen) {
                final TramDuration currentDurationForEnd = searchState.getCurrentCost(endStateKey);
                // TODO is this correct?
                if (newCost.compareTo(currentDurationForEnd) != 0) {
                    updatedNodes.add(nextSearchNodeState);
                }
            } else { // not seen before
                searchState.updateCost(endStateKey, newCost);
                notVisitedYet.add(nextSearchNodeState);
            }
        });

        notVisitedYet.forEach(toVisit -> {
            searchState.addCostAndQueue(toVisit);
            searchState.setJourneyState(toVisit.getStateKey(), journeyStateForChildren);
        });

        updatedNodes.forEach(toUpdate -> {
            final SearchStateKey searchStateKey = toUpdate.getStateKey();
            if (depthFirst) {
                searchState.updateCost(searchStateKey, toUpdate.getDuration());
            } else {
                searchState.updateCostAndUpdateQueue(toUpdate);
            }
            searchState.setJourneyState(searchStateKey, journeyStateForChildren);
        });
    }

    JourneyState getNextState(final GraphPath pathToHere, final JourneyState currentJourneyState, final GraphNode currentNode) {

        final ImmutableTraversalState currentTraversalState = currentJourneyState.getTraversalState();

        final JourneyState journeyStateForChildren = JourneyState.fromPrevious(currentJourneyState);

        if (currentNode.getId().equals(startNode.getId())) {
            // point to 'real' start node -> mirroring the way the existing implementation works
            final ImmutableTraversalState nextTraversalState = currentTraversalState.nextState(startNode.getLabels(), startNode,
                    journeyStateForChildren, TramDuration.ZERO, false);
            journeyStateForChildren.updateTraversalState(nextTraversalState);

        } else {
            final GraphRelationship lastRelationship = pathToHere.getLastRelationship(txn);
            final TramDuration cost = lastRelationship.getCost();

            if (cost.moreThan(TramDuration.ZERO)) {
                final TramDuration totalCost = currentJourneyState.getTotalDurationSoFar();
                final TramDuration total = totalCost.plus(cost);
                journeyStateForChildren.updateTotalCost(total);
            }

            final boolean arrivedViaDiversion = lastRelationship.isType(DIVERSION);
            currentJourneyState.incrementDiversions();

            // sanity check
            if (!lastRelationship.getEndNodeId(txn).equals(currentNode.getId())) {
                throw new RuntimeException("end node mismatch " + pathToHere + " current node " + currentNode);
            }

            final GraphLabels labels = currentNode.getLabels();
            final ImmutableTraversalState traversalStateForChildren = currentTraversalState.nextState(labels, currentNode,
                    journeyStateForChildren, cost, arrivedViaDiversion);

            journeyStateForChildren.updateTraversalState(traversalStateForChildren);
        }

        return journeyStateForChildren;

    }

    private Stream<GraphRelationship> expand(final JourneyState currentState) {
        final ImmutableTraversalState currentTraversalState = currentState.getTraversalState();
        return currentTraversalState.getOutbounds();
    }


    public interface GraphRelationshipFilter {
        boolean include(GraphRelationship relationship);
    }

}
