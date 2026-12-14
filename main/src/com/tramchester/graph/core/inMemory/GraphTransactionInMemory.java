package com.tramchester.graph.core.inMemory;

import com.tramchester.domain.CoreDomain;
import com.tramchester.domain.GraphProperty;
import com.tramchester.domain.HasGraphLabel;
import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.id.HasId;
import com.tramchester.domain.id.IdFor;
import com.tramchester.graph.GraphPropertyKey;
import com.tramchester.graph.core.*;
import com.tramchester.graph.reference.GraphLabel;
import com.tramchester.graph.reference.GraphLabels;
import com.tramchester.graph.reference.TransportRelationshipTypes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.stream.Stream;

public class GraphTransactionInMemory implements MutableGraphTransaction {
    private static final Logger logger = LoggerFactory.getLogger(GraphTransactionInMemory.class);

    private final int id;
    private final TransactionObserver parent;
    private final Graph graph;
    private final boolean immutable;

    public GraphTransactionInMemory(int id, TransactionObserver parent, Graph graph, boolean immutable) {
        this.id = id;
        this.parent = parent;
        this.graph = graph;
        this.immutable = immutable;
        if (immutable) {
            if (!graph.isImmutable()) {
                throw new RuntimeException("Mismatch on immutability");
            }
        }
    }

    @Override
    public GraphTransaction asImmutable() {
        if (immutable) {
            if (logger.isDebugEnabled()) {
                logger.debug("Already immutable");
            }
            return this;
        } else {
            logger.info("Wrap immutable");
            final Graph immutableGraph = new ImmutableTransactionGraph(graph);
            final TransactionObserver observer = new TransactionObserver() {
                @Override
                public void onClose(GraphTransaction graphTransaction) {
                    logger.info("Close transaction " + graphTransaction.getTransactionId());
                    parent.onClose(graphTransaction);
                }

                @Override
                public void onCommit(GraphTransaction graphTransaction) {
                    String message = "Commit for immutable seen " + graphTransaction.getTransactionId();
                    logger.error(message);
                    throw new RuntimeException(message);
                }
            };
            return new GraphTransactionInMemory(id, observer, immutableGraph, true);
        }
    }

    @Override
    public void commit() {
        if (immutable) {
            throw new RuntimeException("Immutable transaction");
        }
        graph.commit(this);
        parent.onCommit(this);
    }

    @Override
    public boolean isImmutable() {
        return immutable;
    }

    @Override
    public void close() {
        //logger.error("TODO close for " + id);
        graph.close(this);
        parent.onClose(this);
    }

    @Override
    public MutableGraphNode createNode(final GraphLabel graphLabel) {
        return createNode(graphLabel.singleton());
    }

    @Override
    public MutableGraphNode createNode(final ImmutableEnumSet<GraphLabel> labels) {
        return graph.createNode(labels);
    }

    @Override
    public MutableGraphNode getNodeByIdMutable(final GraphNodeId nodeId) {
        if (nodeId instanceof NodeIdInMemory nodeIdInMemory) {
            return graph.getNodeMutable(nodeIdInMemory);
        }
        throw new RuntimeException("Not defined for " + nodeId);
    }

    @Override
    public Stream<MutableGraphNode> findNodesMutable(final GraphLabel graphLabel) {
        return graph.findNodesMutable(graphLabel).map(item -> item);
    }

    @Override
    public MutableGraphRelationship createRelationship(final MutableGraphNode begin, final MutableGraphNode end,
                                                       final TransportRelationshipTypes relationshipType) {
        return graph.createRelationship(relationshipType, (GraphNodeInMemory) begin, (GraphNodeInMemory) end);
    }

    @Override
    public GraphLabels updateLabels(final GraphLabels original, final GraphLabel addition) {
        return graph.updateLabels(original, addition);
    }

    void addLabel(final NodeIdInMemory id, final GraphLabel label) {
        // update labels to nodes mapping
        graph.addLabel(id, label);
    }

    @Override
    public int getTransactionId() {
        return id;
    }

    @Override
    public Stream<GraphNode> findNodes(final GraphLabel graphLabel) {
        return graph.findNodesImmutable(graphLabel);
    }


    @Override
    public Stream<GraphNode> allNodes() {
        return graph.allNodes();
    }

    @Override
    public Stream<GraphRelationship> findRelationships(final TransportRelationshipTypes type) {
        return graph.findRelationships(type);
    }

    @Override
    public Stream<GraphRelationship> findRelationships(final ImmutableEnumSet<TransportRelationshipTypes> types) {
        return graph.findRelationships(types);
    }

    @Override
    public long numberOf(final TransportRelationshipTypes relationshipType) {
        return graph.getNumberOf(relationshipType);
    }

    @Override
    public GraphNode getNodeById(final GraphNodeId nodeId) {
        if (nodeId instanceof NodeIdInMemory nodeIdInMemory) {
            return graph.getNodeImmutable(nodeIdInMemory);
        }
        throw new RuntimeException("Not defined for " + nodeId);
    }

