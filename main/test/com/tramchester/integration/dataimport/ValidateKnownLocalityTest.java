package com.tramchester.integration.dataimport;

import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.module.blackbird.BlackbirdModule;
import com.tramchester.ComponentContainer;
import com.tramchester.ComponentsBuilder;
import com.tramchester.config.GTFSSourceConfig;
import com.tramchester.config.RemoteDataSourceConfig;
import com.tramchester.config.TramchesterConfig;
import com.tramchester.dataimport.GetsFileModTime;
import com.tramchester.dataimport.loader.TransportDataReader;
import com.tramchester.dataimport.loader.TransportDataReaderFactory;
import com.tramchester.dataimport.loader.files.TransportDataFromFileFactory;
import com.tramchester.domain.DataSourceID;
import com.tramchester.domain.LocationSet;
import com.tramchester.domain.id.IdSet;
import com.tramchester.domain.id.ImmutableIdSet;
import com.tramchester.domain.id.StringIdFor;
import com.tramchester.domain.places.NaptanRecord;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.places.StationLocalityGroup;
import com.tramchester.geo.BoundingBox;
import com.tramchester.integration.testSupport.bus.IntegrationBusTestConfig;
import com.tramchester.repository.StationGroupsRepository;
import com.tramchester.repository.naptan.NaptanRepository;
import com.tramchester.repository.nptg.NPTGRepository;
import com.tramchester.testSupport.TestEnv;
import com.tramchester.testSupport.reference.KnownLocality;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

import static com.tramchester.testSupport.reference.KnownLocality.GreaterManchester;
import static com.tramchester.testSupport.reference.KnownLocality.LondonWestminster;
import static org.junit.jupiter.api.Assertions.*;

public class ValidateKnownLocalityTest {
    private static ComponentContainer componentContainer;
    private static TramchesterConfig config;

    private StationGroupsRepository stationGroupsRepository;
    private BoundingBox boundingBox;

    @BeforeAll
    static void onceBeforeAnyTestsRun() {
        config = new IntegrationBusTestConfig();
        componentContainer = new ComponentsBuilder().create(config, TestEnv.NoopRegisterMetrics());
        componentContainer.initialise();
    }

    @AfterAll
    static void OnceAfterAllTestsAreFinished() {
        componentContainer.close();
    }

    @BeforeEach
    void beforeEachTestRuns() {
        stationGroupsRepository = componentContainer.get(StationGroupsRepository.class);
        boundingBox = config.getBounds();
    }

    @Test
    void shouldAllBePresentInNptgData() {
        NPTGRepository nptgRepository = componentContainer.get(NPTGRepository.class);

        Set<KnownLocality> missing = Arrays.stream(KnownLocality.values()).
                filter(place -> place!=LondonWestminster). // out of bounds, not loaded
                filter(place -> !nptgRepository.hasLocality(place.getLocalityId())).
                collect(Collectors.toSet());

        assertTrue(missing.isEmpty(), "missing " + missing);

    }

    @Test
    void shouldAllBePresentInNaptanData() {
        NaptanRepository naptanRepository = componentContainer.get(NaptanRepository.class);

        Set<KnownLocality> missing = KnownLocality.GreaterManchester.stream().
                filter(place -> !naptanRepository.containsLocality(place.getLocalityId())).
                collect(Collectors.toSet());

        assertTrue(missing.isEmpty(), "missing " + missing);

    }

    @Test
    void shouldLoadKnownLocalities() {
        Set<KnownLocality> missing = KnownLocality.GreaterManchester.stream().
                filter(place -> !stationGroupsRepository.hasGroup(place.getId())).
                collect(Collectors.toSet());

        assertTrue(missing.isEmpty(), "missing " + missing);
    }

    @Test
    void shouldBeInBounds() {
        Set<StationLocalityGroup> knownLocations = GreaterManchester.stream().
                map(place -> place.from(stationGroupsRepository)).
                filter(Objects::nonNull).
                collect(Collectors.toSet());

        assertEquals(GreaterManchester.size(), knownLocations.size());

        Set<StationLocalityGroup> outOfBounds = knownLocations.stream().
                filter(place -> !boundingBox.contained(place.getLatLong())).
                collect(Collectors.toSet());

        assertTrue(outOfBounds.isEmpty(), "out of bounds " + outOfBounds);
    }

