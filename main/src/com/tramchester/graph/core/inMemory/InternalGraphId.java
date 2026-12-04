package com.tramchester.graph.core.inMemory;

import com.fasterxml.jackson.annotation.JsonIgnore;

public abstract class InternalGraphId {
    @JsonIgnore
    protected abstract int getInternalId();
}
