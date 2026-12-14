package com.tramchester.unit.graph.inMemory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tramchester.domain.Route;
import com.tramchester.domain.Service;
import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.dates.DateRange;
import com.tramchester.domain.dates.DateTimeRange;
import com.tramchester.domain.dates.TramDate;
import com.tramchester.domain.id.*;
import com.tramchester.domain.input.Trip;
import com.tramchester.domain.places.NPTGLocality;
import com.tramchester.domain.places.RouteStation;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.presentation.LatLong;
import com.tramchester.domain.time.TimeRange;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.domain.time.TramTime;
import com.tramchester.graph.core.inMemory.GraphNodeInMemory;
import com.tramchester.graph.core.inMemory.GraphRelationshipInMemory;
import com.tramchester.graph.core.inMemory.NodeIdInMemory;
import com.tramchester.graph.core.inMemory.RelationshipIdInMemory;
import com.tramchester.graph.reference.GraphLabels;
import com.tramchester.graph.reference.GraphLabelsFactory;
import com.tramchester.graph.reference.TransportRelationshipTypes;
import com.tramchester.testSupport.TestEnv;
import com.tramchester.testSupport.reference.KnownLocations;
import com.tramchester.testSupport.reference.KnownTramRoute;
import com.tramchester.testSupport.reference.TramStations;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static com.tramchester.domain.reference.TransportMode.Bus;
import static com.tramchester.domain.reference.TransportMode.Tram;
import static com.tramchester.graph.reference.GraphLabel.INTERCHANGE;
import static com.tramchester.graph.reference.GraphLabel.STATION;
import static com.tramchester.testSupport.reference.TramStations.Bury;
import static org.junit.jupiter.api.Assertions.*;


