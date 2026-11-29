package de.neitzel.stalwartadminfx;

import de.neitzel.fx.view.DataGrid;
import de.neitzel.fx.view.ResultColumn;
import de.neitzel.fx.view.ResultRow;
import de.neitzel.grid.*;

import de.neitzel.net.jmap.stalwart.directory.DirectoryDomain;

import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import javafx.util.Duration;
import javafx.util.StringConverter;

import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

/** Paged, sortable directory grid with global address and owner search over confirmed records. */
final class DirectoryBrowser extends VBox implements AutoCloseable {
    /** Coordinates directory refresh, actions and profile-scoped navigation. */
    private final DirectoryWorkspace model;
    /** Identity whose visible rows may be searched and opened. */
    private final ProfileSessions.Context owner;
    /** Debounces changes to the local directory search. */
    private final PauseTransition typing = new PauseTransition(Duration.millis(120));
    /** Runs row queries away from the JavaFX application thread. */
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    /** Accepts text for matching visible directory records and actions. */
    private final TextField search = new TextField();
    /** Restricts the query to the selected directory row type. */
    private final ComboBox<String> kind = new ComboBox<>();
    /** Opens the selected result in its profile-scoped editor. */
    private final Button open = new Button();
    /** Requests a fresh registry snapshot. */
    private final Button refresh = new Button();
    /** Stops the running directory load. */
    private final Button cancel = new Button();
    /** Shows source, progress and completeness of the directory load. */
    private final Label progress = new Label();
    /** Opens a new directory-object proposal. */
    private final Button create = new Button();
    /** Paged result control for the filtered directory snapshot. */
    private DataGrid<String, DirectoryIndex.Row> grid;
    /** Current directory lookup used by asynchronous row queries. */
    private volatile DirectoryIndex index;
    /** Immutable row set captured for background filtering and sorting. */
    private volatile List<DirectoryIndex.Row> snapshot = List.of();
    /** Locale used for translated labels and search comparisons. */
    private Locale locale;

    /**
     * Creates the directory grid with filters, search and progress controls.
     *
     * @param model shared directory view model
     * @param owner authenticated owner of this grid
     */
    DirectoryBrowser(DirectoryWorkspace model, ProfileSessions.Context owner) {
        this.model = model;
        this.owner = owner;
        setSpacing(6);
        setPadding(new Insets(8));
        search.setId("directorySearch");
        kind.setId("directoryKind");
        open.setId("directoryOpen");
        progress.setId("directoryProgress");
        progress.setWrapText(true);
        refresh.setId("directoryRefresh");
        cancel.setId("directoryCancel");
        kind.getItems().add("ALL");
        for (var k : DirectoryIndex.Kind.values()) kind.getItems().add(k.name());
        kind.setValue("ALL");
        kind.setOnAction(e -> filter());
        search.textProperty().addListener((o, b, n) -> typing.playFromStart());
        typing.setOnFinished(e -> filter());
        search.setOnAction(
                e -> {
                    typing.stop();
                    filter();
                });
        open.setOnAction(e -> model.activate(grid.selectedElementProperty().get()));
        refresh.setOnAction(e -> model.reload());
        cancel.setOnAction(e -> model.cancel());
        create.setId("directoryCreate");
        create.textProperty().bind(model.messages.observable("edit.new"));
        create.setOnAction(e -> model.edit(null, getScene().getWindow()));
        var toolbar = new FlowPane(8, 4, search, kind, open, create, refresh, cancel);
        getChildren().addAll(toolbar, progress);
        createGrid();
    }

