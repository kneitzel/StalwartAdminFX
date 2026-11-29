package de.neitzel.stalwartadminfx;

import de.neitzel.fx.grid.filter.FilterColumn;
import de.neitzel.fx.i18n.Messages;
import de.neitzel.fx.view.DataGrid;
import de.neitzel.fx.view.ResultColumn;
import de.neitzel.fx.view.ResultRow;
import de.neitzel.grid.FilterValue;
import de.neitzel.grid.MemoryColumn;
import de.neitzel.grid.MemoryGridSource;
import de.neitzel.stalwartadminfx.TelemetryRows.Row;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ForkJoinPool;
import java.util.function.Function;

/** Builds the queryable view of a session's bounded, source-ordered observations. */
final class TelemetryGrid {
    /** All presentation state belongs to the grid returned by the factory. */
    private TelemetryGrid() {}

    /**
     * Associates display text with a typed value for sorting and filtering.
     * @param id stable column key and translation suffix
     * @param width initial width in pixels
     * @param display localized text for the cell
     * @param query projection of the underlying measurement, independent of its formatting
     */
    private record Column(String id, double width, Function<Row, String> display, MemoryColumn<Row> query) {
        /**
         * Defines a text column with identical display and query values.
         * @param id column key
         * @param width initial width in pixels
         * @param value text read directly from the observation
         * @return definition used by both renderer and query source
         */
        static Column text(String id, double width, Function<Row, String> value) {
            return new Column(id, width, value, new MemoryColumn<>(id, MemoryColumn.Kind.TEXT,
                    row -> new FilterValue.Text(value.apply(row))));
        }

        /**
         * Defines a numeric column with localized display and a nullable sort/filter value.
         * @param id column key
         * @param width initial width in pixels
         * @param display formatted time or rate
         * @param value numeric observation, null when the measurement was omitted
         * @return definition used by both renderer and query source
         */
        static Column decimal(String id, double width, Function<Row, String> display, Function<Row, BigDecimal> value) {
            return new Column(id, width, display, new MemoryColumn<>(id, MemoryColumn.Kind.DECIMAL, row -> {
                var number = value.apply(row);
                return number == null ? null : new FilterValue.Decimal(number);
            }));
        }
    }

    /**
     * Creates an unloaded grid on the FX thread. Reload it after publishing a batch of samples.
     * @param messages workbench translations for the selected locale
     * @param observations source history owned by the FX thread, in order of receipt
     * @param time formats a possibly absent timestamp for display
     * @return localized grid that owns its selection and pending page requests
     */
    static DataGrid<Long, Row> create(Messages messages, List<Row> observations, Function<Instant, String> time) {
        var locale = messages.localizer().getLocale();
        var numbers = NumberFormat.getNumberInstance(locale);
        String noQueue = messages.text("tel.noReference");
        var columns = List.of(
                Column.decimal("measured", 155, r -> time.apply(r.measured()), r -> seconds(r.measured())),
                Column.decimal("observed", 155, r -> time.apply(r.observed()), r -> seconds(r.observed())),
                Column.text("node", 145, Row::node),
                Column.text("event", 140, Row::title),
                Column.decimal("rate", 75, r -> r.rate() == null ? "—" : numbers.format(r.rate()),
                        r -> r.rate() == null ? null : BigDecimal.valueOf(r.rate())),
                new Column("queue", 120, r -> r.queue().isEmpty() ? noQueue : r.queue(),
                        new MemoryColumn<>("queue", MemoryColumn.Kind.TEXT, r -> r.queue().isEmpty()
                                ? null : new FilterValue.Text(r.queue()))),
                Column.text("detail", 400, Row::details));
        var source = new MemoryGridSource<>(() -> observations, Row::sequence, Long::compare,
                columns.stream().map(Column::query).toList(), ForkJoinPool.commonPool(), 500);
        var headers = columns.stream().map(c -> new ResultColumn(c.id(), messages.text("tel." + c.id()),
                c.width(), 55, 1200, -1)).toList();
        var grid = new DataGrid<>(headers, row -> {
            var cells = new LinkedHashMap<String, Region>();
            var box = new HBox();
            for (var column : columns) {
                var label = new Label(column.display().apply(row));
                cells.put(column.id(), label);
                box.getChildren().add(label);
            }
            return new ResultRow(box, cells, () -> {});
        }, source);
        grid.setLocale(locale);
        grid.setId("telemetryRows");
        var types = new LinkedHashMap<String, String>();
        for (var column : columns) {
            types.put(column.id(), column.query().kind().name());
            var filter = column.query().kind() == MemoryColumn.Kind.TEXT
                    ? FilterColumn.text() : FilterColumn.number(locale, false, null, null);
            grid.configureFilter(column.id(), filter);
        }
        grid.configureSetups("telemetry", 1, types, java.util.Map.of());
        return grid;
    }

    /**
     * Converts an instant to epoch seconds including its nanosecond fraction.
     * @param instant source timestamp, null if absent
     * @return comparable number across the full Instant range, or null for a missing timestamp
     */
    private static BigDecimal seconds(Instant instant) {
        return instant == null ? null : BigDecimal.valueOf(instant.getEpochSecond())
                .add(BigDecimal.valueOf(instant.getNano(), 9));
    }
}
