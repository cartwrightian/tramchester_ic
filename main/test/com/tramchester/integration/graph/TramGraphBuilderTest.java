package com.tramchester.integration.graph;

import com.tramchester.ComponentContainer;
import com.tramchester.ComponentsBuilder;
import com.tramchester.domain.*;
import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.dates.TramDate;
import com.tramchester.domain.id.*;
import com.tramchester.domain.input.StopCall;
import com.tramchester.domain.input.StopCalls;
import com.tramchester.domain.input.Trip;
import com.tramchester.domain.places.InterchangeStation;
import com.tramchester.domain.places.RouteStation;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.reference.TFGMRouteNames;
import com.tramchester.domain.time.TimeRange;
import com.tramchester.domain.time.TimeRangePartial;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.domain.time.TramTime;
import com.tramchester.graph.GraphPropertyKey;
import com.tramchester.graph.core.*;
import com.tramchester.graph.graphbuild.StagedTransportGraphBuilder;
import com.tramchester.graph.reference.GraphLabel;
import com.tramchester.graph.reference.TransportRelationshipTypes;
import com.tramchester.integration.testSupport.tram.IntegrationTramTestConfig;
import com.tramchester.mappers.Geography;
import com.tramchester.repository.*;
import com.tramchester.testSupport.GraphHelper;
import com.tramchester.testSupport.TestEnv;
import com.tramchester.testSupport.TramRouteHelper;
import com.tramchester.testSupport.reference.TramStations;
import com.tramchester.testSupport.testTags.AltrinchamLineTests;
import com.tramchester.testSupport.testTags.DataUpdateTest;
import org.jetbrains.annotations.NotNull;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.*;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.tramchester.domain.reference.TFGMRouteNames.*;
import static com.tramchester.domain.reference.TransportMode.TramsOnly;
import static com.tramchester.graph.core.GraphDirection.Incoming;
import static com.tramchester.graph.core.GraphDirection.Outgoing;
import static com.tramchester.graph.reference.TransportRelationshipTypes.*;
import static com.tramchester.testSupport.TransportDataFilter.getTripsFor;
import static com.tramchester.testSupport.reference.TramStations.*;
import static org.junit.jupiter.api.Assertions.*;

@DataUpdateTest
class TramGraphBuilderTest {
    private static ComponentContainer componentContainer;

    private TransportData transportData;
    private GraphTransaction txn;
    private StationRepository stationRepository;
    private ServiceRepository serviceRepository;

    private TramRouteHelper tramRouteHelper;
    private TramDate when;
    private ImmutableEnumSet<TransportRelationshipTypes> transportRelationshipTypes;
    private StationAvailabilityRepository stationAvailabilityRepository;

    @BeforeAll
    static void onceBeforeAnyTestsRun() {
        IntegrationTramTestConfig testConfig = new IntegrationTramTestConfig();
        componentContainer = new ComponentsBuilder().create(testConfig, TestEnv.NoopRegisterMetrics());
        componentContainer.initialise();
    }

    @BeforeEach
    void beforeEachTestRuns() {
        transportData = componentContainer.get(TransportData.class);
        tramRouteHelper = new TramRouteHelper(componentContainer);

        when = TestEnv.testDay();

        stationRepository = componentContainer.get(StationRepository.class);
        serviceRepository = componentContainer.get(ServiceRepository.class);
        stationAvailabilityRepository = componentContainer.get(StationAvailabilityRepository.class);
        GraphDatabase graphDatabase = componentContainer.get(GraphDatabase.class);

        StagedTransportGraphBuilder builder = componentContainer.get(StagedTransportGraphBuilder.class);
        builder.getReady();
        txn = graphDatabase.beginTx();
        transportRelationshipTypes = TransportRelationshipTypes.forPlanning();

    }

    @AfterEach
    void afterEachTestRuns() {
        if (txn!=null) {
            txn.close();
        }
    }

    @AfterAll
    static void OnceAfterAllTestsAreFinished() {
        componentContainer.close();
    }

    @Test
    void shouldHaveLinkRelationshipsCorrectForInterchange() {
        Station cornbrook = Cornbrook.from(stationRepository);
        GraphNode cornbrookNode = txn.findNode(cornbrook);

        List<GraphRelationship> relationships = cornbrookNode.getRelationships(txn, Outgoing, LINKED).toList();

        assertEquals(3, relationships.size(), "Wrong number of outbounds " + relationships);

        Set<IdFor<Station>> destinations = relationships.stream().
                map(graphRelationship -> graphRelationship.getEndNode(txn)).
                map(GraphNode::getStationId).collect(Collectors.toSet());

        assertTrue(destinations.contains(TraffordBar.getId()), "missing from " + destinations);
        assertTrue(destinations.contains(Deansgate.getId()), "missing from " + destinations);
        assertTrue(destinations.contains(Pomona.getId()), "missing from " + destinations);
    }

    @Test
    void shouldHaveServiceIdsForLinkedRelationships() {
        Station station = Broadway.from(stationRepository);
        GraphNode cornbrookNode = txn.findNode(station);

        IdSet<Service> pickupSvcs = station.getPickupRoutes().stream().flatMap(route -> route.getServices().stream()).collect(IdSet.collector());
        IdSet<Service> dropOffSvcs = station.getDropoffRoutes().stream().flatMap(route -> route.getServices().stream()).collect(IdSet.collector());

        IdSet<Service> expectedSvcs = IdSet.copy(pickupSvcs).addAll(dropOffSvcs);

        List<GraphRelationship> relationships = cornbrookNode.getRelationships(txn, Outgoing, LINKED).toList();

        relationships.forEach(relationship -> {
            ImmutableIdSet<Service> ids = relationship.getServiceIds();
            assertFalse(ids.isEmpty());
            assertTrue(expectedSvcs.containsAll(ids));
            IdSet<Service> missingIds = ids.stream().filter(id -> !serviceRepository.hasServiceId(id)).collect(IdSet.idCollector());
            assertTrue(missingIds.isEmpty());
        });
    }

    @Test
    void shouldNotHaveMissingTripsOnAnyServiceRelations() {

        Stream<GraphNode> nodes = txn.findNodes(GraphLabel.ROUTE_STATION);

        List<GraphNode> haveMissingTrips = nodes.
                filter(node -> node.getRelationships(txn, Outgoing, TO_SERVICE).
                        anyMatch(rel -> rel.getTripIds().isEmpty())).toList();

        assertTrue(haveMissingTrips.isEmpty());

    }

