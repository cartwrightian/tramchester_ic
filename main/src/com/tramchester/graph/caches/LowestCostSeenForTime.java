package com.tramchester.graph.caches;

import com.tramchester.domain.time.TramDuration;
import com.tramchester.domain.time.TramTime;
import com.tramchester.graph.search.ArrivalHandler;
import com.tramchester.graph.search.stateMachine.journeyState.ImmutableJourneyState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

public class LowestCostSeenForTime implements ArrivalHandler {
    private static final Logger logger = LoggerFactory.getLogger(LowestCostSeenForTime.class);

    private final ChangesAndTimes changesAndTimes;
    private TramTime earliestBoarding;
    private TramDuration shortestEver;
    private int leastChangesEver;

    public LowestCostSeenForTime(final int arrivalsLimit) {
        changesAndTimes = new ChangesAndTimes(arrivalsLimit);

        shortestEver = TramDuration.MAX_VALUE;
        earliestBoarding = TramTime.INVALID;
        leastChangesEver = Integer.MAX_VALUE;
    }

    @Override
    public int getArrivalsLimit() {
        return changesAndTimes.getArrivalsLimits();
    }

    @Override
    public void recordArrival(final ImmutableJourneyState journeyState) {
        final TramTime earliestBoard = earliestBoardFrom(journeyState);
        changesAndTimes.recordArrival(earliestBoard);
    }

    private static TramTime earliestBoardFrom(final ImmutableJourneyState journeyState) {
        return journeyState.getFirstBoardTime();
    }

    @Override
    public boolean overArrivalsLimit(final ImmutableJourneyState journeyState) {
        final TramTime earliestBoard = earliestBoardFrom(journeyState);
        final boolean result = changesAndTimes.overArrivalLimit(earliestBoard);

        // TODO into debug, but why is this called so often?
        if (result) {
            if (logger.isDebugEnabled()) {
                logger.debug("Seen " + earliestBoard + " too many times before");
            }
        }
        return result;
    }

    @Override
    public Outcome checkDuration(final ImmutableJourneyState journeyState) {

        final TramDuration durationForState = journeyState.getTotalDurationSoFar();
        final TramTime earliestBoard = earliestBoardFrom(journeyState);

        final Outcome result;
        if (changesAndTimes.hasSeenDurationFor(earliestBoard)) {
            result = changesAndTimes.compareToPrevious(earliestBoard, durationForState);
            logger.info("Check time, seen " + earliestBoard + " before, result = " + result);
        } else {
            // never had an journey for this time
            if (earliestBoard.isBefore(earliestBoarding)) {
                result = Outcome.Better;
            } else if (durationForState.lessThan(shortestEver)) {
                result = Outcome.Better;
            } else if (durationForState.equals(shortestEver)) {
                result = Outcome.Better;
            } else {
                // todo check against lowest ever
                //final TramDuration currentLowest = getLowestEverDuration();
                result = Outcome.Worse;
            }
            logger.info("Check time, unique " + earliestBoard + " seen, result = " + result);
        }
        return result;
    }

    @Override
    public Outcome checkChanges(final ImmutableJourneyState journeyState, final int numberChanges) {

        final TramTime earliestBoard = earliestBoardFrom(journeyState);

        final Outcome result;
        if (changesAndTimes.hasSeenChangesFor(earliestBoard)) {
            result = changesAndTimes.compareToPrevious(earliestBoard, numberChanges);
            logger.info("Check changes ("+numberChanges+"), seen " + earliestBoard + " before, result = " + result);

        } else {
            if (numberChanges<leastChangesEver) {
                result = Outcome.Better;
            } else if (numberChanges==leastChangesEver) {
                result = Outcome.Same;
            } else {
                result = Outcome.Worse;
            }
            logger.info("Check changes ("+numberChanges+"), unique " + earliestBoard + " seen, result = " + result);
        }

        return result;
    }

    @Override
    public boolean alreadyLonger(final ImmutableJourneyState journeyState) {
        final TramTime earliestBoard = earliestBoardFrom(journeyState);
        final TramDuration totalCostSoFar = journeyState.getTotalDurationSoFar();

        return changesAndTimes.alreadyLonger(earliestBoard, totalCostSoFar);
    }

    @Override
    public boolean alreadyMoreChanges(final ImmutableJourneyState journeyState, final int numberChanges) {
        final TramTime earliestBoard = earliestBoardFrom(journeyState);

        return changesAndTimes.alreadyMoreChanges(earliestBoard, numberChanges);

    }

