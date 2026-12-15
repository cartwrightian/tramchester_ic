package com.tramchester.integration.repository;

import com.tramchester.ComponentContainer;
import com.tramchester.ComponentsBuilder;
import com.tramchester.domain.Route;
import com.tramchester.domain.Service;
import com.tramchester.domain.dates.DateRange;
import com.tramchester.domain.dates.TramDate;
import com.tramchester.domain.id.HasId;
import com.tramchester.domain.id.IdFor;
import com.tramchester.domain.input.Trip;
import com.tramchester.domain.time.CrossesDay;
import com.tramchester.domain.time.TramTime;
import com.tramchester.integration.testSupport.tram.IntegrationTramTestConfig;
import com.tramchester.repository.RunningRoutesAndServices;
import com.tramchester.repository.TransportData;
import com.tramchester.testSupport.TestEnv;
import com.tramchester.testSupport.TramRouteHelper;
import com.tramchester.testSupport.UpcomingDates;
import org.junit.jupiter.api.*;

import java.time.DayOfWeek;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static com.tramchester.domain.reference.TFGMRouteNames.Pink;
import static java.time.DayOfWeek.*;
import static org.junit.jupiter.api.Assertions.*;

public class RunningRoutesAndServicesTest {

    private static ComponentContainer componentContainer;
    private static IntegrationTramTestConfig config;
    private TransportData transportData;
    private RunningRoutesAndServices runningRoutesAndServices;
    private TramRouteHelper helper;

    @BeforeAll
    static void onceBeforeAnyTestsRun() {
        config = new IntegrationTramTestConfig();
        componentContainer = new ComponentsBuilder().create(config, TestEnv.NoopRegisterMetrics());
        componentContainer.initialise();
    }

    @AfterAll
    static void OnceAfterAllTestsAreFinished() {
        componentContainer.close();
    }

    @BeforeEach
    void beforeEachTestRuns() {
        transportData = componentContainer.get(TransportData.class);
        runningRoutesAndServices = componentContainer.get(RunningRoutesAndServices.class);
        helper = new TramRouteHelper(componentContainer);
    }

    @Test
    void shouldHaveTripsAndRoutesThatCrossIntoNextDay() {

        Set<Trip> tripsIntoNextDay = transportData.getTrips().stream().filter(Trip::intoNextDay).collect(Collectors.toSet());

        assertFalse(tripsIntoNextDay.isEmpty());

        Set<Route> routesFromTrips = tripsIntoNextDay.stream().map(Trip::getRoute).collect(Collectors.toSet());
        assertFalse(routesFromTrips.isEmpty());

        Set<Route> routesIntoNextDay = transportData.getRoutes().stream().filter(Route::intoNextDay).collect(Collectors.toSet());
        assertEquals(routesFromTrips, routesIntoNextDay);
    }

    @Test
    void shouldHaveServicesThatCrossIntoNextDay() {
        assertTrue(transportData.getServices().stream().anyMatch(CrossesDay::intoNextDay));
    }

    @Test
    void shouldConsiderServicesFromDayBeforeIfTheyAreStillRunningTheFollowingDay() {
        TramDate when = TestEnv.testDay(); // probably going to fail during Christmas period?

        // FIRST id a service that has trips into the following day
        Set<Trip> tripsIntoNextDay = transportData.getTrips().stream().
                filter(trip -> trip.serviceOperatesOn(when)).
                filter(Trip::intoNextDay).
                collect(Collectors.toSet());

        assertFalse(tripsIntoNextDay.isEmpty(), "sanity check");

        TramTime earliestTime = tripsIntoNextDay.stream().map(Trip::arrivalTime).filter(TramTime::isNextDay).min(TramTime::compareTo).orElseThrow();
        TramTime latestTime = tripsIntoNextDay.stream().map(Trip::arrivalTime).filter(TramTime::isNextDay).max(TramTime::compareTo).orElseThrow();

        // find the services from the trips
        Set<Service> servicesIntoNextDay = tripsIntoNextDay.stream().map(Trip::getService).collect(Collectors.toSet());

        // ensure checking for a service that crosses into following day works as expected
        RunningRoutesAndServices.FilterForDate filter = runningRoutesAndServices.getFor(when, config.getTransportModesImmutable());

        Set<Service> fromPreviousDay = servicesIntoNextDay.stream().
                filter(service -> filter.isServiceRunningByTime(service.getId(), earliestTime, 15)).
                collect(Collectors.toSet());

        assertFalse(fromPreviousDay.isEmpty(), "no services from previous day from %s for %s time %s -> %s".
                formatted(HasId.asIds(servicesIntoNextDay), when, earliestTime, latestTime));
    }

