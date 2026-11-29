package de.neitzel.stalwartadminfx;

import de.neitzel.fx.i18n.Localizer;
import de.neitzel.fx.i18n.Messages;
import de.neitzel.stalwartadminfx.checks.CheckRun;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;
import java.util.concurrent.CompletionStage;

/** Presents manual runs, profile retention and per-phase evidence for the selected run. */
final class OperationsView extends VBox implements AutoCloseable {
    private final CheckSession checks;
    private final Localizer language;
    private final Messages messages;
    private final ListView<CheckRun> runs = new ListView<>();
    private final Label details = new Label();
    private final Label error = new Label();
    private final Button start = new Button();
    private final Button cancel = new Button();
    private final Spinner<Integer> retention = new Spinner<>(1, 3650, 30);
    private final Timeline polling = new Timeline(new KeyFrame(Duration.seconds(1), event -> refresh()));
    private final ChangeListener<Locale> localeListener = (observable, before, after) -> {
        runs.refresh();
        showDetails();
    };
    private boolean reading;
    private boolean closed;
    private boolean initialized;
    private java.util.UUID preferredRun;

    /** Builds a new tool view backed by the workspace-owned check session. */
    OperationsView(CheckSession checks, Localizer language, Messages messages) {
        this.checks = checks;
        this.language = language;
        this.messages = messages;
        setPadding(new Insets(6));
        setSpacing(4);
        start.setId("start-check");
        start.textProperty().bind(messages.observable("check.start"));
        start.setDisable(true);
        start.setOnAction(event -> {
            start.setDisable(true);
            checks.start().whenComplete((handle, failure) -> Platform.runLater(() -> {
                if (closed) return;
                start.setDisable(false);
                if (failure != null) { showFailure(); return; }
                preferredRun = handle.id();
                report(handle.completion());
                refresh();
            }));
        });
        cancel.textProperty().bind(messages.observable("check.cancel"));
        cancel.setOnAction(event -> {
            var selected = runs.getSelectionModel().getSelectedItem();
            if (selected != null) report(checks.cancel(selected.id()));
        });
        Label keep = new Label();
        keep.textProperty().bind(messages.observable("check.days"));
        keep.setLabelFor(retention);
        retention.setPrefWidth(92);
        retention.setDisable(true);
        retention.valueProperty().addListener((obs, old, days) -> {
            if (initialized) report(checks.retain(days));
        });
        runs.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(CheckRun run, boolean empty) {
                super.updateItem(run, empty);
                setText(empty || run == null ? null : time(run.started()) + " · " + alias(run.target()) + " · " + status(run.status()));
            }
        });
        runs.getSelectionModel().selectedItemProperty().addListener((obs, old, selected) -> showDetails());
        details.setId("check-details");
        details.setWrapText(true);
        ScrollPane scroll = new ScrollPane(details);
        scroll.setFitToWidth(true);
        var body = new SplitPane(runs, scroll);
        body.setDividerPositions(.4);
        setVgrow(body, Priority.ALWAYS);
        error.setManaged(false);
        error.setVisible(false);
        getChildren().addAll(new HBox(8, start, cancel, keep, retention), error, body);
        language.localeProperty().addListener(localeListener);
        polling.setCycleCount(Timeline.INDEFINITE);
        polling.play();
        refresh();
        showDetails();
    }

    /** Publishes a command's outcome on the FX thread while the view still exists. */
    private void report(CompletionStage<?> command) {
        command.whenComplete((ignored, failure) -> Platform.runLater(() -> {
            if (closed) return;
            if (failure != null) showFailure();
            refresh();
        }));
    }

    /** Displays a localized history error without copying raw probe diagnostics into the view. */
    private void showFailure() {
        error.textProperty().bind(messages.observable("check.error"));
        error.setVisible(true);
        error.setManaged(true);
    }

    /** Refreshes the selected checkpoint without blocking the FX thread or queuing overlapping reads. */
    private void refresh() {
        if (closed || reading) return;
        reading = true;
        checks.read().whenComplete((state, failure) -> Platform.runLater(() -> {
            reading = false;
            if (closed) return;
            if (failure != null) { showFailure(); return; }
            if (!initialized) {
                retention.getValueFactory().setValue(state.days());
                start.setDisable(false);
                retention.setDisable(false);
                initialized = true;
            }
            if (preferredRun == null && runs.getItems().equals(state.runs())) return;
            var previous = runs.getSelectionModel().getSelectedItem();
            runs.getItems().setAll(state.runs());
            var wanted = preferredRun != null ? preferredRun : previous == null ? null : previous.id();
            var selected = state.runs().stream().filter(run -> run.id().equals(wanted)).findFirst();
            if (selected.isPresent()) preferredRun = null;
            if (selected.isPresent()) runs.getSelectionModel().select(selected.get());
            else runs.getSelectionModel().selectFirst();
            showDetails();
        }));
    }

    /** Formats a recorded time using the active display language and the desktop's time zone. */
    private String time(long millis) {
        return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(language.getLocale())
                .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis));
    }

    /** Resolves a known alias while keeping additional configured target or step identifiers readable. */
    private String alias(String value) {
        String key = "check.alias." + value;
        return messages.defines(key) ? messages.text(key) : value;
    }

    /** Localizes the stage or run status. */
    private String status(CheckRun.Status value) { return messages.text("check.status." + value.name()); }

    /** Describes the selected run and its observed phases, including the latest successful measurement. */
    private void showDetails() {
        var run = runs.getSelectionModel().getSelectedItem();
        cancel.setDisable(run == null || run.status() != CheckRun.Status.RUNNING);
        if (run == null) { details.setText(messages.text("check.empty")); return; }
        String success = run.lastSuccess().map(phase -> alias(phase.name()) + " · " +
                messages.text("check.point." + phase.point())).orElse(messages.text("check.none"));
        var text = new StringBuilder(messages.text("check.last", success));
        text.append('\n').append(messages.text("check.identity", run.id().toString(), run.profile().toString()));
        text.append('\n').append(messages.text("check.interval", time(run.started()), time(run.deadline()),
                messages.text("check.source." + run.source())));
        for (var phase : run.steps()) {
            String duration = phase.ended() == null ? "…" : (phase.ended() - phase.started()) + " ms";
            text.append('\n').append(alias(phase.name())).append(" · ").append(messages.text("check.point." + phase.point()))
                    .append(" · ").append(status(phase.status())).append(" · ").append(time(phase.started())).append(" · ").append(duration);
        }
        details.setText(text.toString());
    }

    /** Releases periodic refresh and locale observation when the dockable is discarded or closed. */
    @Override public void close() {
        closed = true;
        polling.stop();
        language.localeProperty().removeListener(localeListener);
    }
}
