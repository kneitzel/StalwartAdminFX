package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import de.neitzel.net.jmap.stalwart.management.TelemetrySnapshot;
import de.neitzel.net.jmap.stalwart.management.TelemetrySnapshot.*;

import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.*;

/** Exercises counter rates and timestamp semantics in normalized telemetry rows. */
class TelemetryRowsTest {
    /** Creates the fixture for one telemetry rate test. */
    TelemetryRowsTest() {}

    /**
     * Resets the rate baseline after a counter decrease and preserves the distinction between observation
     * and measurement.
     */
    @Test
    void treatsRestartAsNewCounterBaselineAndKeepsMeasurementTimeDistinct() {
        var model = new TelemetryRows();
        var start = Instant.parse("2026-11-29T10:00:00Z");
        double[] values = {10, 16, 2, 5};
        Double[] expected = {null, 2.0, null, 1.0};
        for (int i = 0; i < values.length; i++) {
            var snapshot =
                    new TelemetrySnapshot(
                            Source.PROMETHEUS,
                            "node",
                            "community",
                            start.plusSeconds(i * 3),
                            Status.AVAILABLE,
                            List.of(
                                    Map.of(
                                            "name",
                                            "smtp_total",
                                            "kind",
                                            "counter",
                                            "value",
                                            Double.toString(values[i]))));
            var row = model.select(snapshot, Duration.ofHours(1), "", "").getFirst();
            assertEquals(expected[i], row.rate());
            assertNull(row.measured());
            assertEquals(snapshot.observedAt(), row.observed());
        }
    }
}