    @Disabled("unreliable, replaced")
    @Test
    void shouldConsiderServicesFromDayBeforeIfTheyAreStillRunningTheFollowingDayOLD() {

        List<Route> intoNextDay = transportData.getRoutes().stream().
                filter(CrossesDay::intoNextDay).
                filter(this::threeConsecDays).
                toList();
        assertFalse(intoNextDay.isEmpty(), "failed to find any route operating on three consecutive week days");

        Route route = intoNextDay.getFirst();

        TramDate when = getMiddleOfThreeConsec(route);
        assertNotNull(when, "failed to find any route operating on three consecutive dates");

        RunningRoutesAndServices.FilterForDate filter = runningRoutesAndServices.getFor(when, config.getTransportModesImmutable());

        IdFor<Route> routeId = route.getId();

        assertTrue(filter.isRouteRunning(routeId, false));
        assertTrue(filter.isRouteRunning(routeId, true), route.getName() + " is not running the day after " + when);

        Set<Service> services = route.getServices();

        TramDate previousDay = when.minusDays(1);

        Set<Service> allPreviousDay = services.stream().
                filter(service -> service.getCalendar().operatesOn(previousDay)).collect(Collectors.toSet());
        assertFalse(allPreviousDay.isEmpty());

        // actually checking for a service that crosses into following day
        Set<Service> fromPreviousDay = allPreviousDay.stream().
                filter(service -> filter.isServiceRunningByTime(service.getId(), TramTime.of(0, 0), 25)).
                collect(Collectors.toSet());

        assertFalse(fromPreviousDay.isEmpty(), "no services from previous day " + HasId.asIds(allPreviousDay)
                + " for route " + routeId + " of routes " + HasId.asIds(intoNextDay));

    }

    private TramDate getMiddleOfThreeConsec(final Route route) {
        final DateRange range = route.getDateRange();
        TramDate date = range.getStartDate();
        while (range.contains(date)) {
            final TramDate followingDay = date.plusDays(1);
            if (route.isAvailableOn(date) && route.isAvailableOn(followingDay) && route.isAvailableOn(followingDay.plusDays(1))) {
                return followingDay;
            }
            date = followingDay;
        }
        return null;
    }

    private boolean threeConsecDays(final Route route) {
        DateRange dateRange = route.getDateRange();
        return dateRange.stream().anyMatch(date ->
                route.isAvailableOn(date) &&
                route.isAvailableOn(date.plusDays(1)) &&
                route.isAvailableOn(date.plusDays(2)));
    }

    @Test
    void shouldConsiderRoutesFromDayBeforeIfTheyAreStillRunningTheFollowingDay() {
        TramDate when = UpcomingDates.testDay().plusDays(1);
        TramDate previousDay = when.minusDays(1);

        while (when.isChristmasPeriod() || previousDay.isChristmasPeriod()) {
            when = when.plusWeeks(1);
            previousDay = when.minusDays(1);
        }

        RunningRoutesAndServices.FilterForDate filter = runningRoutesAndServices.getFor(when, config.getTransportModesImmutable());

        Route route = helper.getOneRoute(Pink, previousDay);

        assertTrue(filter.isRouteRunning(route.getId(), false));
        assertTrue(filter.isRouteRunning(route.getId(), true));

    }

