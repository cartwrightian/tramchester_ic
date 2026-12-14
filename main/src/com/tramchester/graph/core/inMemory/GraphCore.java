package com.tramchester.graph.core.inMemory;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.tramchester.domain.CoreDomain;
import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.id.IdFor;
import com.tramchester.graph.GraphPropertyKey;
import com.tramchester.graph.core.*;
import com.tramchester.graph.reference.GraphLabel;
import com.tramchester.graph.reference.GraphLabels;
import com.tramchester.graph.reference.GraphLabelsFactory;
import com.tramchester.graph.reference.TransportRelationshipTypes;
import com.tramchester.metrics.Timing;
import org.apache.commons.collections4.SetUtils;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.spi.LoggingEventBuilder;

import javax.annotation.PreDestroy;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

@JsonPropertyOrder({"nodes", "relationships"})
public class GraphCore implements Graph {
    private static final Logger logger = LoggerFactory.getLogger(GraphCore.class);

    private final GraphIdFactory idFactory;
    private final GraphLabelsFactory graphLabelsFactory;

    private final NodesAndEdges nodesAndEdges;

    private final ConcurrentMap<GraphLabel, Set<NodeIdInMemory>> labelsToNodes;

    private final RelationshipsForNodes relationshipsForNodes;
    private final ConcurrentMap<NodeIdPair, ImmutableEnumSet<TransportRelationshipTypes>> relationshipTypesBetweenNodes;
    private final RelationshipTypeCounts relationshipTypeCounts;
    private final boolean diagnostics;
    private final boolean local; // => scoped to one single transaction

    /***
     * Use with care, normally want the local copy version of this cons
     * @param idFactory global id factory
     */
    GraphCore(final GraphIdFactory idFactory, final GraphLabelsFactory graphLabelsFactory) {
        this(idFactory, graphLabelsFactory,false);
    }

    public GraphCore(final GraphIdFactory idFactory, final GraphLabelsFactory graphLabelsFactory, final boolean local) {
        this.idFactory = idFactory;
        this.graphLabelsFactory = graphLabelsFactory;

        nodesAndEdges = new NodesAndEdges();

        relationshipsForNodes = new RelationshipsForNodes();
        labelsToNodes = new ConcurrentHashMap<>();
        relationshipTypeCounts = new RelationshipTypeCounts();
        relationshipTypesBetweenNodes = new ConcurrentHashMap<>();

        // TODO into config and consolidate with neo4j diag option?
        diagnostics = false;

        this.local = local;
    }

    void start() {
        doStart(false); // the global scope
    }

    public void doStart(final boolean local) {
        if (this.local!=local) {
            throw new RuntimeException("Scoping issue, called with local=" + local + " but created as " + this.local);
        }
        final String postfix = local ? "local" : "global";
        final LoggingEventBuilder level = local ? logger.atDebug() : logger.atInfo();

        level.log("Starting " + postfix);
        for(GraphLabel label : GraphLabel.values()) {
            labelsToNodes.put(label, new HashSet<>());
        }
        relationshipTypeCounts.reset();
        level.log("started " + postfix);
    }

    @PreDestroy
    public void stop() {
        doStop(false);
    }

    protected void doStop(final boolean local) {
        if (this.local!=local) {
            throw new RuntimeException("Scoping issue, called with local=" + local + " but created as " + this.local);
        }

        final String postfix = local ? "local" : "global";
        final LoggingEventBuilder level = local ? logger.atDebug() : logger.atInfo();

        level.log("stop " + postfix);

        if (diagnostics && !local) {
            nodesAndEdges.logUnusedProperties(logger);
        }

        synchronized (nodesAndEdges) {

            nodesAndEdges.clear();
            relationshipsForNodes.clear();
            relationshipTypesBetweenNodes.clear();

            relationshipTypeCounts.reset();

            labelsToNodes.clear();
        }

        level.log("stopped " + postfix);
    }