public class
GraphSerializationTest {
    private ObjectMapper mapper;
    private final TramDate when = TestEnv.testDay();

    @BeforeEach
    void beforeEachTestRuns() {
        GraphLabelsFactory graphLabelsFactory = new GraphLabelsFactory();
        mapper = graphLabelsFactory.getConfiguredJsonMapper(); //GraphPersistence.createMapper(graphLabelsFactory);
    }

    @Disabled("old format, re-instate with new sample text")
    @Test
    void deserializeFromSample() throws JsonProcessingException {
        String text = """
                {"relationshipType":"TO_SERVICE","relationshipId":{"id":18547},"startId":{"id":351},"endId":{"id":17703},
                "properties":[{"key":"cost","value":{"duration":0.0}},{"key":"route_id","value":"Blue>>2119"},
                {"key":"trip_id_list","value":{"idSet":{"ids":["13707_1054","13707_1066","13707_1156","13707_1069","13707_1048","13707_1147",
                "13707_605","13707_1080","13707_602","13707_624","13707_1071","13707_1060","13707_611","13707_1063","13707_1042",
                "13707_1075","13707_1152","13707_608","13707_618"]} }} ] }
                """;

        GraphRelationshipInMemory result = mapper.readValue(text, GraphRelationshipInMemory.class);

        assertEquals(Route.createBasicRouteId("Blue>>2119"),result.getRouteId());
        assertEquals(TramDuration.ZERO, result.getCost());
        assertEquals(new RelationshipIdInMemory(18547), result.getId());
        assertEquals(new NodeIdInMemory(351), result.getStartId());
        assertEquals(new NodeIdInMemory(17703), result.getEndId());

        assertFalse(result.getTripIds().isEmpty());
    }

    @Test
    void shouldRoundTripGraphNode()  {
        NodeIdInMemory id = new NodeIdInMemory(678);
        LatLong latLong = KnownLocations.nearBury.latLong();
        IdFor<Station> towardsStationId = TramStations.Altrincham.getId();
        Station station = Bury.fake();
        IdFor<NPTGLocality> localityId = NPTGLocality.createId("locality");

        GraphLabels labels = GraphLabels.forTesting(ImmutableEnumSet.of(STATION, INTERCHANGE));
        GraphNodeInMemory graphNodeInMemory = new GraphNodeInMemory(id, labels, false);

        TramTime tramTime = TramTime.of(11, 42);
        graphNodeInMemory.setTime(tramTime);
        graphNodeInMemory.setLatLong(latLong);
        graphNodeInMemory.set(station);
        graphNodeInMemory.set(TestEnv.getTramTestRoute());
        graphNodeInMemory.setTransportMode(Tram);
        graphNodeInMemory.setAreaId(localityId);
        graphNodeInMemory.setTowards(towardsStationId);

        String text = null;
        try {
            text = mapper.writeValueAsString(graphNodeInMemory);
        } catch (JsonProcessingException e) {
            fail("failed to serialise " + graphNodeInMemory.getProperties(), e);
        }

        GraphNodeInMemory result = null;
        try {
            result = mapper.readValue(text, GraphNodeInMemory.class);
        } catch (JsonProcessingException e) {
                fail("Unable to deserialize " + text,e);
        }

        assertEquals(graphNodeInMemory, result);

        try {
            assertEquals(labels, graphNodeInMemory.getLabels());
            assertEquals(tramTime, result.getTime());
            assertEquals(station.getId(), result.getStationId());
            assertEquals(latLong, result.getLatLong());
            assertEquals(TestEnv.getTramTestRoute().getId(), result.getRouteId());
            assertEquals(Tram, result.getTransportMode());
            assertEquals(localityId, result.getAreaId());
            //assertEquals(towardsStationId, result.getTowardsStationId());
        }
        catch(ClassCastException e) {
            fail("Unable to fetch property from " + text, e);
        }
    }

    @Test
    void shouldRoundTripGraphRelationship()  {
        GraphRelationshipInMemory relationship = createRelationship(TransportRelationshipTypes.BOARD);

        IdFor<Trip> tripA = Trip.createId("tripA");
        IdFor<Trip> tripB = Trip.createId("tripB");

        TramDuration cost = TramDuration.ofSeconds(65L);
        IdFor<Route> routeId = KnownTramRoute.getBlue(when).getId();
        IdFor<RouteStation> routeStationId = RouteStationId.createId(routeId, Bury.getId());
        TramTime tramTime = TramTime.of(11, 42);

        relationship.setTime(tramTime);
        relationship.set(TestEnv.getTramTestRoute());
        relationship.setHour(17);
        relationship.setStopSeqNum(42);
        relationship.setCost(cost);
        relationship.setRouteStationId(routeStationId);
        relationship.addTripId(tripA);
        relationship.addTripId(tripB);
        relationship.addTransportMode(Bus);
        relationship.addTransportMode(Tram);

        String text = serializeToString(relationship);

        GraphRelationshipInMemory result = deserializeFromString(text, GraphRelationshipInMemory.class);

        assertEquals(relationship, result);

        try {
            assertEquals(tramTime, result.getTime());
            assertEquals(TestEnv.getTramTestRoute().getId(), result.getRouteId());
            assertEquals(17, result.getHour());
            assertEquals(42, result.getStopSeqNumber());
            assertEquals(cost, result.getCost());
            assertEquals(routeStationId, result.getRouteStationId());
            ImmutableIdSet<Trip> trips = result.getTripIds();
            assertEquals(2, trips.size());
            assertTrue(trips.contains(tripA));
            assertTrue(trips.contains(tripB));
            assertEquals(ImmutableEnumSet.of(Bus,Tram), result.getTransportModes());

        }
        catch(ClassCastException e) {
            fail("Unable to fetch property from " + text, e);
        }

    }

    @Test
    void shouldRoundTripDiversionRelationship() {
        GraphRelationshipInMemory relationship = createRelationship(TransportRelationshipTypes.DIVERSION);

        TramDuration cost = TramDuration.ofMinutes(15);
        relationship.setCost(cost);

        DateRange dateRange = DateRange.of(TestEnv.testDay(), TestEnv.testDay().plusDays(3));
        TimeRange timeRange = TimeRange.of(TramTime.of(7,55), TramTime.of(22,45));

        DateTimeRange dateTimeRange = DateTimeRange.of(dateRange, timeRange);

        relationship.setDateTimeRange(dateTimeRange);

        String text = serializeToString(relationship);

        GraphRelationshipInMemory result = deserializeFromString(text, GraphRelationshipInMemory.class);

        assertEquals(relationship, result);

        try {
            assertEquals(cost, result.getCost());
            assertEquals(dateTimeRange, relationship.getDateTimeRange());
        }
        catch(ClassCastException e) {
            fail("Unable to fetch property from " + text, e);
        }

    }

    @Test
    void shouldRoundTripTripIdSet() {

        TripIdSet idSet = TripIdSet.deserialize(Arrays.asList("tripA","tripB"));

        String text = serializeToString(idSet);

        TripIdSet result = deserializeFromString(text, TripIdSet.class);

        assertEquals(2, result.size());
        assertTrue(result.contains(Trip.createId("tripA")));
        assertTrue(result.contains(Trip.createId("tripB")));

    }

    @Test
    void shouldRoundTripServiceIds() {
        ImmutableIdSet<Service> idSet = IdSet.from(Arrays.asList(Service.createId("svcA"), Service.createId("svcB")));

        GraphRelationshipInMemory relationship = createRelationship(TransportRelationshipTypes.LINKED);

        relationship.addServiceIds(idSet);

        String text = serializeToString(relationship);

        GraphRelationshipInMemory result = deserializeFromString(text, GraphRelationshipInMemory.class);

        assertEquals(relationship, result);

        assertEquals(idSet, relationship.getServiceIds());

    }

    @Test
    void shouldRoundTripGraphRelationshipIdSet()  {
        GraphRelationshipInMemory relationship = createRelationship(TransportRelationshipTypes.BOARD);

        IdFor<Trip> tripA = Trip.createId("tripA");
        IdFor<Trip> tripB = Trip.createId("tripB");

        relationship.addTripId(tripA);
        relationship.addTripId(tripB);

        String text = serializeToString(relationship);

        GraphRelationshipInMemory result = deserializeFromString(text, GraphRelationshipInMemory.class);

        assertEquals(relationship, result);

        try {
            ImmutableIdSet<Trip> trips = result.getTripIds();
            assertEquals(2, trips.size());
            assertTrue(trips.contains(tripA));
            assertTrue(trips.contains(tripB));
        }
        catch(ClassCastException e) {
            fail("Unable to fetch property from " + text, e);
        }
    }

    @Test
    void shouldRoundTripGraphRelationshipEnumSet()  {
        GraphRelationshipInMemory relationship = createRelationship(TransportRelationshipTypes.BOARD);

        relationship.addTransportMode(Bus);
        relationship.addTransportMode(Tram);

        String text = serializeToString(relationship);

        GraphRelationshipInMemory result = deserializeFromString(text, GraphRelationshipInMemory.class);

        assertEquals(relationship, result);

        try {
            assertEquals(ImmutableEnumSet.of(Bus,Tram), result.getTransportModes());
        }
        catch(ClassCastException e) {
            fail("Unable to fetch property from " + text, e);
        }

    }

    @Test
    void shouldRoundTripGraphRelationshipTime() {
        GraphRelationshipInMemory relationship = createRelationship(TransportRelationshipTypes.BOARD);

        TramTime tramTime = TramTime.of(11, 42);
        relationship.setTime(tramTime);

        String text = serializeToString(relationship);

        GraphRelationshipInMemory result = deserializeFromString(text, GraphRelationshipInMemory.class);

        assertEquals(relationship, result);

        try {
            assertEquals(tramTime, result.getTime());
        } catch (ClassCastException e) {
            fail("Unable to fetch property from " + text, e);
        }
    }

    @Test
    void shouldRoundTripGraphRelationshipTimeNextDay() {
        GraphRelationshipInMemory relationship = createRelationship(TransportRelationshipTypes.BOARD);

        TramTime tramTime = TramTime.nextDay(11, 42);
        relationship.setTime(tramTime);

        String text = serializeToString(relationship);

        GraphRelationshipInMemory result = deserializeFromString(text, GraphRelationshipInMemory.class);

        assertEquals(relationship, result);

        try {
            assertEquals(tramTime, result.getTime());
        } catch (ClassCastException e) {
            fail("Unable to fetch property from " + text, e);
        }
    }

    private String serializeToString(Object object) {
        try {
            return mapper.writeValueAsString(object);
        } catch (JsonProcessingException e) {
            fail("failed to serialise", e);
            return null;
        }
    }

    private <T> T deserializeFromString(final String text, Class<T> theClass) {
        try {
            return mapper.readValue(text, theClass);
        } catch (JsonProcessingException e) {
            fail("Unable to deserialize " + text + " as " + theClass ,e);
            return null;
        }
    }

    private static @NotNull GraphRelationshipInMemory createRelationship(TransportRelationshipTypes relationshipType) {
        NodeIdInMemory idA = new NodeIdInMemory(678);
        NodeIdInMemory idB = new NodeIdInMemory(679);
        RelationshipIdInMemory id = new RelationshipIdInMemory(42);
        return new GraphRelationshipInMemory(relationshipType, id,
               idA, idB, false);
    }

}
