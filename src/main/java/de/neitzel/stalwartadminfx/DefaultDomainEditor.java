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
    /** Docking address containing the expected profile namespace. */
    private final String location;
    /** Localizes domain choices, actions and progress messages. */
    private final Messages messages;
    /** Provides authenticated transport for the bound profile. */
    private final ProfileSessions sessions;
    /** Observed session whose changes invalidate the current preview. */
    private final ReadOnlyObjectProperty<ProfileSessions.Context> context;
    /** Reloads the directory after a confirmed change. */
    private final Runnable refreshDirectory;
    /** Root of the docked settings form. */
    private final VBox content = new VBox(8);
    /** Displays the last observed default domain. */
    private final Label original = new Label();
    /** Displays the translated read or write outcome. */
    private final Label status = new Label();
    /** Selects a replacement from the loaded registry domains. */
    private final ComboBox<String> target = new ComboBox<>();
    /** Records explicit approval of the proposed replacement. */
    private final CheckBox confirm = new CheckBox();
    /** Starts the confirmed write and readback. */
    private final Button apply = new Button();
    /** Requests a fresh configuration snapshot. */
    private final Button refresh = new Button();
    /** Settings tab installed in the docking manager. */
    private final Dockable dock;
    /** Rebinds the form whenever the authenticated identity changes. */
    private final InvalidationListener sessionChanged = ignored -> bind();
    /** Renders labels and messages in the newly selected language. */
    private final InvalidationListener languageChanged = ignored -> render();
    /** Profile identity that supplied the displayed snapshot. */
    private ProfileSessions.Context owner;
    /** Backend bound to the current editor revision. */
    private DefaultDomainBackend service;
    /** Token used to discard results from prior bindings. */
    private volatile long revision;
    /** Whether a read or write currently owns the form. */
    private boolean busy;
    /** Whether the current snapshot can be used for a proposal. */
    private boolean ready;
    /** Last observed default-domain identifier used for comparison. */
    private String before;
    /** Translation key for the latest editor outcome. */
    private String message = "profile.locked";
    /** Display names keyed by each candidate domain's registry ID. */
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
        /**
         * Carries one background read back to the active editor revision.
         * @param current observed default-domain ID
         * @param choices eligible domain IDs mapped to display names
         */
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