    public static GraphCore createFrom(final GraphIdFactory graphIdFactory, final GraphLabelsFactory graphLabelsFactory,
                                       final Stream<GraphNodeInMemory> nodes, final Stream<GraphRelationshipInMemory> relationships) {
        final GraphCore result = new GraphCore(graphIdFactory, graphLabelsFactory);
        result.start();

        result.addNodes(nodes);
        result.addRelationships(relationships);

        return result;
    }

    private void addRelationships(final Stream<GraphRelationshipInMemory> relationships) {
        try(Timing _ = new Timing(logger,"Loading relationships" )) {
            relationships.forEach(relationship -> {
                final NodeIdPair startEnd = relationship.getStartEnd();
                final TransportRelationshipTypes type = relationship.getType();
                checkRelationshipOfTypeNotAlreadyPresent(type, startEnd);
                insertRelationship(relationship, type, startEnd);
            });
            updateNextRelationshipId();
        }
    }

    private void addNodes(final Stream<GraphNodeInMemory> nodes) {
        try(Timing _ = new Timing(logger,"Loading nodes" )) {
            nodes.forEach(node -> {

                // add the node using id from the saved version
                final NodeIdInMemory id = node.getId();
                nodesAndEdges.addNode(id, node);

                // update labels for the node
                final GraphLabels labels = node.getLabels();
                labels.forEach(label -> labelsToNodes.get(label).add(id));
            });
            // using loaded id's so work out new next node id
            updateNextNodeId();
        }
    }

    private synchronized void updateNextNodeId() {
        nodesAndEdges.refreshNextNodeIdInto(idFactory);
    }

    private synchronized void updateNextRelationshipId() {
        nodesAndEdges.captureNextRelationshipId(idFactory);
    }

    @NotNull
    @Override
    public GraphNodeInMemory createNode(final ImmutableEnumSet<GraphLabel> requestedLabels) {
        final GraphLabels labels = graphLabelsFactory.getFor(requestedLabels);
        synchronized (nodesAndEdges) {
            final int id = idFactory.getNextNodeId();
            final NodeIdInMemory idInMemory;
            idInMemory = new NodeIdInMemory(id);

            final GraphNodeInMemory graphNodeInMemory = new GraphNodeInMemory(idInMemory, labels, diagnostics);
            return insertNode(graphNodeInMemory, labels);
        }
    }

    synchronized GraphNodeInMemory insertNode(final GraphNodeInMemory nodeToInsert, final GraphLabels labels) {
        final NodeIdInMemory id = nodeToInsert.getId();
        nodesAndEdges.addNode(id, nodeToInsert);
        labels.forEach(label -> labelsToNodes.get(label).add(id));
        return nodeToInsert;
    }

    @Override
    public GraphRelationshipInMemory createRelationship(final TransportRelationshipTypes relationshipType,
                                                        final GraphNodeInMemory begin,
                                                        final GraphNodeInMemory end) {
        synchronized (nodesAndEdges) {
            final NodeIdInMemory beginId = begin.getId();
            final NodeIdInMemory endId = end.getId();

            final NodeIdPair key = new NodeIdPair(beginId, endId);

            checkAndUpdateExistingRelationships(relationshipType, key);

            final int id = idFactory.getNextRelationshipId();
            final GraphRelationshipInMemory relationship = new GraphRelationshipInMemory(relationshipType,
                    new RelationshipIdInMemory(id), beginId, endId, diagnostics);

            return insertRelationship(relationship, relationshipType, key);
        }
    }

    GraphRelationshipInMemory insertRelationship(final GraphRelationshipInMemory relationship, final TransportRelationshipTypes relationshipType,
                                                 final NodeIdPair key) {

        final RelationshipIdInMemory relationshipId = relationship.getId();

        // TODO sanity check direction and type have not changed? These are immutable properties for the relationship
        nodesAndEdges.putRelationship(relationshipId, relationship);

        final boolean addOutbound = putOutboundTo(key.first(), relationshipId, relationshipType);
        final boolean addInbound = putInboundTo(key.second(), relationshipId, relationshipType);
        if (addInbound||addOutbound) {
            relationshipTypeCounts.increment(relationshipType);
        }
        if (!relationshipTypesBetweenNodes.containsKey(key)) {
            relationshipTypesBetweenNodes.put(key, relationshipType.singleton());
        } else {
            relationshipTypesBetweenNodes.computeIfPresent(key, (_, existing) -> existing.with(relationshipType));
        }
        return relationship;
    }

