package com.tramchester.graph.core.inMemory;

import com.tramchester.graph.core.GraphId;
import com.tramchester.graph.core.GraphIdList;
import org.eclipse.collections.impl.list.mutable.primitive.IntArrayList;

import java.util.Objects;

public class GraphIdListInMem implements GraphIdList {
    private final IntArrayList ids;
    private int hash;

    public GraphIdListInMem() {
        ids = new IntArrayReversedEquals();
        hash = 1;
    }

    //copy cons
    public GraphIdListInMem(final GraphIdListInMem other) {
        ids = new IntArrayReversedEquals(other.ids);
        hash = other.hash;
    }

    @Override
    public void add(final GraphId id) {
        final InternalGraphId internalGraphId = (InternalGraphId) id;
        final int actualId = internalGraphId.getInternalId();
        synchronized (ids) {
            ids.add(actualId);
            hash = 31 * hash + actualId;
        }
    }

    @Override
    public boolean equals(Object object) {
        if (object == null || getClass() != object.getClass()) return false;
        GraphIdListInMem that = (GraphIdListInMem) object;
        if (ids.size()==that.ids.size()) {
            return Objects.equals(ids, that.ids);
        }
        return false;
    }

    @Override
    public int hashCode() {
        return hash;
    }

    // does make a difference, but unless doing the Contains() check on the search queue doesn't massively impact overall performance
    private static class IntArrayReversedEquals extends IntArrayList {

        public IntArrayReversedEquals(final int[] array) {
            super(array);
        }

        public IntArrayReversedEquals() {
        }

        private IntArrayReversedEquals(final IntArrayList original) {
            this(original.toArray());
        }

    }
}