    @Override
    public synchronized void setLowestCost(final ImmutableJourneyState journeyState) {
        final TramTime earliestBoard = earliestBoardFrom(journeyState);

        final int numberChanges = journeyState.getNumberChanges();
        changesAndTimes.recordChangesFor(earliestBoard, numberChanges);
        if (numberChanges<leastChangesEver) {
            leastChangesEver = numberChanges;
        }

        final TramDuration durationSoFar = journeyState.getTotalDurationSoFar();
        changesAndTimes.recordDurationFor(earliestBoard, durationSoFar);
        if (durationSoFar.lessThan(shortestEver)) {
            shortestEver = durationSoFar;
        }
        if (earliestBoard.isBefore(earliestBoarding)) {
            earliestBoarding = earliestBoard;
        }
    }

    @Override
    public String toString() {
        return "LowestCostSeenForTime{" +
                ", changesAndTimes=" + changesAndTimes +
                ", earliestBoarding=" + earliestBoarding +
                ", shortestEver=" + shortestEver +
                ", leastChangesEver=" + leastChangesEver +
                '}';
    }

    private static class ChangesAndTimes {
        private final int arrivalsLimit;
        private final ConcurrentMap<TramTime, TramDuration> lowestCostForQuery;
        private final ConcurrentMap<TramTime, Integer> lowestNumChangesForQuery;
        private final ConcurrentMap<TramTime, AtomicInteger> arrivedAtTime;

        public ChangesAndTimes(final int arrivalsLimit) {
            this.arrivalsLimit = arrivalsLimit;
            lowestCostForQuery = new ConcurrentHashMap<>();
            lowestNumChangesForQuery = new ConcurrentHashMap<>();
            arrivedAtTime = new ConcurrentHashMap<>();
        }


        public void recordArrival(final TramTime tramTime) {
            arrivedAtTime.computeIfAbsent(tramTime, _ -> new AtomicInteger(0));
            arrivedAtTime.get(tramTime).incrementAndGet();
        }

        public boolean overArrivalLimit(final TramTime tramTime) {
            if (arrivedAtTime.containsKey(tramTime)) {
                return arrivedAtTime.get(tramTime).get() >= arrivalsLimit;
            } else {
                return false;
            }
        }

        public boolean hasSeenDurationFor(final TramTime tramTime) {
            return lowestCostForQuery.containsKey(tramTime);
        }

        public Outcome compareToPrevious(final TramTime tramTime, final TramDuration duration) {
            final TramDuration lowestSeen = lowestCostForQuery.get(tramTime);
            if (duration.lessThan(lowestSeen)) {
                return Outcome.Better;
            } else if (duration.equals(lowestSeen)) {
                return Outcome.Same;
            }  else {
                return Outcome.Worse;
            }
        }

        public boolean hasSeenChangesFor(final TramTime tramTime) {
            return lowestNumChangesForQuery.containsKey(tramTime);
        }

        public Outcome compareToPrevious(final TramTime tramTime, final int numberChanges) {
            final int lowest = lowestNumChangesForQuery.get(tramTime);
            if (numberChanges<lowest) {
                return Outcome.Better;
            } else if (numberChanges==lowest) {
                return Outcome.Same;
            } else {
                return Outcome.Worse;
            }
        }

        public boolean alreadyLonger(final TramTime tramTime, final TramDuration duration) {
            if (lowestCostForQuery.containsKey(tramTime)) {
                final TramDuration lowestCostSeen = lowestCostForQuery.get(tramTime);
                return duration.moreThan(lowestCostSeen);
            } else {
                return false;
            }
        }

        public boolean alreadyMoreChanges(final TramTime tramTime, final int numberChanges) {
            if (lowestNumChangesForQuery.containsKey(tramTime)) {
                return numberChanges>lowestNumChangesForQuery.get(tramTime);
            } else {
                return false;
            }
        }

        public void recordChangesFor(final TramTime tramTime, final int numberChanges) {
            lowestNumChangesForQuery.put(tramTime, numberChanges);
        }

        public void recordDurationFor(final TramTime tramTime, final TramDuration durationSoFar) {
            lowestCostForQuery.put(tramTime, durationSoFar);
        }

        @Override
        public String toString() {
            return "ChangesAndTimes{" +
                    "arrivalsLimit=" + arrivalsLimit +
                    ", lowestCostForQuery=" + lowestCostForQuery +
                    ", lowestNumChangesForQuery=" + lowestNumChangesForQuery +
                    ", boardingTimes=" + arrivedAtTime +
                    '}';
        }

        public int getArrivalsLimits() {
            return arrivalsLimit;
        }
    }
}