    @Test
    void shouldHaveStationsWithinBounds() {
        Map<KnownLocality, ImmutableIdSet<Station>> outOfBounds = new HashMap<>();
        for(KnownLocality knownLocality : KnownLocality.GreaterManchester) {
            StationLocalityGroup stationGroup = knownLocality.from(stationGroupsRepository);

            assertNotNull(stationGroup,"Did not find " + knownLocality);

            LocationSet<Station> contained = stationGroup.getAllContained();
            ImmutableIdSet<Station> outside = contained.stream().
                    filter(station -> !boundingBox.contained(station.getLatLong())).
                    collect(IdSet.collector());
            if (!outside.isEmpty()) {
                outOfBounds.put(knownLocality, outside);
            }
        }
        assertTrue(outOfBounds.isEmpty(), "Have out of bounds " + outOfBounds);
    }

    @Test
    void shouldHaveStationsInGroups() {

        StationGroupsRepository stationGroupsRepository = componentContainer.get(StationGroupsRepository.class);

        Set<KnownLocality> missing = GreaterManchester.stream().
                filter(knownLocality -> !stationGroupsRepository.hasGroup(knownLocality.getId())).
                collect(Collectors.toSet());

        assertEquals(Collections.emptySet(), missing);
    }

    @Test
    void shouldHaveAtLeastOneStationInKnowLocality() {

        GreaterManchester.forEach(knowLocality -> {
            assertTrue(stationGroupsRepository.hasGroup(knowLocality.getId()), "Missing " + knowLocality);
            StationLocalityGroup group = knowLocality.from(stationGroupsRepository);
            assertTrue(group.getAllContained().size()>1, "not enough stations for " + group);
        });
    }

    @Test
    void shouldHaveExpectedStationsLoadedForLocalities() {
        final NaptanRepository naptanRepository = componentContainer.get(NaptanRepository.class);

        final TransportDataReader reader = getDataReader(DataSourceID.tfgm);

        // need to filter out stations that are REALLY missing from the source data, to avoid false positives
        final IdSet<Station> allIds = reader.getStops().
                map(stopData -> Station.createId(stopData.getCode())).
                collect(IdSet.idCollector());

        assertFalse(allIds.isEmpty(), "validate");

        Map<KnownLocality, ImmutableIdSet<Station>> results = new HashMap<>();
        GreaterManchester.forEach(knowLocality -> {
            StationLocalityGroup group = knowLocality.from(stationGroupsRepository);

            assertNotNull(group, "did from find " + knowLocality);

            Set<NaptanRecord> records = naptanRepository.getRecordsForLocality(group.getLocalityId());

            final IdSet<Station> fromGroup = group.getAllContained().stream().collect(IdSet.collector());

            final ImmutableIdSet<Station> actoCodesFromNaptanAlsoInStops = records.stream().
                    map(NaptanRecord::getId).
                    map(id -> StringIdFor.convert(id, Station.class)).
                    filter(allIds::contains).
                    collect(IdSet.idCollector());

            assertFalse(actoCodesFromNaptanAlsoInStops.isEmpty(), "validate");

            final ImmutableIdSet<Station> inNaptanOnly = actoCodesFromNaptanAlsoInStops.stream().
                    filter(code -> !fromGroup.contains(code)).
                    collect(IdSet.idCollector());

            if (!inNaptanOnly.isEmpty()) {
                results.put(knowLocality, inNaptanOnly);
            }
        });

        assertTrue(results.isEmpty(), "got mismatches " + results);
    }

    public TransportDataReader getDataReader(final DataSourceID dataSourceID) {

        final GetsFileModTime getsFileModTime = componentContainer.get(GetsFileModTime.class);

        final List<GTFSSourceConfig> configs = config.getGtfsSourceConfig();
        final Optional<GTFSSourceConfig> findConfig = configs.stream().filter(config -> config.getDataSourceId() == dataSourceID).findFirst();
        assertFalse(findConfig.isEmpty());

        final GTFSSourceConfig sourceConfig = findConfig.get();

        CsvMapper mapper = CsvMapper.builder().
                addModule(new BlackbirdModule()).
                build();

        final RemoteDataSourceConfig dataRemoteSourceConfig = config.getDataRemoteSourceConfig(dataSourceID);
        final Path dataLoadLocation = dataRemoteSourceConfig.getDataPath();

        final TransportDataFromFileFactory factory = new TransportDataFromFileFactory(dataLoadLocation, mapper);
        final TransportDataReaderFactory.GetModTimeFor getModTimeFor = new TransportDataReaderFactory.GetModTimeFor(dataRemoteSourceConfig, getsFileModTime);

        return  new TransportDataReader(factory, sourceConfig, getModTimeFor);
    }
}
