package com.tramchester.unit.dataimport.data;

import com.tramchester.dataimport.data.StopTimeData;
import com.tramchester.dataimport.data.StopTimeDataRecord;
import com.tramchester.domain.reference.GTFSPickupDropoffType;
import com.tramchester.domain.time.TramTime;
import com.tramchester.unit.dataimport.ParserTestCSVHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StopTimeDataParseTest extends ParserTestCSVHelper<StopTimeDataRecord> {

    @BeforeEach
    void beforeEachTestRuns() {
        String header = "trip_id,arrival_time,departure_time,stop_id,stop_sequence,stop_headsign,pickup_type,drop_off_type,shape_dist_traveled,timepoint";
        super.before(StopTimeDataRecord.class, header);
    }

    @Test
    void shouldParseStop() {
        String stop = "1679_1,06:41:00,06:42:00,103701,1,,0,1,";
                //"Trip000001,06:41:00,06:41:00,9400ZZMAABM1,0001,0,1";

        StopTimeData stopTimeData = parseStop(stop);

        assertEquals("1679_1", stopTimeData.getTripId());
        assertEquals(TramTime.of(6, 41), stopTimeData.getArrivalTime());
        assertEquals(TramTime.of(6, 42), stopTimeData.getDepartureTime());
        assertEquals("103701", stopTimeData.getStopId());
        assertEquals(1, stopTimeData.getStopSequence());
        assertEquals(GTFSPickupDropoffType.Regular, stopTimeData.getPickupType());
        assertEquals(GTFSPickupDropoffType.None, stopTimeData.getDropOffType());

        assertTrue(stopTimeData.isValid());
    }

    @Test
    void shouldParseStopSingleDigitHour() {
        // this occurs often in tgfm data
        String stop = "1679_1,6:41:00,6:42:00,103701,1,,0,1,";

        StopTimeData stopTimeData = parseStop(stop);

        assertEquals("1679_1", stopTimeData.getTripId());
        assertEquals(TramTime.of(6, 41), stopTimeData.getArrivalTime());
        assertEquals(TramTime.of(6, 42), stopTimeData.getDepartureTime());
        assertEquals("103701", stopTimeData.getStopId());
        assertEquals(1, stopTimeData.getStopSequence());

        assertTrue(stopTimeData.isValid());

    }

    @Test
    void shouldParseButReturnInvalidIfArrivalTimeIsInvalid() {
        String stop = "Trip000001,12:99:00,6:42:00,9400ZZMAABM1,0001,0,1";

        StopTimeData stopTimeData = parseStop(stop);

        assertFalse(stopTimeData.isValid());
    }

    @Test
    void shouldParseButReturnInvalidIfDepartureTimeIsInvalid() {
        String stop = "Trip000001,12:09:00,88:42:00,9400ZZMAABM1,0001,0,1";

        StopTimeData stopTimeData = parseStop(stop);

        assertFalse(stopTimeData.isValid());
    }

    @Test
    void shouldCopeWith24TimeFormatInData() {
        String stop = "Trip000001,24:00:00,24:00:00,9400ZZMAABM1,0001,0,1";

        StopTimeData stopTimeData = parseStop(stop);

        assertEquals(stopTimeData.getArrivalTime() , TramTime.nextDay(0,0));
        assertEquals(stopTimeData.getDepartureTime() , TramTime.nextDay(0,0));

        assertTrue(stopTimeData.isValid());

    }

    @Test
    void shouldCopeWith25TimeFormatInData() {
        String stop = "Trip000001,25:05:00,25:07:00,9400ZZMAABM1,0001,0,1";

        StopTimeData stopTimeData = parseStop(stop);

        assertEquals(stopTimeData.getArrivalTime() , TramTime.nextDay(1,5));
        assertEquals(stopTimeData.getDepartureTime() , TramTime.nextDay(1,7));

        assertTrue(stopTimeData.isValid());

    }

    @Test
    void shouldDealWithBadStopTimeData() {
        String stop = "3430_51,,,141053,28,,0,0,,0";

        StopTimeData stopTimeData = parseStop(stop);

        assertFalse(stopTimeData.isValid());
    }

    private StopTimeData parseStop(String stop) {
        StopTimeDataRecord record = parse(stop);
        return new StopTimeData(record);
    }

}