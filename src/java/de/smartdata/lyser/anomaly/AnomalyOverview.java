package de.smartdata.lyser.anomaly;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Divides a period into time buckets and assigns every bucket the most
 * important anomaly category found in a series.
 *
 * Categories, from least to most important: nodata, normal, jump, outlier,
 * flatline, oscillation, missing. A rate of change anomaly that returns
 * (at least three values) is an outlier, a single step is a jump. Flatline and
 * oscillation outrank them, because their edges always trigger rate of change
 * as well.
 */
public class AnomalyOverview {

    public static final String NODATA = "nodata";
    public static final String NORMAL = "normal";
    public static final String MISSING = "missing";
    public static final List<String> RANKING = List.of(NODATA, NORMAL, "jump", "outlier",
            FlatlineDetector.TYPE, OscillationDetector.TYPE, MISSING);
    /**
     * Steps longer than this multiple of the measure interval are missing values.
     */
    public static final double GAP_FACTOR = 3;
    /**
     * Most columns of the overview, the finest unit that stays within is used.
     */
    public static final int MAX_BUCKETS = 60;
    /**
     * Most columns when the bucket size is given.
     */
    public static final int MAX_GIVEN_BUCKETS = 1000;
    /**
     * Bucket sizes, from fine to coarse. Weeks start on Monday, months and years
     * are calendar months and years.
     */
    public static final List<String> BUCKET_NAMES = List.of("minute", "hour", "day", "week", "month", "year");

    private final String bucketName;
    private final List<LocalDateTime> buckets;

    /**
     * A period with data, a gap or an anomaly, found independent of the buckets.
     */
    public record Event(LocalDateTime from, LocalDateTime until, String category) {

    }

    public AnomalyOverview(LocalDateTime start, LocalDateTime end) {
        this(start, end, null);
    }

    /**
     * @param start Start of the period
     * @param end End of the period (exclusive)
     * @param bucketName One of BUCKET_NAMES, null chooses the finest one with
     * at most MAX_BUCKETS columns
     * @throws IllegalArgumentException if the bucket is unknown or gives more
     * than MAX_GIVEN_BUCKETS columns
     */
    public AnomalyOverview(LocalDateTime start, LocalDateTime end, String bucketName) {
        if (bucketName == null) {
            List<LocalDateTime> found = null;
            String foundName = null;
            for (String curName : BUCKET_NAMES) {
                found = createBuckets(start, end, curName, MAX_BUCKETS);
                foundName = curName;
                if (found.size() <= MAX_BUCKETS)
                    break;
            }
            this.bucketName = foundName;
            this.buckets = found;
        } else {
            if (!BUCKET_NAMES.contains(bucketName))
                throw new IllegalArgumentException("Bucket >" + bucketName + "< is unknown, use one of " + BUCKET_NAMES + ".");
            this.bucketName = bucketName;
            this.buckets = createBuckets(start, end, bucketName, MAX_GIVEN_BUCKETS);
            if (this.buckets.size() > MAX_GIVEN_BUCKETS)
                throw new IllegalArgumentException("Bucket >" + bucketName + "< gives more than " + MAX_GIVEN_BUCKETS + " columns for this period.");
        }
    }

    /**
     * @param max Stops after max + 1 buckets
     */
    private static List<LocalDateTime> createBuckets(LocalDateTime start, LocalDateTime end, String bucketName, int max) {
        List<LocalDateTime> created = new ArrayList<>();
        for (LocalDateTime cur = truncate(start, bucketName); cur.isBefore(end) && created.size() <= max; cur = next(cur, bucketName))
            created.add(cur);
        return created;
    }

    private static LocalDateTime truncate(LocalDateTime time, String bucketName) {
        return switch (bucketName) {
            case "minute" -> time.truncatedTo(ChronoUnit.MINUTES);
            case "hour" -> time.truncatedTo(ChronoUnit.HOURS);
            case "day" -> time.truncatedTo(ChronoUnit.DAYS);
            case "week" -> time.truncatedTo(ChronoUnit.DAYS).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case "month" -> time.truncatedTo(ChronoUnit.DAYS).withDayOfMonth(1);
            default -> time.truncatedTo(ChronoUnit.DAYS).withDayOfYear(1);
        };
    }

    private static LocalDateTime next(LocalDateTime time, String bucketName) {
        return switch (bucketName) {
            case "minute" -> time.plusMinutes(1);
            case "hour" -> time.plusHours(1);
            case "day" -> time.plusDays(1);
            case "week" -> time.plusWeeks(1);
            case "month" -> time.plusMonths(1);
            default -> time.plusYears(1);
        };
    }

    public List<LocalDateTime> getBuckets() {
        return this.buckets;
    }

    /**
     * @return Start of the bucket before the first one. Values from there show
     *  whether the first bucket is covered from its beginning (the value before
     *  the start stands for its measure interval).
     */
    public LocalDateTime getLookbackStart() {
        return truncate(this.buckets.get(0).minusNanos(1), this.bucketName);
    }

    /**
     * @return One of BUCKET_NAMES
     */
    public String getBucketName() {
        return this.bucketName;
    }

