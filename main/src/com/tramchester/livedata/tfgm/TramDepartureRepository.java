package com.tramchester.livedata.tfgm;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import com.netflix.governator.guice.lazy.LazySingleton;
import com.tramchester.domain.DestinationAndCallingPoints;
import com.tramchester.domain.Platform;
import com.tramchester.domain.id.IdFor;
import com.tramchester.domain.id.IdSet;
import com.tramchester.domain.places.Station;
import com.tramchester.domain.time.ProvidesNow;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.domain.time.TramTime;
import com.tramchester.livedata.domain.liveUpdates.TravelStatus;
import com.tramchester.livedata.domain.liveUpdates.UpcomingDeparture;
import com.tramchester.livedata.repository.DeparturesRepository;
import com.tramchester.livedata.repository.LiveDataObserver;
import com.tramchester.livedata.repository.UpcomingDeparturesSource;
import com.tramchester.metrics.CacheMetrics;
import com.tramchester.metrics.HasMetrics;
import com.tramchester.metrics.RegistersMetrics;
import jakarta.inject.Inject;
import org.apache.commons.lang3.tuple.Pair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static java.lang.String.format;

@LazySingleton
public class TramDepartureRepository implements UpcomingDeparturesSource, LiveDataObserver, HasMetrics {
    private static final Logger logger = LoggerFactory.getLogger(TramDepartureRepository.class);

    // TODO Correct limit here?
    private static final TramDuration TIME_LIMIT_MINS = DeparturesRepository.TRAM_WINDOW; // only enrich if data is within this many minutes
    private static final long STATION_INFO_CACHE_SIZE = 250; // currently 202, see healthcheck for current numbers

    // platformId -> StationDepartureInfo
    private final Cache<IdFor<Platform>, PlatformDueTrams> dueTramsCache;
    private final ProvidesNow providesNow;
    private final LiveDataMarshaller updater;

    private LocalDateTime lastRefresh;

    @Inject
    public TramDepartureRepository(LiveDataMarshaller updater, ProvidesNow providesNow, CacheMetrics cacheMetrics) {
        this.updater = updater;
        this.providesNow = providesNow;

        dueTramsCache = Caffeine.newBuilder().maximumSize(STATION_INFO_CACHE_SIZE).
                expireAfterWrite(TIME_LIMIT_MINS.toDuration()).recordStats().build();

        cacheMetrics.register(this::reportStats);
    }

    @PostConstruct
    public void start() {
        updater.addSubscriber(this);
    }

    @PreDestroy
    public void dispose() {
        dueTramsCache.invalidateAll();
    }

    @Override
    public boolean seenUpdate(final List<TramStationDepartureInfo> update) {
        final int count = updateRepository(update);
        return count>0;
    }

    private int updateRepository(final List<TramStationDepartureInfo> departureInfos) {
        final int consumed = consumeDepartInfo(departureInfos);
        dueTramsCache.cleanUp();
        lastRefresh = providesNow.getDateTime();
        logger.info("Update cache. Up to date entries size: " + this.upToDateEntries());
        return consumed;
    }

    private int consumeDepartInfo(final List<TramStationDepartureInfo> departureInfos) {
        final IdSet<Platform> platformsSeen = new IdSet<>();
        final List<TramStationDepartureInfo> missingPlatform = new ArrayList<>();

        // TODO platforms in tfgm live data are not present in the timetable data
        for (final TramStationDepartureInfo departureInfo : departureInfos) {
            if (departureInfo.hasStationPlatform()) {
                updateCacheFor(departureInfo, platformsSeen);
            } else {
                missingPlatform.add(departureInfo);
            }
        }

        if (missingPlatform.size()>2) {
            logger.warn("Too many missing platforms " + missingPlatform.size());
            missingPlatform.forEach(missing -> logger.warn("Missing platform for " + missing));
        }
        missingPlatform.clear();

        return platformsSeen.size();
    }

    private void updateCacheFor(final TramStationDepartureInfo newDepartureInfo, final IdSet<Platform> platformsSeen) {

        final Platform platform = newDepartureInfo.getStationPlatform();
        final IdFor<Platform> platformId = platform.getId();
        if (!platformsSeen.contains(platformId)) {
            platformsSeen.add(platformId);
            dueTramsCache.put(platformId, new PlatformDueTrams(newDepartureInfo));
            return;
        }

        // many platforms have more than one display, no need to warn about it
        final PlatformDueTrams existingEntry = dueTramsCache.getIfPresent(platformId);
        if (existingEntry!=null) {
            newDepartureInfo.getDueTrams().forEach(dueTram -> {
                if (!existingEntry.hasDueTram(dueTram)) {
                    logger.debug(format("Additional due tram '%s' seen for platform id '%s'", dueTram, platformId));
                    existingEntry.addDueTram(dueTram);
                }
            });
        }
    }

    @Override
    public List<UpcomingDeparture> forStation(final Station station, final DestinationAndCallingPoints destinationAndCallingPoints) {

        if (!destinationAndCallingPoints.isNone()) {
            logger.warn("Dest and Calling points for " + station.getId() + " unexpected populated: " + destinationAndCallingPoints);
        }

        final Set<UpcomingDeparture> allTrams = station.getPlatforms().stream().
                flatMap(platform -> dueTramsForPlatform(platform.getId()).stream()).
                collect(Collectors.toSet());

        if (allTrams.isEmpty()) {
            logger.debug("No trams found for " + station.getId());
            return Collections.emptyList();
        }

        final List<UpcomingDeparture> dueTrams = allTrams.stream().
                filter(dueTram -> TravelStatus.upcomingTram(dueTram.getStatus())).
                collect(Collectors.toList());

        if (dueTrams.isEmpty()) {
            logger.info("No upcoming trams found for " + station.getId());
        }

        return dueTrams;
    }

