package de.smartdata.lyser.anomaly;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.Test;

public class AnomalyOverviewTest {

    private static final LocalDateTime START = SeriesBuilder.START;
    // 3 days of values every 15 minutes
    private static final int THREE_DAYS = 3 * 96;

    private static String[] categorizeThreeDays(List<TimeValue> series) {
        return new AnomalyOverview(START, START.plusDays(3)).categorize(series);
    }

    @Test
    public void bucketSizeDependsOnPeriod() {
        AnomalyOverview halfHour = new AnomalyOverview(START, START.plusMinutes(30));
        assertEquals("minute", halfHour.getBucketName());
        assertEquals(30, halfHour.getBuckets().size());

        AnomalyOverview oneDay = new AnomalyOverview(START, START.plusDays(1));
        assertEquals("hour", oneDay.getBucketName());
        assertEquals(24, oneDay.getBuckets().size());

        // Up to 60 columns: 60 hours are still hours, 3 days are days
        assertEquals("hour", new AnomalyOverview(START, START.plusHours(60)).getBucketName());
        assertEquals("day", new AnomalyOverview(START, START.plusDays(3)).getBucketName());

        AnomalyOverview month = new AnomalyOverview(START, START.plusDays(30));
        assertEquals("day", month.getBucketName());
        assertEquals(30, month.getBuckets().size());

        // 2026-10-01 is a Thursday, weeks start on Monday
        AnomalyOverview quarter = new AnomalyOverview(START, START.plusDays(90));
        assertEquals("week", quarter.getBucketName());
        assertEquals(LocalDateTime.of(2026, 9, 28, 0, 0), quarter.getBuckets().get(0));
    }

    @Test
    public void monthAndYearForLongPeriods() {
        // 2 years: 24 calendar months instead of 105 weeks
        AnomalyOverview twoYears = new AnomalyOverview(START, START.plusYears(2));
        assertEquals("month", twoYears.getBucketName());
        assertEquals(24, twoYears.getBuckets().size());
        assertEquals(LocalDateTime.of(2026, 11, 1, 0, 0), twoYears.getBuckets().get(1));
        // 6 years are more than 60 months: calendar years from 01.01.
        AnomalyOverview sixYears = new AnomalyOverview(START, START.plusYears(6));
        assertEquals("year", sixYears.getBucketName());
        assertEquals(LocalDateTime.of(2026, 1, 1, 0, 0), sixYears.getBuckets().get(0));
    }

    @Test
    public void givenBucket() {
        LocalDateTime year = LocalDateTime.of(2026, 1, 1, 0, 0);
        assertEquals(12, new AnomalyOverview(year, year.plusYears(1), "month").getBuckets().size());
        // February 2026 has 28 days
        assertEquals(28, new AnomalyOverview(year.plusMonths(1), year.plusMonths(2), "day").getBuckets().size());
        assertEquals(24, new AnomalyOverview(year, year.plusDays(1), "hour").getBuckets().size());
    }

    @Test
    public void lookbackIsOneBucketBeforeFirst() {
        LocalDateTime june = LocalDateTime.of(2025, 6, 1, 0, 0);
        assertEquals(LocalDateTime.of(2025, 5, 31, 0, 0), new AnomalyOverview(june, june.plusMonths(1), "day").getLookbackStart());
        assertEquals(LocalDateTime.of(2025, 5, 1, 0, 0), new AnomalyOverview(june, june.plusYears(1), "month").getLookbackStart());
    }

    @Test(expected = IllegalArgumentException.class)
    public void givenBucketWithTooManyColumns() {
        new AnomalyOverview(START, START.plusYears(1), "minute");
    }

    @Test(expected = IllegalArgumentException.class)
    public void unknownBucket() {
        new AnomalyOverview(START, START.plusDays(1), "fortnight");
    }

    @Test
    public void monthBucketsHaveCalendarLength() {
        // October has 31 days, the spike on 01.11. 12:30 belongs to the second month
        String[] cells = new AnomalyOverview(START, START.plusMonths(3), "month")
                .categorize(new SeriesBuilder().smooth(31 * 96 + 50).add(60).smooth(2000).build());
        assertArrayEquals(new String[]{"normal", "rateofchange", "nodata"}, cells);
    }

    @Test
    public void coverageEndsOneIntervalAfterLastValue() {
        // 96 values from 00:00 to 23:45 cover the whole day
        List<AnomalyOverview.Event> covered = AnomalyOverview.coverage(new SeriesBuilder().smooth(96).build());
        assertEquals(List.of(period(0, 24)), covered);
    }