    /**
     * Runs all detectors and the gap check on the series. The result does not
     * depend on the buckets, so the bucket size can be chosen afterwards.
     *
     * @param series Values ordered by time
     * @return Periods with data (normal), gaps (missing) and anomalies
     */
    public static List<Event> analyse(List<TimeValue> series) {
        return analyse(series, automaticDetectors());
    }

    /**
     * @return All detectors, every parameter determined from the data
     */
    public static List<AnomalyDetector> automaticDetectors() {
        return List.of(new RateOfChangeDetector(null, null),
                new FlatlineDetector(null, null, null), new OscillationDetector(null, null, null));
    }

    /**
     * @param series Values ordered by time
     * @param detectors Detectors to run, an empty list only searches data and gaps (faster)
     * @return Periods with data (normal), gaps (missing) and anomalies
     */
    public static List<Event> analyse(List<TimeValue> series, List<AnomalyDetector> detectors) {
        List<Event> events = runs(series, SeriesStatistics.medianIntervalSeconds(series));
        for (AnomalyDetector curDetector : detectors) {
            for (Anomaly curAnomaly : curDetector.detect(series))
                events.add(new Event(curAnomaly.getFrom(), curAnomaly.getUntil(), category(curAnomaly)));
        }
        return events;
    }

    /**
     * Splits the series at gaps (steps longer than GAP_FACTOR times the measure interval).
     *
     * @return Runs of values (normal) and the gaps between them (missing)
     */
    private static List<Event> runs(List<TimeValue> series, long interval) {
        List<Event> events = new ArrayList<>();
        int runStart = 0;
        for (int i = 1; i <= series.size(); i++) {
            boolean gap = i < series.size() && interval > 0
                    && SeriesStatistics.secondsBetween(series.get(i - 1), series.get(i)) > interval * GAP_FACTOR;
            if (i == series.size() || gap) {
                events.add(new Event(series.get(runStart).time(), series.get(i - 1).time(), NORMAL));
                if (gap)
                    events.add(new Event(series.get(i - 1).time(), series.get(i).time(), MISSING));
                runStart = i;
            }
        }
        return events;
    }

    /**
     * Gets the periods in which the series has values. A value stands for its
     * measure interval, so every run ends one interval after its last value.
     *
     * @param series Values ordered by time
     * @return Periods with values, ordered by time
     */
    public static List<Event> coverage(List<TimeValue> series) {
        long interval = SeriesStatistics.medianIntervalSeconds(series);
        List<Event> covered = new ArrayList<>();
        for (Event curRun : runs(series, interval)) {
            if (NORMAL.equals(curRun.category()))
                covered.add(new Event(curRun.from(), curRun.until().plusSeconds(interval), NORMAL));
        }
        return covered;
    }

    /**
     * Joins periods that overlap or touch, e.g. the coverage of several attributes.
     *
     * @return Periods ordered by time
     */
    public static List<Event> union(List<Event> periods) {
        List<Event> sorted = new ArrayList<>(periods);
        sorted.sort(Comparator.comparing(Event::from));
        List<Event> joined = new ArrayList<>();
        for (Event curPeriod : sorted) {
            Event last = joined.isEmpty() ? null : joined.get(joined.size() - 1);
            if (last != null && !curPeriod.from().isAfter(last.until())) {
                if (curPeriod.until().isAfter(last.until()))
                    joined.set(joined.size() - 1, new Event(last.from(), curPeriod.until(), last.category()));
            } else {
                joined.add(curPeriod);
            }
        }
        return joined;
    }

    /**
     * Gets the most important category per bucket.
     *
     * @param events Result of analyse()
     * @return Category per bucket
     */
    public String[] project(List<Event> events) {
        String[] cells = new String[this.buckets.size()];
        Arrays.fill(cells, NODATA);
        for (Event curEvent : events) {
            // Every bucket on its own: a gap is only in the buckets of the values
            // before and after it, the buckets in between have no data at all
            if (MISSING.equals(curEvent.category())) {
                this.mark(cells, curEvent.from(), curEvent.from(), MISSING);
                this.mark(cells, curEvent.until(), curEvent.until(), MISSING);
            } else {
                this.mark(cells, curEvent.from(), curEvent.until(), curEvent.category());
            }
        }
        return cells;
    }

    public String[] categorize(List<TimeValue> series) {
        return this.project(analyse(series));
    }

    static String category(Anomaly anomaly) {
        if (!RateOfChangeDetector.TYPE.equals(anomaly.getType()))
            return anomaly.getType();
        return anomaly.getCount() >= 3 ? "outlier" : "jump";
    }

    /**
     * @return The more important of both categories
     */
    public static String worse(String first, String second) {
        return RANKING.indexOf(second) > RANKING.indexOf(first) ? second : first;
    }

    private void mark(String[] cells, LocalDateTime from, LocalDateTime until, String category) {
        int last = Math.min(this.index(until), cells.length - 1);
        for (int i = Math.max(this.index(from), 0); i <= last; i++)
            cells[i] = worse(cells[i], category);
    }

    /**
     * @return Bucket holding the time, -1 before the first bucket
     */
    private int index(LocalDateTime time) {
        int found = Collections.binarySearch(this.buckets, time);
        return found >= 0 ? found : -found - 2;
    }
}
