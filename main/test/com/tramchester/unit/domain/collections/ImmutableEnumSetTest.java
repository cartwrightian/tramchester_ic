package com.tramchester.unit.domain.collections;

import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.reference.TransportMode;
import com.tramchester.graph.reference.GraphLabel;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.tramchester.domain.reference.TransportMode.*;
import static org.junit.jupiter.api.Assertions.*;

public class ImmutableEnumSetTest {

    @Test
    void shouldCreateWithOneItem() {
        ImmutableEnumSet<TransportMode> set = ImmutableEnumSet.of(Tram);

        ImmutableEnumSet<TransportMode> otherA = ImmutableEnumSet.of(Tram);
        assertEquals(set, otherA);

        ImmutableEnumSet<TransportMode> otherB = ImmutableEnumSet.of(Bus);
        assertNotEquals(set, otherB);

        assertEquals(1, set.size());
        assertFalse(set.isEmpty());
        assertTrue(set.contains(Tram));
        assertFalse(set.contains(Bus));

        assertTrue(set.containsAll(List.of(Tram)));
        assertFalse(set.containsAll(List.of(Bus)));
        assertFalse(set.containsAll(List.of(Tram, Bus)));

        assertTrue(set.anyIntersectionWith(ImmutableEnumSet.of(Tram)));
        assertTrue(set.anyIntersectionWith(ImmutableEnumSet.of(Bus,Tram)));
        assertFalse(set.anyIntersectionWith(ImmutableEnumSet.of(Bus,Ferry)));

        Set<TransportMode> resultA = set.intersectionWith(ImmutableEnumSet.of(Bus, Ferry));
        assertTrue(resultA.isEmpty());

        Set<TransportMode> resultB = set.intersectionWith(ImmutableEnumSet.of(Bus, Tram));
        assertEquals(1, resultB.size());
        assertTrue(resultB.contains(Tram));

        ImmutableEnumSet<GraphLabel> conversionResult = set.convertTo(GraphLabel.class, GraphLabel::forMode);
        assertEquals(1, conversionResult.size());
        assertTrue(conversionResult.contains(GraphLabel.TRAM));

        ImmutableEnumSet<TransportMode> withoutA = set.without(EnumSet.of(Ferry, Bus));
        assertEquals(set, withoutA);

        ImmutableEnumSet<TransportMode> withoutB = set.without(EnumSet.of(Ferry, Tram));
        assertTrue(withoutB.isEmpty());

        EnumSet<TransportMode> resultAdd = EnumSet.of(Bus);
        set.addAllTo(resultAdd);
        assertEquals(2, resultAdd.size());
        assertTrue(resultAdd.contains(Bus));
        assertTrue(resultAdd.contains(Tram));
        assertTrue(resultAdd.containsAll(List.of(Tram, Bus)));

    }

    @Test
    void shouldHandleTransitionOneToManyAndVisaVersa() {
        ImmutableEnumSet<TransportMode> set = ImmutableEnumSet.of(Tram);

        EnumSet<TransportMode> enumSet = ImmutableEnumSet.createEnumSet(set);
        assertEquals(1, enumSet.size());
        assertTrue(enumSet.contains(Tram));

        ImmutableEnumSet<TransportMode> mergeSame = set.with(set);// ImmutableEnumSet.join(set, set);
        assertEquals(1, mergeSame.size());

        ImmutableEnumSet<TransportMode> mergeDiff = set.with(ImmutableEnumSet.of(Bus, Ferry));
        assertEquals(3, mergeDiff.size());

        ImmutableEnumSet<TransportMode> largerSet = ImmutableEnumSet.of(Tram, Ferry, Bus);

        ImmutableEnumSet<TransportMode> removedResult = largerSet.without(EnumSet.of(Tram, Ferry));
        assertEquals(1, removedResult.size());
        assertTrue(removedResult.contains(Bus));
    }

