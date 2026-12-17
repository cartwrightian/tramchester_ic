package com.tramchester.dataimport.data;

import com.tramchester.domain.reference.GTFSPickupDropoffType;
import com.tramchester.domain.time.TramTime;

public class StopTimeData {


    private final TramTime arrivalTime;
    private final TramTime departureTime;
    private final StopTimeDataRecord stopTimeDataRecord;
    private final GTFSPickupDropoffType pickupType;
    private final GTFSPickupDropoffType dropOffType;

    public StopTimeData(final StopTimeDataRecord stopTimeDataRecord) {
        this.stopTimeDataRecord = stopTimeDataRecord;
        this.arrivalTime = TramTime.parse(padIfNeeded(stopTimeDataRecord.arrivalTime()));
        this.departureTime = TramTime.parse(padIfNeeded(stopTimeDataRecord.departureTime()));
        this.pickupType = getPickUpDropoffType(stopTimeDataRecord.pickupType());
        this.dropOffType = getPickUpDropoffType(stopTimeDataRecord.dropOffType());
    }

    private static GTFSPickupDropoffType getPickUpDropoffType(final String text) {
        if (text==null) {
            return GTFSPickupDropoffType.None;
        } else {
            return GTFSPickupDropoffType.fromString(text);
        }
    }

    private static String padIfNeeded(final String text) {
        final int indexOfFirstDivider = text.indexOf(':');
        if (indexOfFirstDivider==2) {
            return text;
        }
        if (indexOfFirstDivider==1) {
            return "0"+text;
        }
        return text;
    }

    public String getTripId() {
        return stopTimeDataRecord.tripId();
    }

    public TramTime getArrivalTime() {
        return arrivalTime;
    }

    public TramTime getDepartureTime() {
        return departureTime;
    }

    public String getStopId() {
        return stopTimeDataRecord.stopId();
    }

    public int getStopSequence() {
        return stopTimeDataRecord.stopSequence();
    }

    public GTFSPickupDropoffType getPickupType() {
        return pickupType;
    }

    public GTFSPickupDropoffType getDropOffType() {
        return dropOffType;
    }

    public boolean isValid() {
        return departureTime.isValid() && arrivalTime.isValid();
    }
}
