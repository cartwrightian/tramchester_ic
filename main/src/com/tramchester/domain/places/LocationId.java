package com.tramchester.domain.places;

import com.tramchester.domain.id.IdFor;

import java.util.Objects;

/***
 * Facade around IdFor<T> to assist with handling of scenarios when we need to a handle different types of locations
 */
public class LocationId {

    private final IdFor<?> theId;
    private final LocationType locationType;

    private <S extends Location<S>> LocationId(final IdFor<S> id) {
        this(id, LocationType.getFor(id));
    }

    private LocationId(final IdFor<?> theId, final LocationType locationType) {
        this.theId = theId;
        this.locationType = locationType;
    }

    public static <S extends Location<S>> LocationId wrap(final IdFor<S> baseId) {
        return new LocationId(baseId);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        LocationId that = (LocationId) o;
        return Objects.equals(theId, that.theId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(theId);
    }

    @Override
    public String toString() {
        return "LocationId{" +
                "theId=" + theId +
                '}';
    }

    //@Override
    public IdFor<?> getId() {
        return theId;
    }

    public boolean isValid() {
        return theId.isValid();
    }

    public LocationType getLocationType() {
        return locationType;
    }

    public Class<?> getDomainType() {
        return theId.getDomainType();
    }

    public <S extends Location<S>> LocationId copy() {
        return new LocationId(this.theId, this.locationType);
    }
}
