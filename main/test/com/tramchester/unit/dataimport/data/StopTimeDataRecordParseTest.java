package com.tramchester.unit.dataimport.data;

import com.tramchester.dataimport.data.StopTimeDataRecord;
import com.tramchester.unit.dataimport.ParserTestCSVHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StopTimeDataRecordParseTest extends ParserTestCSVHelper<StopTimeDataRecord> {

    @BeforeEach
    void beforeEachTestRuns() {
        String header = "trip_id,arrival_time,departure_time,stop_id,stop_sequence,stop_headsign,pickup_type,drop_off_type,shape_dist_traveled,timepoint";
        super.before(StopTimeDataRecord.class, header);
    }

    @Test
    void shouldParseStop() {
        String stop = "1679_1,06:41:00,06:42:00,103701,1,,0,1,";
                //"Trip000001,06:41:00,06:41:00,9400ZZMAABM1,0001,0,1";

        StopTimeDataRecord stopTimeData = parse(stop);

        assertEquals("1679_1", stopTimeData.tripId());
        assertEquals("06:41:00", stopTimeData.arrivalTime());
        assertEquals("06:42:00", stopTimeData.departureTime());
        assertEquals("103701", stopTimeData.stopId());
        assertEquals(1, stopTimeData.stopSequence());
        assertEquals("0", stopTimeData.pickupType());
        assertEquals("1", stopTimeData.dropOffType());

        assertTrue(stopTimeData.isValid());
    }

    @Test
    void shouldDealWithBadStopTimeData() {
        String stop = "3430_51,,,141053,28,,0,0,,0";

        StopTimeDataRecord stopTimeData = parse(stop);

        assertFalse(stopTimeData.isValid());
    }

}