    @Override
    public boolean hasAnyMatching(final GraphLabel label, final GraphPropertyKey key, final String value) {
        return graph.findNodesImmutable(label, key, value).findAny().isPresent();
    }

    @Override
    public boolean hasAnyMatching(GraphLabel label, GraphPropertyKey key, IdFor<? extends CoreDomain> id) {
        return graph.findNodesImmutable(label, key, id).findAny().isPresent();
    }

    @Override
    public boolean hasAnyMatching(GraphLabel graphLabel) {
        return graph.findNodesImmutable(graphLabel).findAny().isPresent();
    }

    @Override
    public <ITEM extends GraphProperty & HasGraphLabel & HasId<TYPE>, TYPE extends CoreDomain> GraphNode findNode(final ITEM item) {
        final List<GraphNode> found = graph.
                findNodesImmutable(item.getNodeLabel(), item.getProp(), item.getId()).toList();
        if (found.isEmpty()) {
            logger.info("Did not match " + item);
            return null;
        }
        if (found.size()==1) {
            return found.getFirst();
        }
        final String message = "Unexpected number found " + found.size() + " while seraching for " + item;
        logger.error(message);
        throw new GraphException(message);
    }

    @Override
    public <ITEM extends GraphProperty & HasGraphLabel & HasId<TYPE>, TYPE extends CoreDomain> MutableGraphNode findNodeMutable(ITEM item) {
        final GraphLabel label = item.getNodeLabel();
        final GraphPropertyKey propertyKey = item.getProp();
        final IdFor<TYPE> itemId = item.getId(); //.getGraphId();
        final List<GraphNodeInMemory> found = graph.findNodesMutable(label).
                filter(node -> node.hasProperty(propertyKey)).
                filter(node -> node.getProperty(propertyKey).equals(itemId)).
                toList();
        if (found.isEmpty()) {
            logger.info("Did not find " + label + " " + propertyKey + " " + itemId);
            return null;
        }
        if (found.size()==1) {
            return found.getFirst();
        }
        final String message = "Unexpected number found " + found.size() + " searching for " + item;
        logger.error(message);
        throw new GraphException(message);
    }

    @Override
    public GraphRelationship getRelationshipById(final GraphRelationshipId graphRelationshipId) {
        if (graphRelationshipId instanceof RelationshipIdInMemory relationshipIdInMemory) {
            return graph.getRelationship(relationshipIdInMemory);
        }
        return null;
        //throw new RuntimeException("Not defined for " + graphRelationshipId);
    }

    Stream<GraphRelationship> findRelationships(final NodeIdInMemory id, final GraphDirection direction) {
        return graph.findRelationshipsImmutableFor(id, direction);
    }

    MutableGraphRelationship getRelationshipMutable(final NodeIdInMemory id, final GraphDirection direction,
                                                    final ImmutableEnumSet<TransportRelationshipTypes> transportRelationshipTypes, final GraphNode end) {

        final List<MutableGraphRelationship> results = graph.findRelationshipsMutableFor(id, direction, transportRelationshipTypes).
                filter(rel -> rel.getEndId().equals(end.getId())).
                <MutableGraphRelationship>map(item -> item).
                toList();

        if (results.size()==1) {
            return results.getFirst();
        } else {
            final String msg = "Wrong number of relationships between " + id + " and " + end.getId() + " direction " + direction +
                    " type " + transportRelationshipTypes + " Size:" + results.size() + " ["+ results +"]";
            throw new RuntimeException(msg);
        }
    }

    public GraphRelationship getSingleRelationshipImmutable(NodeIdInMemory id, GraphDirection direction, TransportRelationshipTypes transportRelationshipTypes) {
        final List<GraphRelationship> result = graph.findRelationshipsImmutableFor(id, direction, transportRelationshipTypes.singleton()).toList();
        if (result.size()==1) {
            return result.getFirst();
        }
        String msg = "Wrong number of relationships " + result.size();
        logger.error(msg);
        throw new GraphException(msg);
    }

    GraphRelationshipInMemory getSingleRelationshipMutable(final NodeIdInMemory id, final GraphDirection direction,
                                                    final TransportRelationshipTypes transportRelationshipType) {

        return graph.getSingleRelationshipMutable(id, direction, transportRelationshipType);
    }

    Stream<GraphRelationship> getRelationshipImmutable(final NodeIdInMemory id, final GraphDirection direction,
                                                             final ImmutableEnumSet<TransportRelationshipTypes> relationshipTypes) {
        return graph.findRelationshipsImmutableFor(id, direction, relationshipTypes);
    }

    boolean hasRelationship(final NodeIdInMemory id, final GraphDirection direction, final TransportRelationshipTypes transportRelationshipType) {
        final Stream<GraphRelationship> relationships = graph.findRelationshipsImmutableFor(id, direction, transportRelationshipType.singleton());
        return relationships.findAny().isPresent();
    }

    void delete(final RelationshipIdInMemory id) {
        graph.delete(id);
    }

    void delete(final NodeIdInMemory id) {
        graph.delete(id);
    }

    @Override
    public String toString() {
        return "GraphTransactionInMemory{" +
                "id=" + id +
                ", immutable=" + immutable +
                '}';
    }

}
