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
import javafx.scene.control.ComboBox;
import javafx.util.StringConverter;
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
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/** Presents manual runs, profile retention and per-phase evidence for the selected run. */
final class OperationsView extends VBox implements AutoCloseable {
    /** Serializes commands and supplies the persisted diagnostic history. */
    private final CheckSession checks;
    /** Publishes changes to the operator's selected language. */
    private final Localizer language;
    /** Translates check outcomes, durations and action labels. */
    private final Messages messages;
    /** Selects a configured or historical check profile. */
    private final ComboBox<CheckSession.Profile> profiles = new ComboBox<>();
    /** Stable identity used when reading and updating the selected profile. */
    private UUID profileId = CheckSession.LOCAL;
    /** Revision used to reject stale asynchronous history reads. */
    private long revision;
    /** Suppresses UI callbacks during model-driven control updates. */
    private boolean updating;
    /** Last confirmed retention setting for the current profile, in days. */
    private int confirmedDays = 30;
    /** Lists retained manual and scheduled executions. */
    private final ListView<CheckRun> runs = new ListView<>();
    /** Shows the phases and evidence of the selected run. */
    private final Label details = new Label();
    /** Reports failures while reading history or issuing commands. */
    private final Label error = new Label();
    /** Separately reports loss of the optional runner journal while local operations stay available. */
    private final Label runnerSource = new Label();
    /** Starts a manual run of the selected target. */
    private final Button start = new Button();
    /** Opens the editor for the selected network or mail target. */
    private final Button editTarget = new Button();
    /** Requests cancellation of the selected active run. */
    private final Button cancel = new Button();
    /** Edits how many days this profile retains completed runs. */
    private final Spinner<Integer> retention = new Spinner<>(1, 3650, 30);
    /** Schedules periodic history refreshes for the visible panel. */
    private final Timeline polling = new Timeline(new KeyFrame(Duration.seconds(1), event -> refresh()));
    /** Redraws localized check information after a language change. */
    private final ChangeListener<Locale> localeListener = (observable, before, after) -> {
        profiles.setConverter(profileNames());
        runs.refresh();
        showDetails();
    };
    /** Whether a history read is already outstanding. */
    private boolean reading;
    /** Whether disposal has disabled callbacks and refreshes. */
    private boolean closed;
    /** Newly started run to select on the next history refresh. */
    private UUID preferredRun;