    @Test
    void shouldHaveCorrectPlatformCosts() {
        Station piccadilly = Piccadilly.from(stationRepository);
        Set<Platform> platforms = piccadilly.getPlatforms();

        TramDuration expectedCost = piccadilly.getMinChangeDuration();

        platforms.forEach(platform -> {
            GraphNode node = txn.findNode(platform);
            GraphRelationship leave = node.getSingleRelationship(txn, TransportRelationshipTypes.LEAVE_PLATFORM, Outgoing);
            TramDuration leaveCost =  leave.getCost(); //GraphProps.getCost(leave);
            assertEquals(TramDuration.ZERO, leaveCost, "leave cost wrong for " + platform);

            GraphRelationship enter = node.getSingleRelationship(txn, TransportRelationshipTypes.ENTER_PLATFORM, GraphDirection.Incoming);
            TramDuration enterCost = enter.getCost(); //GraphProps.getCost(enter);
            assertEquals(expectedCost, enterCost, "wrong cost for " + platform.getId());
        });

        platforms.forEach(platform -> {
            GraphNode node = txn.findNode(platform);
            Stream<GraphRelationship> boards = node.getRelationships(txn, Outgoing, INTERCHANGE_BOARD);
            boards.forEach(board -> {
                TramDuration boardCost = board.getCost();
                assertEquals(TramDuration.ZERO, boardCost, "board cost wrong for " + platform);
            });

            Stream<GraphRelationship> departs = node.getRelationships(txn, Outgoing, INTERCHANGE_DEPART);
            departs.forEach(depart -> {
                TramDuration enterCost = depart.getCost();
                assertEquals(TramDuration.ZERO, enterCost, "depart wrong cost for " + platform.getId());
            });

        });
    }

    @Test
    void shouldHaveCorrectRouteStationToStationRouteCosts() {

        Set<RouteStation> routeStations = stationRepository.getRouteStationsFor(Piccadilly.getId());

        routeStations.forEach(routeStation -> {
            GraphNode node = txn.findNode(routeStation);

            GraphRelationship toStation = node.getSingleRelationship(txn, ROUTE_TO_STATION, Outgoing);
            TramDuration costToStation = toStation.getCost(); //GraphProps.getCost(toStation);
            assertEquals(TramDuration.ZERO, costToStation, "wrong cost for " + routeStation);

            GraphRelationship fromStation = node.getSingleRelationship(txn, STATION_TO_ROUTE, GraphDirection.Incoming);
            TramDuration costFromStation = fromStation.getCost(); //GraphProps.getCost(fromStation);
            TramDuration expected = routeStation.getStation().getMinChangeDuration();
            assertEquals(expected, costFromStation, "wrong cost for " + routeStation);
        });
    }

    @Test
    void shouldHaveLinkRelationshipsCorrectForEndOfLine() {
        Station alty = Altrincham.from(stationRepository);
        GraphNode altyNode = txn.findNode(alty);
        Stream<GraphRelationship> outboundLinks = altyNode.getRelationships(txn, Outgoing, LINKED);

        List<GraphRelationship> list = outboundLinks.toList();

        // replacement buses
        assertEquals(1, list.size(), list.toString());

        IdSet<Station> destinations = list.stream().
                map(graphRelationship -> graphRelationship.getEndNode(txn)).
                map(GraphNode::getStationId).collect(IdSet.idCollector());

        assertTrue(destinations.contains(NavigationRoad.getId()), "not found in destinations " + destinations);

        // was replacement bus
        //assertTrue(destinations.contains(Piccadilly.getId()), "not found in destinations " + destinations);

    }

    @Test
    void shouldHaveOneNodePerRouteStation() {
        stationRepository.getRouteStations().forEach(routeStation -> {
            GraphNode found = txn.findNode(routeStation);
            assertNotNull(found, routeStation.getId().toString());
        });
    }

    @Test
    void shouldHaveExpectedInterchangesInTheGraph() {
        InterchangeRepository interchangeRepository = componentContainer.get(InterchangeRepository.class);

        IdSet<Station> fromConfigAndDiscovered = interchangeRepository.getAllInterchanges().stream().
                map(InterchangeStation::getStationId).collect(IdSet.idCollector());

        assertFalse(fromConfigAndDiscovered.isEmpty());

        List<GraphNode> interchangeNodes = txn.findNodes(GraphLabel.INTERCHANGE).toList();

        assertFalse(interchangeNodes.isEmpty());

        IdSet<Station> fromDB = interchangeNodes.stream().
                map(GraphNode::getStationId).
                collect(IdSet.idCollector());

        ImmutableIdSet<Station> diffs = IdSet.disjunction(fromConfigAndDiscovered, fromDB);

        assertTrue(diffs.isEmpty(), "Diff was (" + +diffs.size() + ") " +  diffs + "\n between expected "
                + fromConfigAndDiscovered + "\n and DB " + fromDB);
    }

    @Test
    void shouldHaveLinkRelationshipsCorrectForNonInterchange() {
        Station navigationRoad = NavigationRoad.from(stationRepository);
        GraphNode node = txn.findNode(navigationRoad);
        Stream<GraphRelationship> outboundLinks = node.getRelationships(txn, Outgoing, LINKED);

        List<GraphRelationship> list = outboundLinks.toList();
        assertEquals(2, list.size());

        Set<IdFor<Station>> destinations = list.stream().
                map(graphRelationship -> graphRelationship.getEndNode(txn)).
                map(GraphNode::getStationId).collect(Collectors.toSet());

        assertTrue(destinations.contains(Altrincham.getId()));
        assertTrue(destinations.contains(Timperley.getId()));
    }

    @AltrinchamLineTests
    @Test
    void shouldHaveCorrectOutboundsAtMediaCity() {

        Station mediaCityUK = MediaCityUK.from(stationRepository);

        Route tramRoutePiccEccles = tramRouteHelper.getYellow(when);

        RouteStation routeStationMediaCityA = getRouteStationWithCheck(mediaCityUK, tramRoutePiccEccles);

        // checks so obvious when a closure/change is happening
        assertTrue(mediaCityUK.getPickupRoutes().contains(tramRoutePiccEccles));
        assertTrue(stationAvailabilityRepository.getPickupRoutesFor(mediaCityUK, when, TimeRange.AllDay(), TramsOnly).
                contains(tramRoutePiccEccles));

        List<GraphRelationship> outboundsFromRouteStation = getRouteStationRelationships(routeStationMediaCityA, Outgoing,
                transportRelationshipTypes);

        IdSet<Service> graphSvcsFromRouteStations = outboundsFromRouteStation.stream().
                filter(relationship -> relationship.isType(TransportRelationshipTypes.TO_SERVICE)).
                //map(GraphRelationship::getServiceId).
                map(relationship -> serviceRepository.getServiceById(relationship.getServiceId())).
                filter(service -> service.getCalendar().operatesOn(when)).
                collect(IdSet.collector());

        assertFalse(graphSvcsFromRouteStations.isEmpty(), "On " + when + " no services from " + tramRoutePiccEccles.getId());

        // check number of outbound services matches services in transport data files
        IdSet<Service> fileSvcIds = getTripsFor(transportData.getTrips(), mediaCityUK).stream().
                filter(trip -> trip.getRoute().equals(tramRoutePiccEccles)).
                filter(trip -> trip.getService().getCalendar().operatesOn(when)).
                map(trip -> trip.getService().getId()).
                collect(IdSet.idCollector());

        ImmutableIdSet<Service> mismatch = IdSet.disjunction(graphSvcsFromRouteStations, fileSvcIds);
        assertTrue(mismatch.isEmpty(), "found mismatch " + mismatch + " between file " + fileSvcIds +
                " and relationships " + graphSvcsFromRouteStations);
        //assertEquals(graphSvcsFromRouteStations, fileSvcIds);

    }

