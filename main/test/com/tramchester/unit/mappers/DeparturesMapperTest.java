package com.tramchester.unit.mappers;

import com.tramchester.domain.Agency;
import com.tramchester.domain.DestinationAndCallingPoints;
import com.tramchester.domain.id.IdFor;
import com.tramchester.domain.id.IdSet;
import com.tramchester.domain.id.ImmutableIdSet;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.reference.TransportMode;
import com.tramchester.domain.time.TramTime;
import com.tramchester.livedata.domain.DTO.DepartureDTO;
import com.tramchester.livedata.domain.liveUpdates.Carriages;
import com.tramchester.livedata.domain.liveUpdates.TravelStatus;
import com.tramchester.livedata.domain.liveUpdates.UpcomingDeparture;
import com.tramchester.livedata.mappers.DeparturesMapper;
import com.tramchester.livedata.mappers.MapJourneyDTOToStations;
import com.tramchester.mappers.MatchDeparturesToJourneyDestination;
import com.tramchester.testSupport.TestEnv;
import org.easymock.EasyMock;
import org.easymock.EasyMockSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;

import static com.tramchester.testSupport.reference.TramStations.*;
import static org.junit.jupiter.api.Assertions.*;

class DeparturesMapperTest extends EasyMockSupport {

    private DeparturesMapper mapper;
    private LocalDateTime lastUpdated;
    private Station displayLocation;
    private final Agency agency = TestEnv.MetAgency();
    private final TransportMode mode = TransportMode.Tram;
    private MatchDeparturesToJourneyDestination matchLiveTramToJourneyDestination;
    private MapJourneyDTOToStations mapJourneyDTOToStations;

    @BeforeEach
    void beforeEachTestRuns() {
        lastUpdated = TestEnv.LocalNow();
        matchLiveTramToJourneyDestination = createMock(MatchDeparturesToJourneyDestination.class);
        mapJourneyDTOToStations = createMock(MapJourneyDTOToStations.class);
        mapper = new DeparturesMapper(matchLiveTramToJourneyDestination);
        displayLocation = Bury.fake();
    }

    @Test
    void shouldMapToDTOCorrectly() {
        TramTime when = TramTime.of(10, 41);

        Collection<UpcomingDeparture> dueTrams = Collections.singletonList(
                new UpcomingDeparture(lastUpdated.toLocalDate(), displayLocation, PiccadillyGardens.fake(),
                        TravelStatus.Due, when, Carriages.Single, agency, mode));

        replayAll();
        Set<DepartureDTO> results = mapper.mapToDTO(dueTrams, lastUpdated);
        verifyAll();

        List<DepartureDTO> list = new LinkedList<>(results);

        assertEquals(1, list.size());
        DepartureDTO departureDTO = list.getFirst();
        assertEquals(PiccadillyGardens.getIdForDTO(), departureDTO.getDestinationId());
        assertEquals(TravelStatus.Due, departureDTO.getStatus());
        assertEquals(Bury.getIdForDTO(), departureDTO.getFrom().getId());

        assertEquals(when.asLocalTime(), departureDTO.getDueTime().toLocalTime());
        assertEquals(lastUpdated.toLocalDate(), departureDTO.getDueTime().toLocalDate());

        assertEquals(Carriages.Single, departureDTO.getCarriages());

        assertFalse(departureDTO.getMatchesJourney());

    }

    @Test
    void shouldMapToDTOCorrectlyWhenJourneyDestPresentMatches() {
        TramTime when = TramTime.of(10, 41);

        UpcomingDeparture dueTram = new UpcomingDeparture(lastUpdated.toLocalDate(), displayLocation, PiccadillyGardens.fake(),
                TravelStatus.Due, when, Carriages.Single, agency, mode);
        List<UpcomingDeparture> dueTrams = Collections.singletonList(dueTram);

        IdFor<Station> finalStation = PiccadillyGardens.getId();
        IdSet<Station> changeStations = IdSet.emptySet();
        DestinationAndCallingPoints destAndCalling = new DestinationAndCallingPoints(finalStation, changeStations);


        EasyMock.expect(matchLiveTramToJourneyDestination.matchesJourneyDestination(dueTram, destAndCalling)).andReturn(true);

        replayAll();
        Set<DepartureDTO> results = mapper.createDepDTOForJourneys(dueTrams, lastUpdated, destAndCalling);
        verifyAll();

        List<DepartureDTO> list = new LinkedList<>(results);

        assertEquals(1, list.size());
        DepartureDTO departureDTO = list.getFirst();
        assertTrue(departureDTO.getMatchesJourney());
    }

    @Test
    void shouldMapToDTOCorrectlyWhenJourneyPresentDestNoMatch() {
        TramTime when = TramTime.of(10, 41);

        UpcomingDeparture dueTram = new UpcomingDeparture(lastUpdated.toLocalDate(), displayLocation, PiccadillyGardens.fake(),
                TravelStatus.Due, when, Carriages.Single, agency, mode);
        Collection<UpcomingDeparture> dueTrams = Collections.singletonList(dueTram);

        ImmutableIdSet<Station> changeStations = IdSet.singleton(Victoria.getId());
        IdFor<Station> finalStation = Bury.getId();

        DestinationAndCallingPoints destAndCalling = new DestinationAndCallingPoints(finalStation, changeStations);


        EasyMock.expect(matchLiveTramToJourneyDestination.matchesJourneyDestination(dueTram, destAndCalling)).andReturn(false);

        replayAll();
        Set<DepartureDTO> results = mapper.createDepDTOForJourneys(dueTrams, lastUpdated, destAndCalling);
        verifyAll();

        List<DepartureDTO> list = new LinkedList<>(results);

        assertEquals(1, list.size());
        DepartureDTO departureDTO = list.getFirst();
        assertFalse(departureDTO.getMatchesJourney());
    }

    @Test
    void shouldHandleCrossingMidnight() {
        TramTime when = TramTime.of(23,58).plusMinutes(9);

        Collection<UpcomingDeparture> dueTrams = Collections.singletonList(
                new UpcomingDeparture(lastUpdated.toLocalDate(), displayLocation, PiccadillyGardens.fake(),
                        TravelStatus.Due, when, Carriages.Single, agency, mode));

        replayAll();
        Set<DepartureDTO> results = mapper.mapToDTO(dueTrams, lastUpdated);
        verifyAll();

        List<DepartureDTO> list = new LinkedList<>(results);

        assertEquals(1, list.size());
        DepartureDTO departureDTO = list.getFirst();
        LocalDateTime result = departureDTO.getDueTime();

        assertEquals(LocalTime.of(0,7), result.toLocalTime());
        assertEquals(lastUpdated.plusDays(1).toLocalDate(), result.toLocalDate());
    }

}
