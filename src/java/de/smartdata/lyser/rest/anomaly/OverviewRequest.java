package de.smartdata.lyser.rest.anomaly;

import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Request for the anomaly overview of several datasets (e.g. devices).
 */
@Schema(description = "Request body for the anomaly overview")
public class OverviewRequest {

    @Schema(description = "SmartData URL", example = "/SmartData")
    public String smartdataurl;
    @Schema(description = "Storage name", example = "smartmonitoring")
    public String storage;
    @Schema(description = "Start of the period, default 30 days before end", example = "2026-10-26T00:00")
    public String start;
    @Schema(description = "End of the period, default now", example = "2026-11-25T00:00")
    public String end;
    @Schema(description = "Size of the columns: minute, hour, day, week, month or year. Default is the finest one with at most 60 columns", example = "month")
    public String bucket;
    @Schema(description = "If false only data and gaps are searched, no anomalies. Then only the points in time are loaded (grouped in the database), which also works for raster data. Default true", example = "false")
    public Boolean detectors;
    @Schema(description = "Expected seconds between two values, determined from the data if not given", example = "900")
    public Long measurefreq;
    @Schema(description = "Largest allowed change per minute, determined from the data if not given")
    public Double maxdelta;
    @Schema(description = "Minimum duration of a constant period in seconds, determined from the data if not given")
    public Long minduration;
    @Schema(description = "Allowed fluctuation of a constant period, determined from the data if not given")
    public Double epsilon;
    @Schema(description = "Number of values looked at together for jumping between extremes, default 10")
    public Integer window;
    @Schema(description = "Minimum number of direction changes within the window, default 4")
    public Integer minchanges;
    @Schema(description = "Minimum step size in percent of the value range, default 50")
    public Double minamplitude;
    @Schema(description = "One row of the overview per entry")
    public List<Series> series;

    @Schema(description = "Dataset whose attributes are checked")
    public static class Series {

        @Schema(description = "Id of the dataset, returned with the row", example = "9")
        public Object id;
        @Schema(description = "Name shown for the row", example = "Example device")
        public String name;
        @Schema(description = "Collection holding the values", example = "exampledata_anomalies")
        public String collection;
        @Schema(description = "Filter for collections several datasets share", example = "oo_id,neoeq,9")
        public String filter;
        @Schema(description = "Date attribute", example = "ts")
        public String dateattribute;
        @Schema(description = "Attributes holding measured values, all are checked. Not needed without detectors", example = "[\"temperature\", \"humidity\"]")
        public List<String> attributes;
        @Schema(description = "Without detectors: only points in time where this attribute has a value count as data. Default every record", example = "temperature")
        public String notnull;
    }
}
