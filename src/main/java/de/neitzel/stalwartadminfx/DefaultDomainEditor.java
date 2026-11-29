package de.neitzel.stalwartadminfx;

import de.neitzel.fx.docking.*;
import de.neitzel.fx.i18n.Messages;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Identity-scoped settings editor for explicitly confirmed changes to Stalwart's default domain. */
final class DefaultDomainEditor {
    private final String location;
    private final Messages messages;
    private final ProfileSessions sessions;
    private final ReadOnlyObjectProperty<ProfileSessions.Context> context;
    private final Runnable refreshDirectory;
    private final VBox content = new VBox(8);
    private final Label original = new Label(), status = new Label();
    private final ComboBox<String> target = new ComboBox<>();
    private final CheckBox confirm = new CheckBox();
    private final Button apply = new Button(), refresh = new Button();
    private final Dockable dock;
    private final InvalidationListener sessionChanged = ignored -> bind();
    private final InvalidationListener languageChanged = ignored -> render();
    private ProfileSessions.Context owner;
    private DefaultDomainBackend service;
    private volatile long revision;
    private boolean busy, ready;
    private String before, message = "profile.locked";
    private Map<String, String> names = Map.of();

    /**
     * Opens a persistent settings location guarded by the currently authenticated profile.
     * @param location profile- and identity-qualified layout ID
     * @param sessions session guard
     * @param context currently displayed management identity
     * @param messages application translations
     * @param refreshDirectory reloads open directory views after independent readback
     */
    DefaultDomainEditor(
            String location,
            ProfileSessions sessions,
            ReadOnlyObjectProperty<ProfileSessions.Context> context,
            Messages messages,
            Runnable refreshDirectory) {
        this.location = location;
        this.sessions = sessions;
        this.context = context;
        this.messages = messages;
        this.refreshDirectory = refreshDirectory;
        dock = new Dockable(new DockableId(location), content);
        content.setPadding(new Insets(12));
        status.setWrapText(true);
        target.setId("defaultDomainTarget");
        confirm.setId("defaultDomainConfirm");
        apply.setId("defaultDomainApply");
        refresh.setId("defaultDomainRefresh");
        original.setId("defaultDomainOriginal");
        status.setId("defaultDomainStatus");
        target.setConverter(
                new StringConverter<>() {
                    @Override
                    public String toString(String id) {
                        return id == null ? "" : names.getOrDefault(id, id);
                    }

                    @Override
                    public String fromString(String text) {
                        return null;
                    }
                });
        target.valueProperty()
                .addListener(
                        (o, old, value) -> {
                            confirm.setSelected(false);
                            render();
                        });
        confirm.selectedProperty().addListener((o, old, value) -> render());
        apply.setOnAction(e -> save());
        refresh.setOnAction(e -> load());
        content.getChildren().addAll(original, target, confirm, apply, refresh, status);
        context.addListener(sessionChanged);
        messages.localizer().localeProperty().addListener(languageChanged);
        dock.setOnClosed(this::close);
        dock.setOnDiscarded(this::close);
        bind();
    }

    /** Exposes the persistent workspace tab.
     * @return dockable that owns the editor and its subscriptions */
    Dockable dockable() {
        return dock;
    }

    /** Disposes callbacks and invalidates pending worker results before clearing the view. */
    private void close() {
        revision++;
        context.removeListener(sessionChanged);
        messages.localizer().localeProperty().removeListener(languageChanged);
        owner = null;
        service = null;
    }

    /** Replaces all prior-session data before binding an authenticated profile. */
    private void bind() {
        long token = ++revision;
        owner = context.get();
        ready = false;
        busy = false;
        before = null;
        names = Map.of();
        service = null;
        target.getItems().clear();
        target.setValue(null);
        confirm.setSelected(false);
        if (owner == null
                || !location.equals("server-" + owner.namespace() + "-SETTINGS")
                || !owner.allows("sysSystemSettingsGet")) {
            owner = null;
            message = "profile.locked";
            render();
            return;
        }
        service = new DefaultDomainBackend(sessions, owner, () -> revision == token);
        load();
    }

