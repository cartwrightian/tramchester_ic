package com.tramchester.graph.core;

public record NodeIdPair(GraphNodeId first, GraphNodeId second) {
    public static NodeIdPair of(final GraphNodeId begin, final GraphNodeId end) {
        return new NodeIdPair(begin, end);
    }
}