    /**
     * Builds localized columns, sortable mappings and asynchronous paging for the current locale.
     */
    private void createGrid() {
        if (grid != null) {
            open.disableProperty().unbind();
            getChildren().remove(grid);
            grid.close();
        }
        locale = model.messages.localizer().getLocale();
        var types = new EnumMap<DirectoryIndex.Kind, String>(DirectoryIndex.Kind.class);
        for (var k : DirectoryIndex.Kind.values()) types.put(k, model.text("dir." + k.name()));
        String actionRefresh = model.text("dir.refresh"),
                openQueue = model.text("openQueue"),
                on = model.text("dir.enabled"),
                off = model.text("dir.disabled"),
                unknown = model.text("dir.unknown");
        Function<DirectoryIndex.Row, String> name =
                r ->
                        r.kind() == DirectoryIndex.Kind.ACTION
                                ? ("action:queue".equals(r.key()) ? openQueue : actionRefresh)
                                : r.label();
        Function<DirectoryIndex.Row, String> activity =
                r ->
                        r.active() == null
                                ? r.kind() == DirectoryIndex.Kind.DOMAIN
                                                || r.kind() == DirectoryIndex.Kind.ALIAS
                                        ? unknown
                                        : ""
                                : r.active() ? on : off;
        Map<String, Function<DirectoryIndex.Row, String>> display = new LinkedHashMap<>();
        display.put("type", r -> types.get(r.kind()));
        display.put("name", name);
        display.put("address", r -> Objects.toString(r.address(), ""));
        display.put("owner", r -> ownerName(r));
        display.put("status", activity);
        display.put("profile", r -> owner.profile().name());
        display.put("category", r -> r.kind().name());
        display.put(
                "lookup",
                r ->
                        String.join(
                                " ",
                                name.apply(r),
                                Objects.toString(r.address(), ""),
                                r.record() instanceof DirectoryDomain domain
                                                && domain.aliases() != null
                                        ? String.join(" ", domain.aliases())
                                        : "",
                                ownerName(r),
                                types.get(r.kind()),
                                owner.profile().name(),
                                activity.apply(r)));
        List<MemoryColumn<DirectoryIndex.Row>> columns = new ArrayList<>();
        display.forEach((key, fn) -> columns.add(column(key, fn)));
        var source =
                new MemoryGridSource<String, DirectoryIndex.Row>(
                        () -> snapshot,
                        DirectoryIndex.Row::key,
                        String::compareTo,
                        columns,
                        workers,
                        250);
        var headers = new ArrayList<ResultColumn>();
        display.forEach(
                (key, fn) ->
                        headers.add(
                                new ResultColumn(
                                        key, model.text("dir.col." + key), 140, 65, 520, -1)));
        grid =
                new DataGrid<>(
                        headers,
                        r -> {
                            var cells = new LinkedHashMap<String, javafx.scene.layout.Region>();
                            var box = new HBox();
                            display.forEach(
                                    (key, fn) -> {
                                        var label = new Label(fn.apply(r));
                                        cells.put(key, label);
                                        box.getChildren().add(label);
                                    });
                            box.setOnMouseClicked(
                                    e -> {
                                        if (e.getClickCount() == 2) model.activate(r);
                                    });
                            return new ResultRow(box, cells, () -> {});
                        },
                        source);
        grid.setLocale(locale);
        grid.setColumnVisible("lookup", false);
        grid.setColumnVisible("category", false);
        grid.setId("directoryGrid");
        grid.selectedElementProperty()
                .addListener(
                        (o, b, n) -> {
                            if (n != null) model.selected.set(n);
                        });
        grid.setOnKeyPressed(
                e -> {
                    if (e.getCode() == KeyCode.ENTER) {
                        model.activate(grid.selectedElementProperty().get());
                        e.consume();
                    }
                });
        open.disableProperty().bind(grid.selectedElementProperty().isNull());
        VBox.setVgrow(grid, Priority.ALWAYS);
        getChildren().add(grid);
        kind.setConverter(
                new StringConverter<>() {
                    @Override
                    public String toString(String k) {
                        return k == null ? "" : model.text("dir." + k);
                    }

                    @Override
                    public String fromString(String value) {
                        return value;
                    }
                });
        search.setPromptText(model.text("dir.search"));
        search.setAccessibleText(model.text("dir.search"));
        kind.setAccessibleText(model.text("dir.col.type"));
        open.setText(model.text("dir.open"));
        refresh.setText(actionRefresh);
        cancel.setText(model.text("dir.cancel"));
        filter();
    }

    /**
     * Maps a searchable text column.
     *
     * @param id stable column key
     * @param read immutable row projection
     * @return text column understood by the background data source
     */
    private static MemoryColumn<DirectoryIndex.Row> column(
            String id, Function<DirectoryIndex.Row, String> read) {
        return new MemoryColumn<>(
                id, MemoryColumn.Kind.TEXT, r -> new FilterValue.Text(read.apply(r)));
    }

    /**
     * Resolves owner names on the grid worker from the latest immutable index.
     *
     * @param row indexed alias or object
     * @return owner name or an empty string
     */
    private String ownerName(DirectoryIndex.Row row) {
        var snapshotIndex = index;
        return snapshotIndex == null ? "" : snapshotIndex.ownerName(row);
    }

    /** Starts the first page for the selected type and global search text. */
    private void filter() {
        if (grid == null) return;
        List<FilterCondition> filters = new ArrayList<>();
        if (!search.getText().isBlank())
            filters.add(
                    new TextFilter(
                            "lookup",
                            TextFilter.Operator.CONTAINS,
                            search.getText().strip(),
                            false));
        if (!"ALL".equals(kind.getValue()))
            filters.add(
                    new TextFilter("category", TextFilter.Operator.EQUALS, kind.getValue(), true));
        grid.setFilters(filters);
    }

    /**
     * Applies the latest directory snapshot while retaining sorting and filters.
     *
     * @param current immutable source progress belonging to the same session
     */
    void display(DirectoryLoad.State current) {
        create.setDisable(current == null);
        if (!locale.equals(model.messages.localizer().getLocale())) createGrid();
        if (current != null && index != current.index()) {
            index = current.index();
            snapshot = index.rows();
            grid.refresh();
        }
        progress.setText(model.progress(current));
        cancel.setDisable(current == null || current.done());
    }

    /**
     * Narrows the directory to domains matching a queue recipient's DNS name or alias.
     *
     * @param dns name from the authenticated recipient envelope
     */
    void findDomain(String dns) {
        kind.setValue(DirectoryIndex.Kind.DOMAIN.name());
        search.setText(dns);
        typing.stop();
        filter();
        focusSearch();
    }

    /** Focuses and selects the current search expression for this dockable. */
    void focusSearch() {
        search.requestFocus();
        search.selectAll();
    }

    /** Releases page requests and search timers when the view locks or closes. */
    @Override
    public void close() {
        typing.stop();
        open.disableProperty().unbind();
        grid.close();
        workers.shutdownNow();
    }
}