    @Test
    void shouldTakeAccountOfCrossingIntoNextDayForRunningServices() {

        TramDate monday = UpcomingDates.nextMonday();
        DateRange dateRange;
        do {
            dateRange = DateRange.of(monday.plusDays(1), monday.plusDays(4));
            monday = monday.plusWeeks(1);
        } while (UpcomingDates.christmasPeriod(dateRange));
        final TramDate tuesdayDate = dateRange.getStartDate();
        final TramDate fridayDate = dateRange.getEndDate();

        assertEquals(TUESDAY, tuesdayDate.getDayOfWeek(), "sanity check failed");
        assertEquals(FRIDAY, fridayDate.getDayOfWeek(), "sanity check failed");

        final Set<Service> weekdayServices = transportData.getServices().stream().
                filter(service -> operatesOnDays(service, EnumSet.of(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY))).
                collect(Collectors.toSet());
        assertFalse(weekdayServices.isEmpty(), "no weekday services?");

        Set<DateRange> ranges = weekdayServices.stream().map(service -> service.getCalendar().getDateRange()).collect(Collectors.toSet());

        // start of the range for services
        TramDate weekdayServicesBegin = ranges.stream().
                map(DateRange::getStartDate).
                min(TramDate::compareTo).orElse(null);

        // end of the range for services
        TramDate weekdayServicesEnd = ranges.stream().
                map(DateRange::getEndDate).
                max(TramDate::compareTo).orElse(null);

        // a range capturing all the dates for the weekday services
        DateRange weekdayDateRange = new DateRange(weekdayServicesBegin, weekdayServicesEnd);

        // double check contains range does contain next tuesday & friday
        assertTrue(weekdayDateRange.contains(tuesdayDate), weekdayDateRange + " not contain " + tuesdayDate);
        assertTrue(weekdayDateRange.contains(fridayDate), weekdayDateRange + " not contain " + fridayDate);

        // services operating on tuesday (TODO what is this: and on nextTuesday)
        List<Service> tuesdayServices = weekdayServices.stream().
                //filter(service -> service.getCalendar().getDateRange().contains(tuesdayDate)).
                filter(service -> service.getCalendar().getDateRange().contains(tuesdayDate)).toList();

        assertFalse(tuesdayServices.isEmpty(), "found no weekday services for " + tuesdayDate);

        // weekday services on Tuesday also running Friday
        RunningRoutesAndServices.FilterForDate filterForNextFriday = runningRoutesAndServices.getFor(fridayDate, config.getTransportModesImmutable());
        Set<Service> weekdayFiltered = weekdayServices.stream().
                filter(svc -> filterForNextFriday.isServiceRunningByDate(svc.getId(), false))
                .collect(Collectors.toSet());

        assertFalse(weekdayFiltered.isEmpty(), "Filter " + filterForNextFriday + " matched none of "
                + HasId.asIds(tuesdayServices) + " tuesday: " + tuesdayDate + " fridayDate: " + fridayDate);

        // services operating on a Saturday within this range
        List<Service> saturdayServices = transportData.getServices().stream().
                filter(service -> operatesOnDays(service, EnumSet.of(SATURDAY))).
                filter(service -> weekdayDateRange.overlapsWith(service.getCalendar().getDateRange())).
                collect(Collectors.toList());
        assertFalse(saturdayServices.isEmpty(), weekdayDateRange.toString());

        // saturday services should pass the friday filter with the next day enabled
        Set<Service> matchingForSaturday = saturdayServices.stream().
                filter(service -> filterForNextFriday.isServiceRunningByDate(service.getId(), true)).
                collect(Collectors.toSet());

        // Most likely reason for fail here is a route switch over on this exact date; this tests selects
        // services that are running on the test day, which would definitely not be running the next day if there
        // is a cut-over that same day
        assertFalse(matchingForSaturday.isEmpty(), "Filter:" + filterForNextFriday + " not matching any of " +HasId.asIds(saturdayServices));

    }

    private boolean operatesOnDays(final Service service, final EnumSet<DayOfWeek> dayOfWeeks) {

        DateRange dateRange = service.getCalendar().getDateRange();
        return dateRange.stream().anyMatch(date -> dayOfWeeks.contains(date.getDayOfWeek()));
    }

    private TramDate getFridayAfter(final TramDate tramDate) {
        TramDate result = tramDate;
        while (result.getDayOfWeek()!=FRIDAY) {
            result = result.plusDays(1);
        }
        return result;
    }


}