    /**
     * Builds a tool view backed by the workspace-owned check session.
     * @param checks session shared by reopened dockables
     * @param language active language for dates and labels
     * @param messages localized workspace messages
     * @param owner supplier of the current profile for configuring authenticated measurements
     */
    OperationsView(CheckSession checks, Localizer language, Messages messages, java.util.function.Supplier<ProfileSessions.Context> owner) {
        this.checks = checks;
        this.language = language;
        this.messages = messages;
        setPadding(new Insets(6));
        setSpacing(4);
        profiles.setId("check-profile");
        profiles.setConverter(profileNames());
        profiles.accessibleTextProperty().bind(messages.observable("check.profile"));
        profiles.valueProperty().addListener((obs, old, selected) -> {
            if (updating || selected == null) return;
            switchProfile(selected.id());
        });
        retention.setId("check-retention");
        error.setId("check-error");
        runnerSource.setId("check-runner-source");
        runnerSource.textProperty().bind(messages.observable("check.runnerUnavailable"));
        runnerSource.setWrapText(true);
        runnerSource.setVisible(false);
        runnerSource.managedProperty().bind(runnerSource.visibleProperty());
        start.setId("start-check");
        start.textProperty().bind(messages.observable("check.start"));
        start.setDisable(true);
        start.setOnAction(event -> {
            start.setDisable(true);
            UUID requested = profileId;
            checks.start(requested).whenComplete((handle, failure) -> Platform.runLater(() -> {
                if (closed) return;
                if (failure != null) { showFailure(); refresh(); return; }
                if (requested.equals(profileId)) preferredRun = handle.id();
                report(handle.completion());
                refresh();
            }));
        });
        var addMail=new Button();
        addMail.setId("check-add-mail");addMail.textProperty().bind(messages.observable("mail.add"));
        addMail.setOnAction(event->editMail(null));
        var addTarget=new Button();
        addTarget.setId("check-add-target"); editTarget.setId("check-edit-target");
        addTarget.textProperty().bind(messages.observable("probe.add"));
        editTarget.textProperty().bind(messages.observable("probe.edit"));
        editTarget.setDisable(true);
        addTarget.setOnAction(event->editProtocol(null,owner.get()));
        editTarget.setOnAction(event->{ var selected=profiles.getValue(); if(selected!=null && selected.protocol()!=null) editProtocol(selected.protocol(),owner.get()); else if(selected!=null && selected.mail()!=null) editMail(selected.mail()); });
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
            if (updating) return;
            UUID requested = profileId;
            revision++;
            retention.setDisable(true);
            checks.retain(requested, days).whenComplete((ignored, failure) -> Platform.runLater(() -> {
                if (closed || !profileId.equals(requested)) return;
                if (failure != null) {
                    setDays(confirmedDays);
                    showFailure();
                }
                revision++;
                refresh();
            }));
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
        getChildren().addAll(new javafx.scene.layout.FlowPane(8,4, profiles, start, cancel, addTarget, addMail, editTarget, keep, retention), error, runnerSource, body);
        language.localeProperty().addListener(localeListener);
        polling.setCycleCount(Timeline.INDEFINITE);
        polling.play();
        refresh();
        showDetails();
    }

    /**
     * Commits one edited endpoint and selects it after the catalog write.
     * @param before existing target or null when adding
     * @param owner currently authenticated profile or null
     */
    private void editProtocol(de.neitzel.stalwartadminfx.checks.protocol.ProtocolTarget before,ProfileSessions.Context owner) {
        ProtocolEditor.show(getScene().getWindow(),messages,before,owner).ifPresent(target ->
            checks.save(target).whenComplete((ignored,error)->Platform.runLater(()->{
                if(closed) return;
                if(error!=null) { showFailure(); return; }
                switchProfile(target.id());
            })));
    }

    /**
     * Adds or edits a delivery target and selects it after persistence.
     * @param before target to edit, or null when adding
     */
    private void editMail(de.neitzel.stalwartadminfx.checks.mail.MailTarget before) {
        MailEditor.show(getScene().getWindow(),messages,before).ifPresent(target ->
            checks.save(target).whenComplete((ignored,error)->Platform.runLater(()->{
                if(closed) return;
                if(error!=null){ showFailure(); return; }
                switchProfile(target.id());
            })));
    }

    /**
     * Renders configured names and supplies a distinct label for each historical owner.
     * @return display converter for the non-editable profile selector
     */
    private StringConverter<CheckSession.Profile> profileNames() {
        return new StringConverter<>() {
            @Override public String toString(CheckSession.Profile profile) {
                if (profile == null) return "";
                if (profile.name() != null) return profile.name();
                return profile.directory() != null ? alias(profile.target()) : alias(profile.target()) + " · " + profile.id();
            }
            @Override public CheckSession.Profile fromString(String value) {
                throw new UnsupportedOperationException("Profiles are selected from the list");
            }
        };
    }

    /**
     * Clears the former profile immediately and requests the new owner's saved state.
     * @param selected stable identity selected by the operator
     */
    private void switchProfile(UUID selected) {
        profileId = selected;
        revision++;
        preferredRun = null;
        retention.setDisable(true);
        start.setDisable(true);
        runs.getItems().clear();
        showDetails();
        refresh();
    }