    @AltrinchamLineTests
    @Test
    void shouldHaveCorrectOutboundsServiceAndTripAtCornbrook() {

        Station cornbrook = Cornbrook.from(stationRepository);

        Route buryToAlty = tramRouteHelper.getGreen(when);

        List<GraphRelationship> svcOutbounds = getOutboundsServicesForRouteStation(cornbrook, buryToAlty);
        assertFalse(svcOutbounds.isEmpty());

//        IdSet<Service> unique = svcOutbounds.stream().map(ImmutableGraphRelationship::getServiceId).
//                collect(IdSet.idCollector());

        // should have two outbound relationship for each svc, one towards each of the 2 neighbours
        //assertEquals(2 * unique.size(), svcOutbounds.size(), displayAllProps(svcOutbounds));

        // iff service relationship exists check that all expected trip ids are present

        svcOutbounds.
                forEach(svcRelationship -> {
                    IdFor<Service> svcId = svcRelationship.getServiceId();
                    IdFor<Station> towardsStationId = svcRelationship.getEndNode(txn).getTowardsStationId();
                    ImmutableIdSet<Trip> tripIds = svcRelationship.getTripIds();
                    ImmutableIdSet<Trip> expectedTrips = relevantTripsFor(svcId, buryToAlty, cornbrook, towardsStationId);
                    assertEquals(expectedTrips, tripIds, "trip mismatch for " + svcId + " towards " + towardsStationId);
                });

    }

    @AltrinchamLineTests
    @Test
    void shouldHaveCorrectRelationshipsAtRouteStationsAlongTrip() {
        Station start = Bury.from(stationRepository);
        Station end = Altrincham.from(stationRepository);

        List<Trip> callingTrips = transportData.getTripsCallingAt(start, when).stream().
                filter(trip -> trip.callsAt(end.getId())).
                filter(trip -> trip.isAfter(start.getId(), end.getId()))
                .toList();

        assertFalse(callingTrips.isEmpty(), "no trips for " + when);

        callingTrips.forEach(trip -> {
            final Route route = trip.getRoute();
            final StopCalls stopCalls = trip.getStopCalls();
            final IdFor<Trip> tripId = trip.getId();

            int startSeqNum = stopCalls.getStopFor(start.getId()).getGetSequenceNumber();
            int endSeqNum = stopCalls.getStopFor(end.getId()).getGetSequenceNumber();
            assertTrue(endSeqNum>startSeqNum, "sanity check");

            for (int seqNum = startSeqNum; seqNum <= endSeqNum; seqNum++) {
                final StopCall stopCall = stopCalls.getStopBySequenceNumber(seqNum);

                final RouteStation routeStation = new RouteStation(stopCall.getStation(), route);
                final GraphNode routeStationNode = txn.findNode(routeStation);
                assertNotNull(routeStationNode,"route station node");

                final List<GraphRelationship> inboundLinks = routeStationNode.getRelationships(txn, GraphDirection.Incoming, TRAM_GOES_TO).toList();
                assertFalse(inboundLinks.isEmpty(), "inbound links");

                List<GraphRelationship> matchingRelationships = inboundLinks.stream().
                        filter(relationship -> relationship.hasProperty(GraphPropertyKey.TRIP_ID)).
                        filter(relationship -> relationship.getTripId().equals(tripId)).
                        toList();

                if (seqNum == 1) {
                    assertTrue(matchingRelationships.isEmpty(),"trip inbound at start of trip");
                } else {
                    assertEquals(1, matchingRelationships.size(), "missing inbound for " + tripId + " at "
                            + routeStation.getId() + " seq " + seqNum);
                    GraphRelationship relationship = matchingRelationships.getFirst();

                    final GraphNode minuteNode = relationship.getStartNode(txn);
                    assertEquals(tripId, minuteNode.getTripId(), "missing on minute node");
                }
            }
        });
    }

    @Test
    void shouldHaveExpectedRouteIdsForInboundAndOutboundAtRouteStation() {

        Station station = Timperley.from(stationRepository);

        final Set<Trip> callingTrips = transportData.getTripsCallingAt(station, when);

        final Set<Route> callingRoutes = callingTrips.stream().map(Trip::getRoute).collect(Collectors.toSet());

        // for end of line/route callingTrips.size() == terminateHere.size()

        callingRoutes.forEach(route -> {
            final RouteStation routeStation = new RouteStation(station, route);
            GraphNode routeStationNode = txn.findNode(routeStation);
            assertNotNull(routeStationNode);

//            IdSet<Route> incomingRoutes = routeStationNode.getRelationships(txn, GraphDirection.Incoming, TRAM_GOES_TO).
//                    map(GraphRelationship::getRouteId).
//                    collect(IdSet.idCollector());

//            assertEquals(1,incomingRoutes.size(), "Expected only " + route.getId() + " got " + incomingRoutes);
//            assertTrue(incomingRoutes.contains(route.getId()), incomingRoutes + " is missing " + route.getId());

            IdSet<Route> outgoingRoutes = routeStationNode.getRelationships(txn, Outgoing, TO_SERVICE).
                    map(rel -> rel.getEndNode(txn).getRouteId()).
                    //map(GraphRelationship::getRouteId).
                    collect(IdSet.idCollector());

            assertEquals(1,outgoingRoutes.size(), "Expected only " + route.getId() + " got " + outgoingRoutes);
            assertTrue(outgoingRoutes.contains(route.getId()));
        });
    }