    private List<UpcomingDeparture> dueTramsForPlatform(final IdFor<Platform> platform) {
        if (lastRefresh==null) {
            logger.warn("No refresh has happened");
            return Collections.emptyList();
        }
        final Optional<PlatformDueTrams> maybe = departuresFor(platform);
        if (maybe.isEmpty()) {
            logger.info("No due trams found for platform: " + platform);
            return Collections.emptyList();
        }

        final PlatformDueTrams departureInfo = maybe.get();
        return departureInfo.getDueTrams();
    }

    private boolean withinTime(final TramTime queryTime, final LocalTime updateTime) {
        final TramTime tramTime = TramTime.ofHourMins(updateTime);
        final TramTime limitBefore = tramTime.minus(TIME_LIMIT_MINS);
        final TramTime limitAfter = tramTime.plus(TIME_LIMIT_MINS);
        return queryTime.between(limitBefore, limitAfter);
    }

    private Optional<PlatformDueTrams> departuresFor(IdFor<Platform> platformId) {
        PlatformDueTrams ifPresent = dueTramsCache.getIfPresent(platformId);

        if (ifPresent==null) {
            logger.warn("Could not find departure info for " + platformId);
            return Optional.empty();
        }
        return Optional.of(ifPresent);
    }

    private List<Pair<String, CacheStats>> reportStats() {
        return Collections.singletonList(Pair.of("PlatformMessageRepository:messageCache", dueTramsCache.stats()));
    }

    // for healthcheck
    public int upToDateEntries() {
        dueTramsCache.cleanUp();
        return (int) dueTramsCache.estimatedSize();
    }

    // for healthcheck
    public int getNumStationsWithData(final LocalDateTime queryDateTime) {
        if (lastRefresh==null) {
            logger.error("Never received any data");
            return 0;
        }
        if (!queryDateTime.toLocalDate().equals(lastRefresh.toLocalDate())) {
            return 0;
        }

        final TramTime queryTime = TramTime.ofHourMins(queryDateTime.toLocalTime());
        return getEntryStream(queryTime).
                map(PlatformDueTrams::getStation).collect(Collectors.toSet()).size();
    }

    public int getNumStationsWithTrams(final LocalDateTime dateTime) {
        if (!dateTime.toLocalDate().equals(lastRefresh.toLocalDate())) {
            return 0;
        }

        final TramTime queryTime = TramTime.ofHourMins(dateTime.toLocalTime());
        return getEntryStream(queryTime).filter(entry -> !entry.getDueTrams().isEmpty())
                .map(PlatformDueTrams::getStation).collect(Collectors.toSet()).size();
    }

    private Stream<PlatformDueTrams> getEntryStream(final TramTime queryTime) {
        return dueTramsCache.asMap().values().stream().
                filter(entry -> withinTime(queryTime, entry.getLastUpdate().toLocalTime()));
    }

    @Override
    public void registerMetrics(RegistersMetrics registersMetrics) {
        registersMetrics.add(this, "liveData", "number", this::upToDateEntries);
        registersMetrics.add(this, "liveData", "stationsWithData", this::getNumStationsWithDataNow);
        registersMetrics.add(this,"liveData", "stationsWithTrams", this::getNumStationsWithTramsNow);
    }

    @Override
    public boolean areMetricsEnabled() {
        // todo should depend on whether live data enabled?
        return true;
    }

    private Integer getNumStationsWithDataNow() {
        return getNumStationsWithData(providesNow.getDateTime());
    }

    private Integer getNumStationsWithTramsNow() {
        return getNumStationsWithTrams(providesNow.getDateTime());
    }

    private static class PlatformDueTrams {
        private final Platform stationPlatform;
        private final List<UpcomingDeparture> dueTrams;
        private final LocalDateTime lastUpdate;
        private final IdFor<Station> stationId;

        private PlatformDueTrams(Platform stationPlatform, List<UpcomingDeparture> dueTrams, LocalDateTime lastUpdate,
                                 IdFor<Station> stationId) {
            this.stationPlatform = stationPlatform;
            this.dueTrams = dueTrams;
            this.lastUpdate = lastUpdate;
            this.stationId = stationId;
        }

        public PlatformDueTrams(TramStationDepartureInfo departureInfo) {
            this(departureInfo.getStationPlatform(), departureInfo.getDueTrams(), departureInfo.getLastUpdate(),
                    departureInfo.getStation().getId());
        }

        public boolean hasDueTram(UpcomingDeparture dueTram) {
            return dueTrams.contains(dueTram);
        }

        public void addDueTram(UpcomingDeparture dueTram) {
            dueTrams.add(dueTram);
        }

        public LocalDateTime getLastUpdate() {
            return lastUpdate;
        }

        public List<UpcomingDeparture> getDueTrams() {
            return dueTrams;
        }

        public IdFor<Station> getStation() {
            return stationId;
        }

        @Override
        public String toString() {
            return "PlatformDueTrams{" +
                    "stationPlatform=" + stationPlatform.getId() +
                    ", stationId=" + stationId +
                    ", dueTrams=" + dueTrams +
                    ", lastUpdate=" + lastUpdate +
                    '}';
        }
    }
}