    private void checkRelationshipOfTypeNotAlreadyPresent(final TransportRelationshipTypes relationshipType, final NodeIdPair idPair ) {

        if (relationshipTypesBetweenNodes.containsKey(idPair)) {
            if (relationshipTypesBetweenNodes.get(idPair).contains(relationshipType)) {
                // can only have one of the specified type
                String message = "Already have relationship of type " + relationshipType + " between " + idPair;
                logger.error(message);
                throw new RuntimeException(message);
            }
        }
    }

    private void checkAndUpdateExistingRelationships(final TransportRelationshipTypes relationshipType,
                                                     final NodeIdPair idPair) {
        // final NodeIdPair idPair = NodeIdPair.of(beginId, endId);

        if (relationshipTypesBetweenNodes.containsKey(idPair)) {
            if (relationshipTypesBetweenNodes.get(idPair).contains(relationshipType)) {
                // can only have one of the specified type
                String message = "Already have relationship of type " + relationshipType + " between " + idPair;
                logger.error(message);
                throw new RuntimeException(message);
            } else {
                // record we have a relationship of this type between begin and end nodes
                relationshipTypesBetweenNodes.computeIfPresent(idPair,
                        (_, existing) -> existing.with(relationshipType));
            }
        } else {
            // no relationships for this node yet
            relationshipTypesBetweenNodes.put(idPair, relationshipType.singleton());
        }
    }

    /***
     * Add an inbound for node nodeId
     * @param nodeId parent node id
     * @param relationshipId id of outbound relationship to add
     * @return true if added a new relationship
     */
    private boolean putInboundTo(final GraphNodeId nodeId, final RelationshipIdInMemory relationshipId, final TransportRelationshipTypes relationshipType) {
        return relationshipsForNodes.addInboundFor(nodeId, relationshipId, relationshipType);
    }

    /***
     * Add an outbound for node nodeId
     * @param nodeId parent node id
     * @param relationshipId id of outbound relationship to add
     * @return true if added a new relationship
     */
    private boolean putOutboundTo(final GraphNodeId nodeId, final RelationshipIdInMemory relationshipId, final TransportRelationshipTypes relationshipType) {
        return relationshipsForNodes.addOutboundFor(nodeId, relationshipId, relationshipType);
    }

    @Override
    public Stream<GraphRelationship> findRelationshipsImmutableFor(final NodeIdInMemory id, final GraphDirection direction) {
        return findRelationshipsMutableFor(id, direction).map(item -> item);
    }

    @Override
    public Stream<GraphRelationshipInMemory> findRelationshipsMutableFor(final NodeIdInMemory id, final GraphDirection direction) {
        synchronized (nodesAndEdges) {
            final RelationshipsForNode relationshipsForNode = relationshipsForNodes.get(id);
            return switch (direction) {
                case Outgoing -> nodesAndEdges.getOutbounds(relationshipsForNode);
                case Incoming -> nodesAndEdges.getInbounds(relationshipsForNode);
                case Both -> Stream.concat(nodesAndEdges.getOutbounds(relationshipsForNode),
                        nodesAndEdges.getInbounds(relationshipsForNode));
            };
        }
    }

    @Override
    public Stream<GraphRelationship> findRelationshipsImmutableFor(final NodeIdInMemory id, final GraphDirection direction,
                                                                   final ImmutableEnumSet<TransportRelationshipTypes> types) {
        return findRelationshipsMutableFor(id, direction, types).map(item -> item);
    }