    @Test
    void shouldHaveOutboundServiceForEveryInboundTrip() {

        transportData.getStations().forEach(station -> {
            // NOTE: No date filtering
            final Set<Trip> allCallingTrips = transportData.getTrips().stream().
                    filter(trip -> trip.callsAt(station.getId())).
                    collect(Collectors.toSet());

            final Set<Route> callingRoutes = allCallingTrips.stream().map(Trip::getRoute).collect(Collectors.toSet());

            // for end of line/route callingTrips.size() == terminateHere.size()

            callingRoutes.forEach(route -> {
                final RouteStation routeStation = new RouteStation(station, route);
                GraphNode routeStationNode = txn.findNode(routeStation);
                assertNotNull(routeStationNode);

                final Set<Trip> callingTrips = allCallingTrips.stream().
                        filter(trip -> trip.getRoute().equals(route)).
                        collect(Collectors.toSet());

                final IdSet<Trip> terminateHere = callingTrips.stream().
                        filter(trip -> trip.getRoute().equals(route)).
                        filter(trip -> trip.lastStation().equals(station.getId())).
                        collect(IdSet.collector());

                final IdSet<Trip> startHere = callingTrips.stream().
                        filter(trip -> trip.getRoute().equals(route)).
                        filter(trip -> trip.firstStation().equals(station.getId())).
                        collect(IdSet.collector());

                IdSet<Trip> allNonTerminatedInboundTrips = routeStationNode.getRelationships(txn, GraphDirection.Incoming, TRAM_GOES_TO).
                        map(GraphRelationship::getTripId).
                        filter(tripId -> !terminateHere.contains(tripId)).
                        collect(IdSet.idCollector());

                // will be empty at end of line
                //assertFalse(allNonTerminatedInboundTrips.isEmpty());

                boolean sanityCheck = allNonTerminatedInboundTrips.stream().
                        map(tripId -> transportData.getTripById(tripId)).
                        noneMatch(trip -> trip.lastStation().equals(station.getId()));

                assertTrue(sanityCheck);

                IdSet<Trip> allOutgoingTripsNotStartingHere = routeStationNode.getRelationships(txn, Outgoing, TO_SERVICE).
                        flatMap(relationship -> relationship.getTripIds().stream()).
                        filter(tripId -> !startHere.contains(tripId)).
                        collect(IdSet.idCollector());

                // will be empty at end of line
                //assertFalse(allOutgoingTripsNotStartingHere.isEmpty());

                ImmutableIdSet<Trip> disjunction = IdSet.disjunction(allNonTerminatedInboundTrips, allOutgoingTripsNotStartingHere);
                assertTrue(disjunction.isEmpty(), disjunction.toString());
            });
        });

    }


    @Test
    void shouldHaveExpectedServiceAndHourRelationshipsAtStation() {

        // address issue created when moved to bi-direction routes, instead of single direction
        // which led to service nodes having incorrect relationships with hour nodes

        Station station = Brooklands.from(transportData);
        int hour = 9;

        IdFor<Station> stationId = station.getId();

        Set<StopCall> towardsAlty = transportData.getTrips().stream().
                filter(trip -> trip.callsAt(stationId)).
                filter(trip -> trip.callsAt(Altrincham.getId())).
                filter(trip -> trip.isAfter(stationId, Altrincham.getId())).
                map(trip -> trip.getStopCalls().getStopFor(stationId)).collect(Collectors.toSet());

        TimeRange range = TimeRangePartial.of(TramTime.of(hour,0), TramTime.of(hour,59));
        Set<StopCall> duringHour = towardsAlty.stream().filter(stopCall -> range.contains(stopCall.getDepartureTime())).collect(Collectors.toSet());

        assertFalse(duringHour.isEmpty());

        duringHour.forEach(stopCall -> {
            Trip trip = stopCall.getTrip();
            Route route = trip.getRoute();

            RouteStation routeStation = new RouteStation(station, route);
            GraphNode routeStationNode = txn.findNode(routeStation);

            assertNotNull(routeStationNode);

//            List<ImmutableGraphRelationship> toService = routeStationNode.getRelationships(txn, GraphDirection.Outgoing, TO_SERVICE).
//                    filter(relationship -> relationship.hasTripIdInList(trip.getId())).
//                    toList();
            List<GraphRelationship> toService = routeStationNode.getOutgoingServiceMatching(txn, trip.getId()).toList();
            assertEquals(1, toService.size());

            GraphNode serviceNode = toService.getFirst().getEndNode(txn);

            assertEquals(trip.getService().getId(), serviceNode.getServiceId());

            List<GraphRelationship> atHour = serviceNode.getRelationships(txn, Outgoing, TO_HOUR).
                    filter(relationship -> relationship.getHour() == hour).toList();

            assertEquals(1, atHour.size(), "Did not find relationship for " + stopCall +
                    " at service " + trip.getService().getId() + " for route " + trip.getRoute().getId());
        });
    }

    @Test
    void shouldHaveInboundAndOutboundTripsForNonTerminatingRouteStations() {
        Station station = Brooklands.from(stationRepository);

        Set<Trip> callingTrips = transportData.getTripsCallingAt(station, when);

        Set<Route> callingRoutes = callingTrips.stream().map(Trip::getRoute).collect(Collectors.toSet());

        callingRoutes.forEach(route -> {
            final RouteStation routeStation = new RouteStation(station, route);
            GraphNode routeStationNode = txn.findNode(routeStation);
            assertNotNull(routeStationNode);


            final List<GraphRelationship> toServices = routeStationNode.getRelationships(txn, Outgoing, TO_SERVICE).
                    filter(relationship -> relationship.getEndNode(txn).getRouteId().equals(route.getId())).toList();
            assertFalse(toServices.isEmpty());

            IdSet<Service> uniqueServices = toServices.stream().map(GraphRelationship::getServiceId).collect(IdSet.idCollector());

            // Not useful, i.e. [3, 3, 4, 5, 5, 5] = {3,4,5}
            // assertEquals(uniqueServices.size()*2, toServices.size());

            uniqueServices.forEach(svcId -> {
                final List<GraphRelationship> relationshipsForSvc = toServices.stream().
                        filter(relationship -> relationship.getServiceId().equals(svcId)).toList();

                assertTrue(relationshipsForSvc.size()<3, "unexpected number of relationships for " + svcId);

                // if 2 links to service then trips to each on must be unique
                if (relationshipsForSvc.size()==2) {

                    GraphRelationship relationshipA = relationshipsForSvc.get(0);
                    GraphRelationship relationshipB = relationshipsForSvc.get(1);

                    ImmutableIdSet<Trip> tripsA = relationshipA.getTripIds();
                    ImmutableIdSet<Trip> tripsB = relationshipB.getTripIds();

                    //assertTrue(IdSet.intersection(tripsA, tripsB).isEmpty());

                    assertTrue(tripsA.containsNoneOf(tripsB));
                    assertTrue(tripsB.containsNoneOf(tripsA));
                }
                // if 1 link to a service then it only runs in one direction i.e. a late night service

                final IdSet<Trip> fromMinuteTrips = routeStationNode.getRelationships(txn, GraphDirection.Incoming, TRAM_GOES_TO).
                        map(GraphRelationship::getTripId).
                        map(tripIdFor -> transportData.getTripById(tripIdFor)).
                        filter(trip -> trip.getService().getId().equals(svcId)).
                        //map(rel -> transportData.getTripById(rel.getTripId()).getService().getId()).
                        //map(GraphRelationship::getTripId).
                        collect(IdSet.collector());

                assertFalse(fromMinuteTrips.isEmpty());

                // should have a corresponding outgoing service (i.e. trip matches) for each inbound from a minute node
                // in the case this is not the end of a line (TBC)
                relationshipsForSvc.forEach(relationship -> {
                    assertTrue(fromMinuteTrips.containsAll(relationship.getTripIds()),
                            "service did not have a corresponding inbound " + relationship.getServiceId());

                });

                ImmutableIdSet<Trip> outboundTripsForService = relationshipsForSvc.stream().
                        flatMap(relationship -> relationship.getTripIds().stream()).
                        collect(IdSet.idCollector());

                assertFalse(outboundTripsForService.isEmpty());

                assertEquals(fromMinuteTrips.size(), outboundTripsForService.size(), "mismatch on in/out trips for " + svcId);

            });
        });
    }