    @Test
    public void coverageSplitsAtGaps() {
        List<AnomalyOverview.Event> covered = AnomalyOverview.coverage(new SeriesBuilder().smooth(100).gap(20).smooth(100).build());
        assertEquals(2, covered.size());
        assertEquals(START.plusMinutes(100 * 15), covered.get(0).until());
        assertEquals(START.plusMinutes(120 * 15), covered.get(1).from());
    }

    @Test
    public void unionJoinsOverlappingAndTouchingPeriods() {
        List<AnomalyOverview.Event> joined = AnomalyOverview.union(List.of(period(5, 15), period(0, 10), period(20, 30), period(30, 35)));
        assertEquals(List.of(period(0, 15), period(20, 35)), joined);
    }

    private static AnomalyOverview.Event period(int fromHour, int untilHour) {
        return new AnomalyOverview.Event(START.plusHours(fromHour), START.plusHours(untilHour), AnomalyOverview.NORMAL);
    }

    @Test
    public void minutesBetweenValuesAreNormal() {
        // Values every 15 minutes, minute buckets in between are filled
        String[] cells = new AnomalyOverview(START, START.plusMinutes(30)).categorize(new SeriesBuilder().smooth(3).build());
        assertEquals(30, cells.length);
        for (String curCell : cells)
            assertEquals("normal", curCell);
    }

    @Test
    public void smoothSeriesIsNormal() {
        String[] cells = categorizeThreeDays(new SeriesBuilder().smooth(THREE_DAYS).build());
        assertArrayEquals(new String[]{"normal", "normal", "normal"}, cells);
    }

    @Test
    public void spikeIsTooFastChangeInItsBucket() {
        // Value 150 is on the second day
        String[] cells = categorizeThreeDays(new SeriesBuilder().smooth(150).add(60).smooth(THREE_DAYS - 151).build());
        assertArrayEquals(new String[]{"normal", "rateofchange", "normal"}, cells);
    }

    @Test
    public void withoutDetectorsOnlyDataAndGaps() {
        List<TimeValue> series = new SeriesBuilder().smooth(150).add(60).smooth(THREE_DAYS - 151).build();
        String[] cells = new AnomalyOverview(START, START.plusDays(3)).project(AnomalyOverview.analyse(series, List.of()));
        assertArrayEquals(new String[]{"normal", "normal", "normal"}, cells);
    }

    @Test
    public void givenThresholdIsUsed() {
        // The spike changes by about 2.7 per minute, a threshold of 1000 lets it pass
        List<TimeValue> series = new SeriesBuilder().smooth(150).add(60).smooth(THREE_DAYS - 151).build();
        String[] cells = new AnomalyOverview(START, START.plusDays(3))
                .project(AnomalyOverview.analyse(series, List.of(new RateOfChangeDetector(1000.0, null))));
        assertArrayEquals(new String[]{"normal", "normal", "normal"}, cells);
    }

    @Test
    public void flatlineOutranksTheJumpsAtItsEdges() {
        String[] cells = categorizeThreeDays(new SeriesBuilder().smooth(100).constant(40, 18).smooth(THREE_DAYS - 140).build());
        assertEquals("flatline", cells[1]);
    }

    @Test
    public void dataGapIsMissing() {
        String[] cells = categorizeThreeDays(new SeriesBuilder().smooth(100).gap(20).smooth(THREE_DAYS - 120).build());
        assertArrayEquals(new String[]{"normal", "missing", "normal"}, cells);
    }

    @Test
    public void longGapOnlyInBucketsWithValues() {
        // Last value before the gap on day 2, first value after it on day 4: day 3 has no values
        String[] cells = new AnomalyOverview(START, START.plusDays(5))
                .categorize(new SeriesBuilder().smooth(100).gap(2 * 96).smooth(5 * 96 - 292).build());
        assertArrayEquals(new String[]{"normal", "missing", "nodata", "missing", "normal"}, cells);
    }

    @Test
    public void bucketWithoutValuesHasNoData() {
        String[] cells = categorizeThreeDays(new SeriesBuilder().smooth(96).build());
        assertArrayEquals(new String[]{"normal", "nodata", "nodata"}, cells);
    }

    @Test
    public void moreImportantCategoryWins() {
        assertEquals("normal", AnomalyOverview.worse("nodata", "normal"));
        assertEquals("flatline", AnomalyOverview.worse("rateofchange", "flatline"));
        assertEquals("missing", AnomalyOverview.worse("missing", "oscillation"));
    }
}
