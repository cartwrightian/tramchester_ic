package com.tramchester.domain.places;

import com.tramchester.domain.*;
import com.tramchester.domain.id.HasId;
import com.tramchester.domain.id.IdFor;
import com.tramchester.geo.HasGridPosition;
import com.tramchester.geo.HasLatLong;

import java.util.Set;

public interface Location<TYPE extends Location<TYPE>> extends HasGridPosition, HasLatLong, HasTransportModes,
        GraphProperty, HasGraphLabel, CoreDomain , HasId<TYPE>, HasRoutes {

    String getName();

    IdFor<NPTGLocality> getLocalityId();

    boolean hasPlatforms();

    Set<Platform> getPlatforms();

    LocationType getLocationType();

    DataSourceID getDataSourceID();

    boolean hasPickup();

    boolean hasDropoff();

    // can be used as a part of a journey, see also closed stations which are temporary changes
    boolean isActive();

    // marked as an interchange in the source data
    boolean isMarkedInterchange();

    LocationId getLocationId();

    boolean containsOthers();

    LocationSet<Station> getAllContained();
}