    @AltrinchamLineTests
    @Test
    void shouldHaveCorrectServiceRelationshipsAtRouteStationsAlongTrip() {
        Station start = Bury.from(stationRepository);
        Station end = Altrincham.from(stationRepository);

        List<Trip> callingTrips = transportData.getTripsCallingAt(start, when).stream().
                filter(trip -> trip.callsAt(end.getId())).
                filter(trip -> trip.isAfter(start.getId(), end.getId()))
                .toList();

        assertFalse(callingTrips.isEmpty(), "no trips for " + when);

        callingTrips.forEach(trip -> {
            final Route route = trip.getRoute();
            final StopCalls stopCalls = trip.getStopCalls();
            final IdFor<Trip> tripId = trip.getId();

            int startSeqNum = stopCalls.getStopFor(start.getId()).getGetSequenceNumber();
            int endSeqNum = stopCalls.getStopFor(end.getId()).getGetSequenceNumber();
            assertTrue(endSeqNum>startSeqNum, "sanity check");

            for (int seqNum = startSeqNum; seqNum <= endSeqNum; seqNum++) {
                StopCall stopCall = stopCalls.getStopBySequenceNumber(seqNum);

                RouteStation routeStation = new RouteStation(stopCall.getStation(), route);
                GraphNode routeStationNode = txn.findNode(routeStation);
                assertNotNull(routeStationNode,"route station node");

                List<GraphRelationship> toServices = routeStationNode.getRelationships(txn, Outgoing, TO_SERVICE).toList();
                assertFalse(toServices.isEmpty(), "to service links");

//                List<ImmutableGraphRelationship> toServicesForTrip = toServices.stream().
//                        filter(toService -> toService.hasTripIdInList(trip_id)).toList();

                List<GraphRelationship> toServicesForTrip = routeStationNode.getOutgoingServiceMatching(txn, tripId).toList();

                if (seqNum!=endSeqNum) {

                    assertEquals(1, toServicesForTrip.size(), "wrong number TO_SERVICE for " + tripId
                            + " at " + routeStation + " seq " + seqNum);

                    GraphRelationship toService = toServicesForTrip.getFirst();

                    assertEquals(route.getId(), toService.getEndNode(txn).getRouteId(), "route id");
                    assertEquals(trip.getService().getId(), toService.getServiceId(), "service id");

                    GraphNode serviceNode = toService.getEndNode(txn);
                    assertEquals(route.getId(), serviceNode.getRouteId(), "route id");
                    assertEquals(trip.getService().getId(), serviceNode.getServiceId(), "service id");
                } else {
                    assertTrue(toServicesForTrip.isEmpty());
                }

            }
        });
    }

    @AltrinchamLineTests
    @Test
    void shouldHaveEndOfTripAtEndOfLineStation() {
        Station bury = Bury.from(stationRepository);
        Route buryToAlty = tramRouteHelper.getGreen(when);

        GraphNode node = txn.findNode(new RouteStation(bury, buryToAlty));

        List<GraphRelationship> inboundRelationships = node.getRelationships(txn, GraphDirection.Incoming, TRAM_GOES_TO).toList();

        assertFalse(inboundRelationships.isEmpty());

        IdSet<Trip> uniqueTripIds = inboundRelationships.stream().
                map(GraphRelationship::getTripId).
                collect(IdSet.idCollector());

        assertEquals(uniqueTripIds.size(), inboundRelationships.size());

        ImmutableIdSet<Trip> terminateAtBury = uniqueTripIds.stream().
                filter(tripId -> transportData.getTripById(tripId).lastStation().equals(bury.getId())).
                collect(IdSet.idCollector());

        assertEquals(uniqueTripIds.size(), terminateAtBury.size(), "duplication of inbound trip present");

        // check minute nodes
//        Set<GraphNodeId> minuteNodeIds = inboundRelationships.stream().
//                map(relationship -> relationship.getStartNodeId(txn)).collect(Collectors.toSet());
//
//        assertEquals(-1, minuteNodeIds.size());

        // check no "terminating" trips present on outbound service links
        List<GraphRelationship> outboundToSvc = node.getRelationships(txn, Outgoing, TO_SERVICE).toList();

        IdSet<Trip> outboundTripIds = outboundToSvc.stream().
                flatMap(svcRelationship -> svcRelationship.getTripIds().stream()).
                collect(IdSet.idCollector());

        assertFalse(outboundTripIds.isEmpty());

        outboundTripIds.forEach(outboundTripId -> {
            assertFalse(uniqueTripIds.contains(outboundTripId), "unexpected outbound " + outboundTripIds);
        });
    }

    @AltrinchamLineTests
    @Test
    void shouldHaveCorrectRelationshipsForServicesAtCornbrook() {

        Route route = tramRouteHelper.getGreen(when);

        List<GraphRelationship> svcOutbounds = getOutboundsServicesForRouteStation(Cornbrook.from(stationRepository), route);
        assertFalse(svcOutbounds.isEmpty());

        svcOutbounds.forEach(svcRelationship -> {
            GraphNode serviceNode = svcRelationship.getEndNode(txn);

            List<GraphRelationship> incoming = serviceNode.getRelationships(txn, GraphDirection.Incoming, TO_SERVICE).toList();

            assertTrue(incoming.contains(svcRelationship));
            assertEquals(1, incoming.size(), "Got more than one inbound for " + serviceNode + " from services " + incoming);

        });
    }