    @Override
    public Stream<GraphRelationshipInMemory> findRelationshipsMutableFor(final NodeIdInMemory id, final GraphDirection direction,
                                                                         final ImmutableEnumSet<TransportRelationshipTypes> types) {
        synchronized (nodesAndEdges) {
            final RelationshipsForNode relationshipsForNode = relationshipsForNodes.get(id);
            return switch (direction) {
                case Outgoing -> nodesAndEdges.getOutbounds(relationshipsForNode, types);
                case Incoming -> nodesAndEdges.getInbounds(relationshipsForNode, types);
                case Both -> Stream.concat(nodesAndEdges.getOutbounds(relationshipsForNode, types),
                        nodesAndEdges.getInbounds(relationshipsForNode, types));
            };
        }
    }

    /***
     * Find single relationship
     * If one found returns that
     * If none found return null
     * If >1 found throws exception
     * @param id the node id
     * @param direction Incoming or Outgoing
     * @param transportRelationshipType type of relationship
     * @return the single relationship that matched
     */
    @Override
    public GraphRelationshipInMemory getSingleRelationshipMutable(final NodeIdInMemory id, final GraphDirection direction,
                                                                  final TransportRelationshipTypes transportRelationshipType) {
        final List<GraphRelationshipInMemory> result = findRelationshipsMutableFor(id, direction, transportRelationshipType.singleton()).
                //filter(rel -> rel.isType(transportRelationshipType)).
                toList();

        if (result.isEmpty()) {
            return null;
        }
        if (result.size()==1) {
            return result.getFirst();
        }

        String msg = "Wrong number of relationships " + result.size();
        logger.error(msg);
        throw new GraphException(msg);
    }

    @Override
    public void delete(final RelationshipIdInMemory relId) {
        synchronized (nodesAndEdges) {
            if (!nodesAndEdges.hasRelationship(relId)) {
                String msg = "Cannot delete relationship, missing id " + relId;
                logger.error(msg);
                throw new GraphException(msg);
            }
            final GraphRelationshipInMemory relationship = nodesAndEdges.getRelationship(relId);
            final GraphNodeId begin = relationship.getStartId();
            final GraphNodeId end = relationship.getEndId();

            final TransportRelationshipTypes type = relationship.getType();
            deleteRelationshipFrom(begin, relId, type);
            deleteRelationshipFrom(end, relId, type);

            nodesAndEdges.removeRelationship(relId);

            relationshipTypeCounts.decrement(type);
        }
    }

    @Override
    public void delete(final NodeIdInMemory id) {
        synchronized (nodesAndEdges) {
            if (!nodesAndEdges.hasNode(id)) {
                String msg = "Missing id " + id;
                logger.error(msg);
                throw new GraphException(msg);
            }

            // relationships
            relationshipsForNodes.remove(id);
            // label map
            final GraphLabels labels = nodesAndEdges.getNode(id).getLabels();
            labels.forEach(label -> labelsToNodes.get(label).remove(id));
            // the node
            nodesAndEdges.removeNode(id);
        }
    }

    private void deleteRelationshipFrom(final GraphNodeId graphNodeId, final RelationshipIdInMemory relationshipId,
                                        TransportRelationshipTypes type) {
        relationshipsForNodes.removeFrom(graphNodeId, relationshipId, type);
    }

    @Override
    public GraphNodeInMemory getNodeMutable(final NodeIdInMemory nodeId) {
        return nodesAndEdges.getNode(nodeId);
    }

    @Override
    public GraphNode getNodeImmutable(final NodeIdInMemory nodeId) {
        return nodesAndEdges.getNode(nodeId);
    }

    @Override
    public Stream<GraphNodeInMemory> findNodesMutable(final GraphLabel graphLabel) {
        synchronized (nodesAndEdges) {
            final Set<NodeIdInMemory> matchingIds = labelsToNodes.get(graphLabel);
            return matchingIds.stream().map(nodesAndEdges::getNode);
        }
    }

    @JsonIgnore
    @Override
    public boolean isImmutable() {
        return false;
    }

    /***
     * primarily for test/analysis support
     * @return all nodes in the DB
     */
    @JsonIgnore
    @Override
    public Stream<GraphNode> allNodes() {
        return nodesAndEdges.getNodes().stream().map(node->node);
    }

