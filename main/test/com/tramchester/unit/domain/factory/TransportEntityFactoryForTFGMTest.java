package com.tramchester.unit.domain.factory;

import com.tramchester.dataimport.data.StopData;
import com.tramchester.dataimport.data.StopTimeData;
import com.tramchester.dataimport.data.StopTimeDataRecord;
import com.tramchester.domain.MutablePlatform;
import com.tramchester.domain.Platform;
import com.tramchester.domain.factory.TransportEntityFactoryForTFGM;
import com.tramchester.domain.id.IdFor;
import com.tramchester.domain.id.PlatformId;
import com.tramchester.domain.places.Station;
import com.tramchester.repository.naptan.NaptanRepository;
import com.tramchester.testSupport.reference.TramStations;
import org.easymock.EasyMock;
import org.easymock.EasyMockSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TransportEntityFactoryForTFGMTest extends EasyMockSupport {

    private TransportEntityFactoryForTFGM entityFactory;

    @BeforeEach
    void onceBeforeEachTestRuns() {
        NaptanRepository naptanRepository = createMock(NaptanRepository.class);
        EasyMock.expect(naptanRepository.isEnabled()).andStubReturn(false);
        entityFactory = new TransportEntityFactoryForTFGM(naptanRepository);
    }

    @Test
    void testShouldFormIdByRemovingPlatformForTramStopIfRequired() {
        //entityFactory.getPlatformId()
        assertEquals(Station.createId("9400ZZid"),
                entityFactory.createStationIdAndPlatformId(createStopData("123", "9400ZZid1")));

        assertEquals(Station.createId("9400XXid1"),
                entityFactory.createStationIdAndPlatformId(createStopData("123", "9400XXid1")));

    }

    private StopData createStopData(String stopId, String code) {
        return new StopData(stopId, code, 1D, 2D, "name");
    }

//    @Test
//    void shouldRemoveStationFromPlatformNumberIfPresent() {
//        IdFor<Station> stationId = TramStations.ImperialWarMuseum.getId();
//        final String actoCode = "9400ZZMAIWM1";
//        PlatformId platformId = entityFactory.getPlatformIdFromActo(actoCode);
//
//        assertEquals("1", platformId.getNumber());
//    }
//
//    @Test
//    void shouldNotRemoveStationFromPlatformNumberIfNoMatch() {
//        IdFor<Station> stationId = TramStations.ImperialWarMuseum.getId();
//        String platformNumber = "42";
//        PlatformId platformId = entityFactory.getPlatformIdFrom(platformNumber);
//
//        assertEquals("42", platformId.getNumber());
//    }
//
//    @Test
//    void shouldRemoveNumericPlatformId() {
//        IdFor<Station> result = entityFactory.getStationIdFromActo("9400ZZMASTP1");
//        assertEquals(TramStations.StPetersSquare.getId(), result);
//    }
//
//    @Test
//    void shouldDealWithSaleWithoutPlatform() {
//        IdFor<Station> result = entityFactory.getStationIdFromActo("9400ZZMASLE");
//        assertEquals(TramStations.Sale.getId(), result);
//    }

    @Test
    void shouldHandlePlatformNumbers() {
        TramStations sale = TramStations.Sale;

        StopData stopData = new StopData("12345", sale.getRawId()+"1", sale.getLatLong().getLat(),
                sale.getLatLong().getLon(), sale.getName());

        replayAll();
        entityFactory.createFrom(stopData);
        Optional<MutablePlatform> result = entityFactory.maybeCreatePlatform(stopData, sale.fake());
        verifyAll();

        assertTrue(result.isPresent());

        Platform platformId = result.get();
        assertEquals("1", platformId.getPlatformNumber());
    }

    @Disabled("now throw instead of creating a new platform")
    @Test
    void shouldHandleMissingPlatformNumbers() {
        TramStations sale = TramStations.Sale;
        String underlyingId = "12345";
        StopData stopData = new StopData(underlyingId, sale.getRawId(), sale.getLatLong().getLat(),
                sale.getLatLong().getLon(), sale.getName());
//        StopTimeData stopTimeData = new StopTimeData("tripXYZ", "09:31", "09:35",
//                underlyingId, 4, GTFSPickupDropoffType.Regular.name(), GTFSPickupDropoffType.Regular.name());
        StopTimeDataRecord record = new StopTimeDataRecord("tripXYZ", "09:31", "09:35",
                underlyingId, 4, "1","1");
        StopTimeData stopTimeData = new StopTimeData(record);

        replayAll();
        final IdFor<Station> createdId = entityFactory.createFrom(stopData);
        assertEquals(sale.getId(), createdId);

        Optional<MutablePlatform> result = entityFactory.maybeCreatePlatform(stopData, sale.fake());
        PlatformId subsequentCreate = entityFactory.getPlatformId(stopTimeData);
        verifyAll();

        assertTrue(result.isPresent());

        Platform platform = result.get();
        assertEquals("unknown", platform.getPlatformNumber());

        assertEquals(platform.getId(), subsequentCreate);
    }
}
