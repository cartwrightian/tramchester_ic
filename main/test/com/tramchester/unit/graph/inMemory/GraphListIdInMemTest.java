package com.tramchester.unit.graph.inMemory;

import com.tramchester.graph.core.GraphId;
import com.tramchester.graph.core.inMemory.GraphIdListInMem;
import com.tramchester.graph.core.inMemory.InternalGraphId;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class GraphListIdInMemTest {

    @Test
    void shouldHaveListEquality() {
        GraphIdListInMem listA = new GraphIdListInMem();
        listA.add(of(1));
        listA.add(of(2));

        GraphIdListInMem listB = new GraphIdListInMem();
        listB.add(of(1));
        listB.add(of(2));

        assertTrue(listA.equals(listB));
        assertTrue(listB.equals(listA));

        listA.add(of(3));

        assertFalse(listA.equals(listB));
        assertFalse(listB.equals(listA));
    }

    @Test
    void shouldHaveCopyCons() {
        GraphIdListInMem listA = new GraphIdListInMem();
        listA.add(of(1));
        listA.add(of(2));

        GraphIdListInMem listB = new GraphIdListInMem(listA);
        assertTrue(listA.equals(listB));

        listA.add(of(3));
        assertFalse(listA.equals(listB));

        GraphIdListInMem listC = new GraphIdListInMem(listA);
        assertTrue(listA.equals(listC));

        listC.add(of(3));
        assertFalse(listA.equals(listC));
    }

    @Disabled("perf test only")
    @Test
    void shouldTestPerformance() {
        GraphIdListInMem listA = new GraphIdListInMem();

        for (int i = 0; i < 100000; i++) {
            listA.add(of(i));
        }

        GraphIdListInMem listB = new GraphIdListInMem(listA);

        for (int i = 0; i < 100000; i++) {
            assertEquals(listA, listB);
        }
    }

    private static GraphId of(int a) {
        return new TestId(a);
    }

    private static class TestId extends InternalGraphId implements GraphId {

        private final int theInt;

        private TestId(int theInt) {
            this.theInt = theInt;
        }

        @Override
        protected int getInternalId() {
            return theInt;
        }
    }
}