    @Override
    public GraphLabels updateLabels(final GraphLabels original, final GraphLabel addition) {
        return graphLabelsFactory.appendTo(original, addition);
    }

    @Override
    public Stream<GraphNode> findNodesImmutable(final GraphLabel graphLabel) {
        return findNodesMutable(graphLabel).map(item -> item);
    }

    @Override
    public Stream<GraphNode> findNodesImmutable(final GraphLabel label, final GraphPropertyKey key, final String text) {
        return findNodesMutable(label).
                filter(node -> node.hasProperty(key)).
                filter(node -> node.getProperty(key).equals(text)).
                map(item -> item);
    }

    @Override
    public Stream<GraphNode> findNodesImmutable(GraphLabel label, GraphPropertyKey key, IdFor<? extends CoreDomain> id) {
        return findNodesMutable(label).
                filter(node -> node.hasProperty(key)).
                filter(node -> node.getProperty(key).equals(id)).
                map(item -> item);
    }

    @Override
    public Stream<GraphRelationship> findRelationships(final TransportRelationshipTypes type) {
        return nodesAndEdges.getRelationships().stream().
                filter(rel -> rel.isType(type)).
                map(item -> item);
    }

    @Override
    public Stream<GraphRelationship> findRelationships(final ImmutableEnumSet<TransportRelationshipTypes> types) {
        return nodesAndEdges.getRelationships().stream().
                filter(rel -> types.contains(rel.getType())).
                map(item -> item);
    }

    @Override
    public GraphRelationshipInMemory getRelationship(final RelationshipIdInMemory graphRelationshipId) {
        synchronized (nodesAndEdges) {
            if (nodesAndEdges.hasRelationship(graphRelationshipId)) {
                return nodesAndEdges.getRelationship(graphRelationshipId);
            } else {
                String msg = "No such relationship " + graphRelationshipId;
                logger.error(msg);
                throw new GraphException(msg);
            }
        }
    }

    @Override
    public void addLabel(final NodeIdInMemory id, final GraphLabel label) {
        synchronized (nodesAndEdges) {
            labelsToNodes.get(label).add(id);
        }
    }

    @JsonIgnore
    public long getNumberOf(TransportRelationshipTypes relationshipType) {
        return relationshipTypeCounts.get(relationshipType);
    }

    @Override
    public void commit(final GraphTransaction owningTransaction) {
        throw new RuntimeException("Unexpected commit for " + owningTransaction);
    }

    @Override
    public void close(final GraphTransaction owningTransaction) {
        throw new RuntimeException("Unexpected close for " + owningTransaction);
    }

    @Override
    public Stream<GraphNodeInMemory> getUpdatedNodes() {
        throw new RuntimeException("Not implemented for core");
    }

    @Override
    public Stream<GraphRelationshipInMemory> getUpdatedRelationships() {
        throw new RuntimeException("Not implemented for core");
    }

