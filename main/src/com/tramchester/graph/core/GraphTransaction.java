package com.tramchester.graph.core;

import com.tramchester.domain.CoreDomain;
import com.tramchester.domain.GraphProperty;
import com.tramchester.domain.HasGraphLabel;
import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.id.HasId;
import com.tramchester.domain.id.IdFor;
import com.tramchester.graph.GraphPropertyKey;
import com.tramchester.graph.reference.GraphLabel;
import com.tramchester.graph.reference.TransportRelationshipTypes;

import java.util.stream.Stream;

public interface GraphTransaction extends AutoCloseable {

    boolean isImmutable();

    void close();

    int getTransactionId();

    Stream<GraphNode> findNodes(GraphLabel graphLabel);

    Stream<GraphRelationship> findRelationships(TransportRelationshipTypes type);
    Stream<GraphRelationship> findRelationships(ImmutableEnumSet<TransportRelationshipTypes> types);

    GraphNode getNodeById(GraphNodeId nodeId);

    boolean hasAnyMatching(GraphLabel label, GraphPropertyKey key, String value);

    boolean hasAnyMatching(GraphLabel label, GraphPropertyKey key, IdFor<? extends CoreDomain> value);

    boolean hasAnyMatching(GraphLabel graphLabel);

    <ITEM extends GraphProperty & HasGraphLabel & HasId<TYPE>, TYPE extends CoreDomain> GraphNode findNode(ITEM item);

    GraphRelationship getRelationshipById(GraphRelationshipId graphRelationshipId);

    long numberOf(TransportRelationshipTypes relationshipType);

    GraphTransaction asImmutable();

    Stream<GraphNode> allNodes();

}