    /**
     * Selects a matching profile from a directory or queue link without starting a measurement.
     * @param id configured check profile to display, including when the first catalog read is pending
     */
    void selectTarget(UUID id) {
        var choice = profiles.getItems().stream().filter(profile -> profile.id().equals(id)).findFirst();
        if (choice.isPresent()) profiles.setValue(choice.get());
        else switchProfile(id);
    }

    /**
     * Applies a committed or restored setting without issuing another retention command.
     * @param value confirmed days to display
     */
    private void setDays(int value) {
        updating = true;
        try { retention.getValueFactory().setValue(value); }
        finally { updating = false; }
    }

    /**
     * Publishes a command's outcome on the FX thread while the view still exists.
     * @param command operation to observe without blocking
     */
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
        long requested = revision;
        checks.read(profileId).whenComplete((state, failure) -> Platform.runLater(() -> {
            reading = false;
            if (closed) return;
            if (requested != revision) { refresh(); return; }
            if (failure != null) { showFailure(); return; }
            runnerSource.setVisible(state.runnerUnavailable());
            var choice = state.profiles().stream().filter(profile -> profile.id().equals(profileId)).findFirst();
            if (!profiles.getItems().equals(state.profiles())) {
                updating = true;
                try {
                    profiles.getItems().setAll(state.profiles());
                    profiles.setValue(choice.orElse(state.profiles().getFirst()));
                } finally { updating = false; }
            }
            if (choice.isEmpty()) { switchProfile(profiles.getValue().id()); return; }
            start.setDisable(!choice.get().runnable());
            editTarget.setDisable(choice.get().protocol() == null && choice.get().mail()==null);
            confirmedDays = state.days();
            setDays(confirmedDays);
            retention.setDisable(false);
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

    /**
     * Formats a recorded time using the active display language and the desktop's time zone.
     * @param millis UTC epoch milliseconds
     * @return localized date and time
     */
    private String time(long millis) {
        return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(language.getLocale())
                .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis));
    }

    /**
     * Resolves a known alias for a target or step.
     * @param value public configuration identifier
     * @return translated label or the original alias
     */
    private String alias(String value) {
        String key = "check.alias." + value;
        return messages.defines(key) ? messages.text(key) : value;
    }

    /**
     * Localizes the stage or run status.
     * @param value recorded state
     * @return translated status label
     */
    private String status(CheckRun.Status value) { return messages.text("check.status." + value.name()); }

    /** Describes the selected run and its observed phases, including the latest successful measurement. */
    private void showDetails() {
        var run = runs.getSelectionModel().getSelectedItem();
        cancel.setDisable(run == null || run.measurementId()!=null || run.status() != CheckRun.Status.RUNNING);
        if (run == null) { details.setText(messages.text("check.empty")); return; }
        String success = run.lastSuccess().map(phase -> alias(phase.name()) + " · " +
                messages.text("check.point." + phase.point())).orElse(messages.text("check.none"));
        var text = new StringBuilder(messages.text("check.last", success));
        text.append('\n').append(messages.text("check.identity", run.id().toString(), run.profile().toString()));
        if (run.measurementId()!=null) text.append('\n').append(messages.text("check.runner",run.measurementId()));
        text.append('\n').append(messages.text("check.interval", time(run.started()), time(run.deadline()),
                messages.text("check.source." + run.source())));
        for (var phase : run.steps()) {
            String duration = phase.ended() == null ? "…" : (phase.ended() - phase.started()) + " ms";
            text.append('\n').append(alias(phase.name())).append(" · ").append(messages.text("check.point." + phase.point()))
                    .append(" · ").append(status(phase.status())).append(" · ").append(time(phase.started())).append(" · ").append(duration);
            if (!phase.evidence().isEmpty()) {
                String[] fields=phase.evidence().split(" ",2);
                String key="probe.result."+fields[0];
                text.append("\n    ").append(messages.defines(key)?messages.text(key)+(fields.length>1?" "+fields[1]:""):phase.evidence());
            }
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