    @Test
    void shouldNotHaveHourNodesWithoutServiceRelationship() {

        List<GraphNode> hourNodes = txn.findNodes(GraphLabel.HOUR).toList();

        Set<GraphNode> haveLinks = hourNodes.stream().
                filter(hourNode -> hourNode.getRelationships(txn, GraphDirection.Incoming, TO_HOUR).findAny().isPresent()).
                collect(Collectors.toSet());

        assertEquals(hourNodes.size(), haveLinks.size());

    }

    @Test
    void shouldOnlyHaveOneServiceRelationshipInboundForEveryHourNode() {

        Stream<GraphNode> hourNodes = txn.findNodes(GraphLabel.HOUR);

        Set<GraphNode> tooMany = hourNodes.
                filter(hourNode -> hourNode.getRelationships(txn, GraphDirection.Incoming, TO_HOUR).count()>1).
                collect(Collectors.toSet());

        assertTrue(tooMany.isEmpty(), tooMany.toString());

    }

    @Test
    void shouldHaveAllTimeNodesWithLinkToRouteStation() {
        Stream<GraphNode> timeNodes = txn.findNodes(GraphLabel.MINUTE);

        long missing = timeNodes.filter(timeNode -> !timeNode.hasRelationship(txn, Outgoing, TRAM_GOES_TO)).count();

        assertEquals(0, missing);
    }

    @Disabled("no longer have tripid on time nodes")
    @Test
    void shouldHaveAllTimeNodesWithLTripId() {
        Stream<GraphNode> timeNodes = txn.findNodes(GraphLabel.MINUTE);

        long missing = timeNodes.filter(timeNode -> !timeNode.hasTripId()).count();

        assertEquals(0, missing);
    }

    @NotNull
    private List<GraphRelationship> getOutboundsServicesForRouteStation(final Station station, final Route route) {
        RouteStation routeStation = getRouteStationWithCheck(station, route);

        List<GraphRelationship> outboundsFromRouteStation = getRouteStationRelationships(routeStation, Outgoing, transportRelationshipTypes);

        return outboundsFromRouteStation.stream().filter(relationship -> relationship.isType(TO_SERVICE)).toList();
    }

    @Test
    void shouldHaveExpectedAndConsistentInboundRelationshipsForRouteStations() {
        // seeing issues with very large number of inbound relationships

        Set<RouteStation> allRouteStations = stationRepository.getRouteStations();

        Optional<List<GraphRelationship>> findLargest = allRouteStations.stream().
                sorted(Comparator.comparing(RouteStation::getId)). // for deterministic when some have same length
                map(routeStation -> getRouteStationRelationships(routeStation, Incoming, ImmutableEnumSet.of(TRAM_GOES_TO))).
                max(Comparator.comparingInt(List::size)).stream().findFirst();
        assertTrue(findLargest.isPresent());

        List<GraphRelationship> largest = findLargest.get();

        assertEquals(3162, largest.size());

        RouteStationId routeStationId = (RouteStationId) largest.getFirst().getEndNode(txn).getRouteStationId();

        // this can change, depending on timetable and closures
        assertEquals(Cornbrook.getId(), routeStationId.getStationId());
        assertEquals(Yellow, ((TramRouteId)routeStationId.getRouteId()).getRouteName());

        IdSet<Trip> incomingTimes = largest.stream().
                map(rel -> rel.getStartNode(txn)).
                map(GraphNode::getTripId).
                collect(IdSet.idCollector());

        assertEquals(largest.size(), incomingTimes.size());

    }

    @AltrinchamLineTests
    @Test
    void shouldHaveSameOutboundTripIdsForNeighbouringRouteStationWhenSameRouteAndSvc() {
        // outbound from manchester Timperley then Brooklands (not navigation road since some services "turn around" at timperley)
        Station stationA = Timperley.from(stationRepository);
        Station stationB = Brooklands.from(stationRepository);

        Route buryToAlty = tramRouteHelper.getGreen(when);

        assertTrue(buryToAlty.isAvailableOn(when), "No route on " + when);

        RouteStation routeStationA = getRouteStationWithCheck(stationA, buryToAlty);
        RouteStation routeStationB = getRouteStationWithCheck(stationB, buryToAlty);

        ImmutableEnumSet<TransportRelationshipTypes> relationshipTypes = ImmutableEnumSet.of(TO_SERVICE);

        Set<GraphRelationship> svcOutboundsA = new HashSet<>(getRouteStationRelationships(routeStationA, Outgoing, relationshipTypes));
        assertFalse(svcOutboundsA.isEmpty());

        Set<GraphRelationship> svcOutboundsB = new HashSet<>(getRouteStationRelationships(routeStationB, Outgoing, relationshipTypes));
        assertFalse(svcOutboundsB.isEmpty());

        IdSet<Service> stationAServices = svcOutboundsA.stream().map(GraphRelationship::getServiceId).collect(IdSet.idCollector());
        IdSet<Service> stationBServices = svcOutboundsB.stream().map(GraphRelationship::getServiceId).collect(IdSet.idCollector());

        ImmutableIdSet<Service> differenceInRelationships = IdSet.disjunction(stationAServices, stationBServices);
        assertTrue(differenceInRelationships.isEmpty(), "not same set of services, diff was " + differenceInRelationships);

        // NOTE: Late night services can terminate in unexpected places...
        IdSet<Service> stationAServicesForDate = stationAServices.stream().
                map(serviceId -> serviceRepository.getServiceById(serviceId)).
                filter(service -> service.getCalendar().operatesOn(when)).
                //filter(service -> service.getFinishTime().isBefore(TramTime.of(23,0))).
                collect(IdSet.collector());

        assertFalse(stationAServicesForDate.isEmpty(), "no services at A for " + when + " from " + stationAServices);

        boolean anyServicesForB = stationBServices.stream().map(svcId -> serviceRepository.getServiceById(svcId)).
                anyMatch(service -> service.getCalendar().operatesOn(when));
        assertTrue(anyServicesForB, "no services at B for " + when);

        stationAServicesForDate.forEach(svcId -> {

            // from A towards B only
            List<GraphRelationship> fromA = svcOutboundsA.stream().
                    filter(svcOutbound -> svcOutbound.getEndNode(txn).getTowardsStationId().equals(stationB.getId())).
                    filter(svcOutbound -> svcOutbound.getServiceId().equals(svcId)).
                    toList();
            assertEquals(1, fromA.size(), "On " + when +" could not find " + svcId + " from A towards B " + stationAServicesForDate);

            // from B, excluding back towards A
            List<GraphRelationship> fromB = svcOutboundsB.stream().
                    filter(svcOutbound -> !svcOutbound.getEndNode(txn).getTowardsStationId().equals(stationA.getId())).
                    filter(svcOutbounds -> svcOutbounds.getServiceId().equals(svcId)).toList();
            assertEquals(1, fromB.size(), "On " + when +" could not find " + svcId + " from B towards A " + stationAServicesForDate);

//            assertTrue(fromA || fromB, serviceRepository.getServiceById(svcId).toString());

            ImmutableIdSet<Trip> tripsFromA = fromA.getFirst().getTripIds();
            ImmutableIdSet<Trip> tripsFromB = fromB.getFirst().getTripIds();

            assertFalse(tripsFromA.isEmpty());
            assertFalse(tripsFromB.isEmpty());

            assertEquals(tripsFromA, tripsFromB);

        });

    }