    @Test
    void shouldHaveWithoutOneItem() {
        ImmutableEnumSet<TransportMode> set = ImmutableEnumSet.of(Tram, Walk, RailReplacementBus);

        ImmutableEnumSet<TransportMode> noChange = set.without(Bus);
        assertEquals(set, noChange);

        ImmutableEnumSet<TransportMode> resultA = set.without(Tram);
        assertEquals(2, resultA.size());
        assertEquals(ImmutableEnumSet.of(Walk, RailReplacementBus), resultA);

        ImmutableEnumSet<TransportMode> resultB = resultA.without(Walk);
        assertEquals(1, resultB.size());
        assertEquals(ImmutableEnumSet.of(RailReplacementBus), resultB);

        ImmutableEnumSet<TransportMode> resultC = resultB.without(RailReplacementBus);
        assertTrue(resultC.isEmpty());
        assertEquals(ImmutableEnumSet.noneOf(TransportMode.class), resultC);

        ImmutableEnumSet<TransportMode> resultD = ImmutableEnumSet.noneOf(TransportMode.class).without(Bus);
        assertEquals(ImmutableEnumSet.noneOf(TransportMode.class), resultD);
    }

    @Test
    void shouldHandleEmptySetAfterWithout() {
        ImmutableEnumSet<TransportMode> initial = ImmutableEnumSet.of(Tram, Train);
        ImmutableEnumSet<TransportMode> remove = ImmutableEnumSet.of(Tram, Train, TramReplacementBus, RailReplacementBus);

        final ImmutableEnumSet<TransportMode> left = initial.without(remove);
        assertTrue(left.isEmpty());
    }

    @Test
    void shouldHandleEmptySetAfterWithoutSingleton() {
        ImmutableEnumSet<TransportMode> initial = ImmutableEnumSet.of(Tram);

        final ImmutableEnumSet<TransportMode> left = initial.without(Tram);
        assertTrue(left.isEmpty());
    }

    @Test
    void shouldCreateWithOneManyItem() {
        ImmutableEnumSet<TransportMode> set = ImmutableEnumSet.of(Tram, Walk, RailReplacementBus);

        ImmutableEnumSet<TransportMode> otherA = ImmutableEnumSet.of(Tram, Walk, RailReplacementBus);
        assertEquals(set, otherA);

        ImmutableEnumSet<TransportMode> otherB = ImmutableEnumSet.of(Bus, Ferry);
        assertNotEquals(set, otherB);

        assertEquals(3, set.size());
        assertFalse(set.isEmpty());
        assertTrue(set.contains(Tram));
        assertTrue(set.contains(Walk));
        assertTrue(set.contains(RailReplacementBus));

        assertTrue(set.containsAll(List.of(Tram)));
        assertTrue(set.containsAll(List.of(Tram, Walk)));
        assertTrue(set.containsAll(List.of(Tram, Walk, RailReplacementBus)));

        assertFalse(set.contains(Bus));

        assertTrue(set.anyIntersectionWith(ImmutableEnumSet.of(Tram)));
        assertTrue(set.anyIntersectionWith(ImmutableEnumSet.of(Bus,Tram)));
        assertFalse(set.anyIntersectionWith(ImmutableEnumSet.of(Bus,Ferry)));

        Set<TransportMode> resultA = set.intersectionWith(ImmutableEnumSet.of(Bus, Ferry));
        assertTrue(resultA.isEmpty());

        Set<TransportMode> resultB = set.intersectionWith(ImmutableEnumSet.of(Bus, Tram));
        assertEquals(1, resultB.size());
        assertTrue(resultB.contains(Tram));

        ImmutableEnumSet<GraphLabel> conversionResult = set.convertTo(GraphLabel.class, GraphLabel::forMode);
        assertEquals(3, conversionResult.size());
        assertTrue(conversionResult.contains(GraphLabel.TRAM));

        ImmutableEnumSet<TransportMode> withoutA = set.without(EnumSet.of(Ferry, Bus));
        assertEquals(set, withoutA);

        ImmutableEnumSet<TransportMode> withoutB = set.without(EnumSet.of(Ferry, Tram));
        assertEquals(2, withoutB.size());
        assertFalse(withoutB.contains(Tram));

        ImmutableEnumSet<TransportMode> withoutC = set.without(EnumSet.of(Walk, Tram));
        assertEquals(1, withoutC.size());
        assertTrue(withoutB.contains(RailReplacementBus));

        EnumSet<TransportMode> resultAdd = EnumSet.of(Bus);
        set.addAllTo(resultAdd);
        assertEquals(4, resultAdd.size());
        assertTrue(resultAdd.contains(Bus));
        assertTrue(resultAdd.contains(Tram));
        assertTrue(resultAdd.contains(Walk));
        assertTrue(resultAdd.contains(RailReplacementBus));

    }