    /***
     * Save and Test support
     *
     * @return Nodes and Edges support
     */
    public NodesAndEdges getNodesAndEdges() {
        return nodesAndEdges;
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) return false;
        GraphCore graph = (GraphCore) o;
        return Objects.equals(nodesAndEdges, graph.nodesAndEdges) &&
                Objects.equals(relationshipsForNodes, graph.relationshipsForNodes) &&
                Objects.equals(relationshipTypesBetweenNodes, graph.relationshipTypesBetweenNodes) &&
                Objects.equals(labelsToNodes, graph.labelsToNodes) &&
                Objects.equals(relationshipTypeCounts, graph.relationshipTypeCounts);
    }

    @Override
    public int hashCode() {
        return Objects.hash(nodesAndEdges, relationshipsForNodes, relationshipTypesBetweenNodes, labelsToNodes, relationshipTypeCounts);
    }

    @Override
    public String toString() {
        return "Graph{" +
                ", nodesAndEdges=" + nodesAndEdges +
                ", labelsToNodes=" + labelsToNodes.size() +
                ", relationshipsForNodes=" + relationshipsForNodes.size() +
                ", relationshipTypesBetweenNodes=" + relationshipTypesBetweenNodes.size() +
                ", relationshipTypeCounts=" + relationshipTypeCounts +
                '}';
    }

    /***
     * Test support
     * @param a
     * @param b
     * @return true if same
     */
    public static boolean same(final GraphCore a, final GraphCore b) {
        if (a.local != b.local) {
            throw new RuntimeException("Mismatch on scoping a.local = " + a.local + " and b.local=" + b.local);
        }

        if (!GraphIdFactory.same(a.idFactory, b.idFactory)) {
            logger.error("check same idFactory" + a.idFactory + "!=" + b.idFactory);
            return false;
        }
        if (!(a.relationshipTypeCounts.equals(b.relationshipTypeCounts))) {
            logger.error("check same relationship type counts " + a.relationshipTypeCounts + "!=" + b.relationshipTypeCounts);
            return false;
        }
        if (!a.nodesAndEdges.equals(b.nodesAndEdges)) {
            logger.error("check same nodesAndEdges" + a.nodesAndEdges + "!=" + b.nodesAndEdges);
            return false;
        }
        if (!same(a.relationshipsForNodes.theMap, b.relationshipsForNodes.theMap)) {
            logger.error("check same relationships for nodes " + a.relationshipsForNodes + "!=" + b.relationshipsForNodes);
            return false;
        }
        if (!same(a.relationshipTypesBetweenNodes, b.relationshipTypesBetweenNodes)) {
            logger.error("check same relationship types " + a.relationshipTypesBetweenNodes + "!=" + b.relationshipTypesBetweenNodes);
            return false;
        }
        return true;
    }

    private static boolean same(Map<?, ?> a, Map<?, ?> b) {
        final Set<Map.Entry<?, ?>> diffs = SetUtils.disjunction(a.entrySet(), b.entrySet());
        if (diffs.isEmpty()) {
            return true;
        }
        logger.error("Diffs " + diffs);
        return false;
    }

    public boolean hasNodeId(NodeIdInMemory nodeId) {
        return nodesAndEdges.hasNode(nodeId);
    }

    public boolean hasRelationshipId(RelationshipIdInMemory graphRelationshipId) {
        return nodesAndEdges.hasRelationship(graphRelationshipId);
    }

    public void commitChanges(final Graph mutatedGraph, final Set<RelationshipIdInMemory> relationshipsToDelete,
                              final Set<NodeIdInMemory> nodesToDelete) {
        if (this.local) {
            String message = "Commit against a local copy!";
            logger.error(message);
            throw new RuntimeException(message);
        }

        synchronized (nodesAndEdges) {
            for (RelationshipIdInMemory relationshipIdInMemory : relationshipsToDelete) {
                delete(relationshipIdInMemory);
            }
            for (NodeIdInMemory nodeIdInMemory : nodesToDelete) {
                delete(nodeIdInMemory);
            }

            final Stream<GraphNodeInMemory> nodesFromChild = mutatedGraph.getUpdatedNodes();
            nodesFromChild.forEach(node -> {
                insertNode(node, node.getLabels());
                node.setClean();
            });

            final Stream<GraphRelationshipInMemory> relationshipsFromChild = mutatedGraph.getUpdatedRelationships();
            relationshipsFromChild.forEach(relationship -> {
                insertRelationship(relationship, relationship.getType(), relationship.getStartEnd());
                relationship.setClean();
            });
        }

    }

    Stream<RelationshipIdInMemory> getRelationshipsIdsFor(final NodeIdInMemory nodeId) {
        return relationshipsForNodes.getRelationshipIdsFor(nodeId);
    }

    public ImmutableEnumSet<TransportRelationshipTypes> getTypesBetween(final GraphNodeId idA, final GraphNodeId idB) {
        final NodeIdPair key = NodeIdPair.of((NodeIdInMemory) idA, (NodeIdInMemory) idB);
        return relationshipTypesBetweenNodes.getOrDefault(key, TransportRelationshipTypes.NoneOf);
    }

    /***
     * Cached, performance
     */
    private static class RelationshipTypeCounts {
        ConcurrentHashMap<TransportRelationshipTypes, AtomicInteger> theMap;

        RelationshipTypeCounts() {
            theMap = new ConcurrentHashMap<>();
            reset();
        }

        public void reset() {
            for(TransportRelationshipTypes type : TransportRelationshipTypes.values()) {
                theMap.put(type, new AtomicInteger(0));
            }
        }

        public void increment(final TransportRelationshipTypes relationshipType) {
            theMap.get(relationshipType).getAndIncrement();
        }

        public synchronized void decrement(final TransportRelationshipTypes relationshipType) {
            theMap.get(relationshipType).getAndDecrement();
        }

        public synchronized int get(final TransportRelationshipTypes relationshipType) {
            return theMap.get(relationshipType).get();
        }

        @Override
        public boolean equals(Object o) {
            if (o == null || getClass() != o.getClass()) return false;
            RelationshipTypeCounts that = (RelationshipTypeCounts) o;
            // can't compare directly when using Atomic Ints
            boolean keysSame = theMap.keySet().equals(that.theMap.keySet());
            if (keysSame) {
                for (TransportRelationshipTypes relationshipType : theMap.keySet()) {
                    if (theMap.get(relationshipType).get()!=that.theMap.get(relationshipType).get()) {
                        return false;
                    }
                }
                return true;
            }
            return false;
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(theMap);
        }

        @Override
        public String toString() {
            return "RelationshipTypeCounts{" +
                    "theMap=" + theMap +
                    '}';
        }
    }

    private static class RelationshipsForNodes {
        private final ConcurrentMap<GraphNodeId, RelationshipsForNode> theMap;

        private RelationshipsForNodes() {
            theMap = new ConcurrentHashMap<>();
        }

        public synchronized void clear() {
            theMap.clear();
        }

        public synchronized Stream<RelationshipIdInMemory> getRelationshipIdsFor(final NodeIdInMemory nodeId) {
            return theMap.getOrDefault(nodeId, RelationshipsForNode.empty()).getRelationshipIds();
        }

        public synchronized boolean addInboundFor(final GraphNodeId nodeId, final RelationshipIdInMemory relationshipId,
                                                  final TransportRelationshipTypes relationshipType) {
            final RelationshipsForNode relationshipsForNode = theMap.computeIfAbsent(nodeId, key -> new RelationshipsForNode());
            return relationshipsForNode.putInbound(relationshipId, relationshipType);
        }

        public synchronized boolean addOutboundFor(final GraphNodeId nodeId, final RelationshipIdInMemory relationshipId,
                                                   final TransportRelationshipTypes relationshipType) {
            final RelationshipsForNode relationshipsForNode = theMap.computeIfAbsent(nodeId, key -> new RelationshipsForNode());
            return relationshipsForNode.putOutbound(relationshipId, relationshipType);
        }
        public synchronized RelationshipsForNode get(final NodeIdInMemory id) {
            return theMap.getOrDefault(id, RelationshipsForNode.empty());
        }

        public synchronized void remove(final NodeIdInMemory id) {
            if (theMap.containsKey(id)) {
                final RelationshipsForNode forNode = theMap.get(id);
                if (!forNode.isEmpty()) {
                    String msg = "Node " + id + " still has relationships " + forNode;
                    logger.error(msg);
                    throw new GraphException(msg);
                }
                theMap.remove(id);
            }
        }

        public synchronized void removeFrom(final GraphNodeId graphNodeId, final RelationshipIdInMemory relationshipId,
                                            final TransportRelationshipTypes type) {
            if (theMap.containsKey(graphNodeId)) {
                final RelationshipsForNode relationshipsForNode = theMap.get(graphNodeId);
                relationshipsForNode.remove(relationshipId, type);
            }
        }

        public long size() {
            return theMap.size();
        }
    }
}