    @NotNull
    private ImmutableIdSet<Trip> relevantTripsFor(IdFor<Service> svcId, Route route, Station station, IdFor<Station> towards) {
        final IdFor<Station> stationId = station.getId();
        return transportData.getTrips().stream().
                filter(trip -> trip.getService().getId().equals(svcId)).
                filter(trip -> trip.getRoute().equals(route)).
                filter(trip -> trip.callsAt(stationId)).
                filter(trip -> trip.callsAt(towards)).
                filter(trip -> trip.isAfter(stationId, towards)).
                filter(trip -> !trip.lastStation().equals(stationId)).
                collect(IdSet.collector());
    }

    @AltrinchamLineTests
    @Test
    void shouldHaveCorrectRelationshipsAtCornbrook() {

        final Station cornbrook = Cornbrook.from(stationRepository);

        Route tramRouteAltBury = tramRouteHelper.getGreen(when);

        RouteStation routeStationCornbrookAltyPiccRoute = getRouteStationWithCheck(cornbrook, tramRouteAltBury);
        List<GraphRelationship> outboundsA = getRouteStationRelationships(routeStationCornbrookAltyPiccRoute,
                Outgoing, transportRelationshipTypes);

        assertTrue(outboundsA.size()>1, "have at least one outbound");

    }

    @AltrinchamLineTests
    @Test
    void shouldHaveCorrectInboundsAtMediaCity() {

        checkInboundConsistency(MediaCityUK, Yellow);
        checkInboundConsistency(HarbourCity, Yellow);

        checkInboundConsistency(Broadway, Yellow);

    }

    @AltrinchamLineTests
    @Test
    void shouldCheckOutboundSvcRelationships() {

        checkOutboundConsistency(Cornbrook, Green);

        checkOutboundConsistency(HarbourCity, Yellow);

        checkOutboundConsistency(StPetersSquare, Pink);

    }

    @Test
    void shouldCountNumberOfUniqueSetsOfTripId() {
        // so that can work out if optimisation here is a good option
        long allRelationships = txn.findRelationships(TO_SERVICE).count();

        Set<ImmutableIdSet<Trip>> unique = txn.findRelationships(TO_SERVICE).
                map(GraphRelationship::getTripIds).
                collect(Collectors.toSet());

        int uniqueSize = unique.size();
        double percentage = 100D * (double) uniqueSize / allRelationships;

        assertEquals(22D, Math.ceil(percentage));
    }

    @Test
    void shouldHaveRatioOfUniqueLabelSetsForNodes() {

        // to support work on memory optimisation i.e. do we need a factory for the (very) small set of unique
        // node labels....

        long uniqueSize = txn.allNodes().map(GraphNode::getLabels).collect(Collectors.toSet()).size();
        long allNodes = txn.allNodes().count();

        double percentage = 100D * (double) uniqueSize / allNodes;

        assertEquals(1D, Math.ceil(percentage));
    }

    @Test
    void shouldCountNumberOfRelationshipTypes() {
        // sanity check on counters which are only used for diagnostic output
        assertNotEquals(0, txn.numberOf(TRAM_GOES_TO));
        assertNotEquals(0, txn.numberOf(TO_SERVICE));
        assertNotEquals(0, txn.numberOf(TO_MINUTE));
        assertNotEquals(0, txn.numberOf(TO_MINUTE_ON_TRIP));
        assertNotEquals(0, txn.numberOf(TO_HOUR));

        assertEquals(txn.numberOf(TO_MINUTE), txn.numberOf(TO_MINUTE_ON_TRIP));
    }

    @AltrinchamLineTests
    @Test
    void shouldHaveLongTermWalkingDiversionsNearMediaCity() {
        TemporaryStationWalksRepository walksRepository = componentContainer.get(TemporaryStationWalksRepository.class);
        Geography geography = componentContainer.get(Geography.class);

        Set<TemporaryStationWalk> walks = walksRepository.getTemporaryWalksFor(DataSourceID.tfgm);

        // skip if no walks defined
        assertFalse(walks.isEmpty(), "diversions no longer in place?");

        assertEquals(2, walks.size());

        walks.forEach(walk -> {
            StationPair pair = walk.getStationPair();

            GraphNode startNode = txn.findNode(pair.getBegin());
            GraphNode endNode = txn.findNode(pair.getEnd());

            List<GraphRelationship> allDiversions = startNode.getRelationships(txn, Outgoing, DIVERSION).toList();
            assertFalse(allDiversions.isEmpty());

            Optional<GraphRelationship> diversionMaybe = allDiversions.stream().
                    filter(div -> div.getEndNodeId(txn).equals(endNode.getId())).
                    findFirst();

            assertTrue(diversionMaybe.isPresent());

            GraphRelationship diversion = diversionMaybe.get();

            //GraphRelationship diversion = diversions.getFirst();
//            GraphNode endNodeFromDiversion = diversion.getEndNode(txn);
//            assertEquals(endNode, endNodeFromDiversion);

            assertEquals(walk.getCost(geography), diversion.getCost());
            assertEquals(walk.getDateRange(), diversion.getDateRange());
            assertEquals(walk.getTimeRange(), diversion.getTimeRange());
        });


    }

    @Disabled("diagnostics around number of relationships")
    @Test
    void shouldSaneNumberOfRelationships() {
        int limit = 2250;

        ImmutableEnumSet<TransportRelationshipTypes> allRelTypes = ImmutableEnumSet.allOf(TransportRelationshipTypes.class);

        List<GraphNode> nodes = Arrays.stream(GraphLabel.values()).
                flatMap(label -> txn.findNodes(label)).
                filter(node -> node.getRelationships(txn, Incoming, allRelTypes).count() > limit).
                toList();

        if (!nodes.isEmpty()) {
            Map<TransportRelationshipTypes, Integer> counts = nodes.getFirst().getRelationships(txn, Incoming, allRelTypes).
                    collect(Collectors.toMap(GraphRelationship::getType, rel -> 1, Integer::sum));
            fail(counts.toString());
         }

    }

    private void checkOutboundConsistency(TramStations tramStation, TFGMRouteNames knownRoute) {
        Station station = tramStation.from(stationRepository);
        Route route = tramRouteHelper.getOneRoute(knownRoute, when);

        assertNotNull(route, String.format("Could not find route %s for %s", knownRoute, when));

        checkOutboundConsistency(station, route);
    }

