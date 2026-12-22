package com.tramchester.domain;

import com.tramchester.domain.id.IdFor;
import com.tramchester.domain.id.InvalidId;
import com.tramchester.domain.id.StringIdFor;
import com.tramchester.domain.places.Location;
import com.tramchester.domain.places.Station;

public interface Platform extends GraphProperty, CoreDomain, Location<Platform>, HasGraphLabel {

    static IdFor<Platform> InvalidId() {
        return new InvalidId<>(Platform.class);
    }

    /***
     * NOTE: Usually want to use PlatFormId which implements IdFor<Platform>
     *     but in some cases (i.e. live data lookup) we just have the plain acto code
     * @param actoCode For example 9400ZZMATRA1
     * @return a platform id
     */
    static IdFor<Platform> createId(String actoCode) {
        return StringIdFor.createId(actoCode, Platform.class);
    }

    String getPlatformNumber();

    Station getStation();

}