    @Test
    void shouldCollect() {
        Set<TransportMode> modes = EnumSet.of(Tram, Train, Bus, Ferry, RailReplacementBus);

        ImmutableEnumSet<TransportMode> collected = modes.stream().collect(ImmutableEnumSet.collect(TransportMode.class));

        assertEquals(ImmutableEnumSet.copyOf(modes), collected);

        assertEquals(ImmutableEnumSet.noneOf(TransportMode.class),
                new HashSet<TransportMode>().stream().collect(ImmutableEnumSet.collect(TransportMode.class)));
    }

    @Disabled("performance testing")
    @Test
    void shouldTestPerformanceOfAnyIntersection() {
        ImmutableEnumSet<TransportMode> many = ImmutableEnumSet.of(Walk, Train, Ferry);
        EnumSet<TransportMode> noOverlap = EnumSet.of(RailReplacementBus, Tram, Subway);
        EnumSet<TransportMode> overlap = EnumSet.of(RailReplacementBus, Tram, Walk);

        for (int i = 0; i < 1000000000; i++) {
            assertFalse(many.anyIntersectionWith(noOverlap));
            assertTrue(many.anyIntersectionWith(overlap));
        }
    }

    @Test
    void shouldTestIntersectionAcrossMultipleSizes() {
        ImmutableEnumSet<TransportMode> none = ImmutableEnumSet.noneOf(TransportMode.class);
        ImmutableEnumSet<TransportMode> one = ImmutableEnumSet.of(Walk);
        ImmutableEnumSet<TransportMode> many = ImmutableEnumSet.of(Walk, Train, Ferry);

        Set<TransportMode> resultA = none.intersectionWith(one);
        assertTrue(resultA.isEmpty());

        Set<TransportMode> resultB = one.intersectionWith(many);
        assertEquals(1, resultB.size());
        assertTrue(resultB.contains(Walk));

        Set<TransportMode> resultC = one.intersectionWith(many);
        assertEquals(1, resultC.size());
        assertTrue(resultC.contains(Walk));

        Set<TransportMode> resultD = one.intersectionWith(one);
        assertEquals(1, resultD.size());
        assertTrue(resultD.contains(Walk));

    }

    @Test
    void shouldHaveWith() {
        ImmutableEnumSet<TransportMode> none = ImmutableEnumSet.noneOf(TransportMode.class);
        ImmutableEnumSet<TransportMode> one = ImmutableEnumSet.of(Walk);
        ImmutableEnumSet<TransportMode> many = ImmutableEnumSet.of(Walk, Train, Ferry);

        assertEquals(one, none.with(one));
        assertEquals(one, none.with(Walk.singleton()));
        assertEquals(many, none.with(many));

        assertEquals(ImmutableEnumSet.of(Walk, Bus), one.with(Bus));
        assertEquals(many, one.with(ImmutableEnumSet.of(Train, Ferry)));

        assertEquals(ImmutableEnumSet.of(Walk, Train, Ferry, Bus), many.with(Bus));

        assertEquals(ImmutableEnumSet.of(Walk, Train, Ferry, Bus), many.with(ImmutableEnumSet.of(Walk, Train, Ferry, Bus)));
    }

}