    private void checkOutboundConsistency(Station station, Route route) {
        // checks so obvious when a closure/change is happening
        assertTrue(station.getPickupRoutes().contains(route));
        assertTrue(stationAvailabilityRepository.getPickupRoutesFor(station, when, TimeRange.AllDay(), TramsOnly).
                contains(route));

        RouteStation routeStation = getRouteStationWithCheck(station, route);

        List<GraphRelationship> routeStationOutbounds = getRouteStationRelationships(routeStation, Outgoing,
                ImmutableEnumSet.allOf(TransportRelationshipTypes.class));

        assertFalse(routeStationOutbounds.isEmpty());

        // since can have 'multiple' route stations due to dup routes use set here
       IdSet<Service> serviceRelatIds = routeStationOutbounds.stream().
                filter(relationship -> relationship.isType(TransportRelationshipTypes.TO_SERVICE)).
                map(graphRelationship -> serviceRepository.getServiceById(graphRelationship.getServiceId())).
                //filter(service -> when.isBefore(service.getCalendar().getDateRange().getEndDate())).
                filter(service -> service.getCalendar().operatesOn(when)).

               collect(IdSet.collector());
       assertFalse(serviceRelatIds.isEmpty(), "No services from route stations for " + routeStation.getId()
                + " on " + when + " from " + routeStationOutbounds);

        Set<Trip> fileCallingTrips =
                transportData.getRouteById(route.getId()).getTrips().stream().

                filter(trip -> trip.getStopCalls().callsAt(station.getId())).
                collect(Collectors.toSet());

        IdSet<Service> fileSvcIdFromTrips = fileCallingTrips.stream().
                map(Trip::getService).
                filter(svc -> svc.getCalendar().operatesOn(when)).
                collect(IdSet.collector());

        // NOTE: Check clean target that and graph has been rebuilt if see failure here
        ImmutableIdSet<Service> mismatch = IdSet.disjunction(fileSvcIdFromTrips, serviceRelatIds);
        assertTrue(mismatch.isEmpty(), "found mismatch " + mismatch + " from file " + fileSvcIdFromTrips +
                " and relationship service ids " + serviceRelatIds);
//        assertEquals(fileSvcIdFromTrips.size(), serviceRelatIds.size(),
//                "Did not match " + fileSvcIdFromTrips + " and " + serviceRelatIds);
//        assertTrue(fileSvcIdFromTrips.containsAll(serviceRelatIds));

        long connectedToRouteStation = routeStationOutbounds.stream().
                filter(relationship -> relationship.isType(ROUTE_TO_STATION)).count();
        assertNotEquals(0, connectedToRouteStation);

        //TransportRelationshipTypes[] stationToRoute = new TransportRelationshipTypes[] {STATION_TO_ROUTE};

        List<GraphRelationship> incomingToRouteStation = getRouteStationRelationships(routeStation, GraphDirection.Incoming,
                ImmutableEnumSet.allOf(TransportRelationshipTypes.class));
        long fromStation = incomingToRouteStation.stream().filter(relationship -> relationship.isType(STATION_TO_ROUTE)).count();
        assertNotEquals(0, fromStation);
    }

    private @NonNull RouteStation getRouteStationWithCheck(Station station, Route route) {
        assertTrue(route.isAvailableOn(when), route.getId() + "Not available on " + when);

        RouteStation routeStation = stationRepository.getRouteStation(station, route);
        assertNotNull(routeStation, "Could not find route stations for " + station.getId() + " " + route.getId());
        return routeStation;
    }

    @SuppressWarnings("SameParameterValue")
    private void checkInboundConsistency(final TramStations tramStation, final TFGMRouteNames knownRoute) {
        Route route = tramRouteHelper.getOneRoute(knownRoute, when);
        Station station = tramStation.from(stationRepository);

        checkInboundConsistency(station, route);
    }

    private void checkInboundConsistency(Station station, Route route) {
        RouteStation routeStation = stationRepository.getRouteStation(station, route);
        assertNotNull(routeStation,
                "On" + when + " could not find a route station for " + station.getId() + " and  " + route.getId());

        List<GraphRelationship> inbounds = getRouteStationRelationships(routeStation, GraphDirection.Incoming, transportRelationshipTypes);

        List<GraphRelationship> graphTramsIntoStation = inbounds.stream().
                filter(inbound -> inbound.isType(TransportRelationshipTypes.TRAM_GOES_TO)).toList();

        long boardingCount = inbounds.stream().
                filter(relationship -> relationship.isType(TransportRelationshipTypes.BOARD)
                        || relationship.isType(TransportRelationshipTypes.INTERCHANGE_BOARD)).count();
        // now 2 due to one route station and N platforms
        assertEquals(2, boardingCount);

        SortedSet<IdFor<Service>> graphInboundSvcIds = graphTramsIntoStation.stream().
                map(GraphRelationship::getTripId).
                map(tripId -> transportData.getTripById(tripId).getService().getId()).
                collect(Collectors.toCollection(TreeSet::new));

        Set<Trip> callingTrips =
                transportData.getRouteById(route.getId()).getTrips().stream().
                filter(trip -> trip.callsAt(station.getId())). // calls at , but not starts at because no inbound for these
                //filter(trip -> !trip.getStopCalls().getStopBySequenceNumber(trip.getSeqNumOfFirstStop()).getStation().equals(station)).
                filter(trip -> !trip.getStopCalls().getFirstStop(true).getStation().equals(station)).
                collect(Collectors.toSet());

        SortedSet<IdFor<Service>> svcIdsFromCallingTrips = callingTrips.stream().
                map(trip -> trip.getService().getId()).collect(Collectors.toCollection(TreeSet::new));

        assertEquals(svcIdsFromCallingTrips, graphInboundSvcIds);

        Set<IdFor<Trip>> graphInboundTripIds = graphTramsIntoStation.stream().
                map(GraphRelationship::getTripId).
                collect(Collectors.toSet());

        assertEquals(graphTramsIntoStation.size(), graphInboundTripIds.size()); // should have an inbound link per trip

        Set<IdFor<Trip>> tripIdsFromFile = callingTrips.stream().
                map(Trip::getId).
                collect(Collectors.toSet());

        tripIdsFromFile.removeAll(graphInboundTripIds);
        assertEquals(0, tripIdsFromFile.size());
    }

    private List<GraphRelationship> getRouteStationRelationships(RouteStation routeStation, GraphDirection graphDirection, ImmutableEnumSet<TransportRelationshipTypes> transportRelationshipTypes) {
        return GraphHelper.getRelationshipsForRouteStation(txn, routeStation, graphDirection, transportRelationshipTypes);
    }
}