    /** Loads a comparison baseline and enabled targets. Retains the draft when it remains eligible. */
    private void load() {
        if (service == null || busy) return;
        var backend = service;
        var proposed = target.getValue();
        busy = true;
        ready = false;
        confirm.setSelected(false);
        message = "defaultDomain.loading";
        render();
        record Snapshot(String current, Map<String, String> choices) {}
        run(
                () -> new Snapshot(backend.current(), backend.choices()),
                snapshot -> {
                    before = snapshot.current();
                    names = snapshot.choices();
                    target.getItems().setAll(names.keySet());
                    target.setValue(
                            proposed != null && names.containsKey(proposed) ? proposed : null);
                    ready = true;
                    message = backend.allowed() ? "defaultDomain.choose" : "defaultDomain.BLOCKED";
                });
    }

    /** Verifies the displayed comparison and dispatches one active change with independent readback. */
    private void save() {
        if (busy || !ready || service == null || !service.allowed() || !confirm.isSelected())
            return;
        String proposed = target.getValue(), baseline = before;
        if (proposed == null || Objects.equals(proposed, baseline)) return;
        var backend = service;
        long token = revision;
        busy = true;
        ready = false;
        message = "defaultDomain.saving";
        confirm.setSelected(false);
        render();
        run(
                () ->
                        DefaultDomainChange.apply(
                                backend,
                                baseline,
                                proposed,
                                stage ->
                                        Platform.runLater(
                                                () -> {
                                                    if (token == revision) {
                                                        message = "defaultDomain." + stage;
                                                        render();
                                                    }
                                                })),
                result -> {
                    message = "defaultDomain." + result.stage();
                    if (result.stage() != DefaultDomainChange.Stage.UNKNOWN)
                        before = result.observed();
                    if (result.stage() == DefaultDomainChange.Stage.RECONCILED
                            || result.stage() == DefaultDomainChange.Stage.VERIFIED) {
                        ready = true;
                        refreshDirectory.run();
                    } else if (result.stage() == DefaultDomainChange.Stage.CONFLICT
                            || result.stage() == DefaultDomainChange.Stage.DIFFERENT) {
                        refreshDirectory.run();
                    }
                });
    }

    /**
     * Runs one remote action off the FX thread, rejecting a response that belongs to a closed or replaced view.
     * @param work backend operation
     * @param accept handler for the current view
     * @param <T> result type
     */
    private <T> void run(Supplier<T> work, Consumer<T> accept) {
        long token = revision;
        Thread.startVirtualThread(
                () -> {
                    try {
                        var result = work.get();
                        Platform.runLater(
                                () -> {
                                    if (token == revision && sessions.current() == owner) {
                                        busy = false;
                                        accept.accept(result);
                                        render();
                                    }
                                });
                    } catch (RuntimeException failure) {
                        Platform.runLater(
                                () -> {
                                    if (token == revision) {
                                        busy = false;
                                        ready = false;
                                        message = "defaultDomain.unreadable";
                                        render();
                                    }
                                });
                    }
                });
    }

    /** Updates the localized comparison, lifecycle state and command eligibility. */
    private void render() {
        dock.setTitle(messages.text("openSettings"));
        original.setText(
                messages.text(
                        "defaultDomain.original",
                        before == null ? "—" : names.getOrDefault(before, before)));
        String proposed = target.getValue();
        confirm.setText(
                messages.text(
                        "defaultDomain.confirm",
                        before == null ? "—" : names.getOrDefault(before, before),
                        proposed == null ? "—" : names.getOrDefault(proposed, proposed)));
        boolean editable = ready && !busy && service != null && service.allowed();
        target.setAccessibleText(messages.text("defaultDomain.choose"));
        target.setDisable(!editable);
        confirm.setDisable(!editable || proposed == null || Objects.equals(before, proposed));
        refresh.setText(messages.text("dir.refresh"));
        refresh.setDisable(busy || owner == null);
        apply.setText(messages.text("defaultDomain.apply"));
        apply.setDisable(confirm.isDisabled() || !confirm.isSelected());
        status.setText(messages.text(message));
    }
}
