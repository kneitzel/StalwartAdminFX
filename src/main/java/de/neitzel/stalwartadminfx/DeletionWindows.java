package de.neitzel.stalwartadminfx;

import de.neitzel.fx.i18n.Messages;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.*;

/** Owns at most one model and one deletion preview per authenticated namespace and domain. */
final class DeletionWindows implements AutoCloseable {
    /**
     * Identifies a history retained only in the running process.
     *
     * @param namespace authenticated profile, server and account scope
     * @param domain registry domain ID
     */
    private record Key(String namespace, String domain) {}

    private final ProfileSessions sessions;
    private final Messages messages;
    private final Runnable reload;
    private final Map<Key, Entry> entries = new HashMap<>();

    /**
     * Creates a set of deletion previews for one workbench.
     *
     * @param sessions active session service
     * @param messages localized workbench labels
     * @param reload refreshes directory tabs after a pass
     */
    DeletionWindows(ProfileSessions sessions, Messages messages, Runnable reload) {
        this.sessions = sessions;
        this.messages = messages;
        this.reload = reload;
    }

    /**
     * Opens or focuses the existing modeless preview for a domain. Opening performs reads only.
     *
     * @param owner current verified identity
     * @param domain selected registry domain
     * @param parent owning workspace window
     */
    void open(
            ProfileSessions.Context owner,
            de.neitzel.net.jmap.stalwart.directory.DirectoryDomain domain,
            Window parent) {
        if (owner == null
                || owner != sessions.current()
                || !owner.allows("sysDomainDestroy")
                || !owner.schema().qualifiedForWrites()) return;
        var key = new Key(owner.namespace(), domain.id());
        var entry = entries.computeIfAbsent(key, k -> new Entry());
        if (entry.window != null) {
            entry.window.toFront();
            entry.window.requestFocus();
            return;
        }
        var registry = new DeletionRegistry(sessions, owner, domain.id());
        if (entry.run == null)
            entry.run =
                    new DomainDeletion(
                            registry,
                            v ->
                                    Platform.runLater(
                                            () -> {
                                                if (entry.window != null
                                                        && entry.owner == sessions.current())
                                                    entry.render(entry.run.view());
                                            }));
        else entry.run.bind(registry);
        entry.owner = owner;
        entry.title = Objects.toString(domain.name(), domain.id()) + " [" + domain.id() + "]";
        entry.show(parent);
        entry.run.refresh();
    }

    /** Detaches all open windows on logout or a changed permission generation. */
    void lock() {
        for (var e : entries.values())
            if (e.window != null) {
                e.run.cancel();
                e.window.close();
            }
    }

    /** Releases all session-bound views and transient history when the workspace closes. */
    @Override
    public void close() {
        lock();
        entries.clear();
    }

    /** One FX window and its transient per-domain operation history. */
    private final class Entry {
        /** Creates an empty holder before the first authenticated preview. */
        private Entry() {}

        DomainDeletion run;
        ProfileSessions.Context owner;
        Stage window;
        String title;
        final Label report = new Label();
        final ListView<DomainDeletion.Row> rows = new ListView<>();
        final Button all = new Button(),
                none = new Button(),
                read = new Button(),
                start = new Button(),
                stop = new Button();
        final InvalidationListener locale = unused -> render(run.view());

        /**
         * Opens or reopens the window with its current session and locale.
         *
         * @param parent owning stage for keyboard focus and lifecycle
         */
        void show(Window parent) {
            window = new Stage();
            window.initOwner(parent);
            rows.setId("deletionRows");
            report.setId("deletionReport");
            report.setWrapText(true);
            all.setId("deletionAll");
            none.setId("deletionNone");
            read.setId("deletionRead");
            start.setId("deletionStart");
            stop.setId("deletionStop");
            rows.setCellFactory(
                    v ->
                            new ListCell<>() {
                                final CheckBox mark = new CheckBox();

                                {
                                    mark.setOnAction(
                                            e -> {
                                                var row = getItem();
                                                if (row != null)
                                                    run.select(row.step(), mark.isSelected());
                                            });
                                }

                                @Override
                                protected void updateItem(DomainDeletion.Row row, boolean empty) {
                                    super.updateItem(row, empty);
                                    if (empty || row == null) {
                                        setGraphic(null);
                                        setText(null);
                                        return;
                                    }
                                    var step = row.step();
                                    mark.setSelected(row.selected());
                                    mark.setDisable(!row.markable());
                                    String effect =
                                            step.effect() == DeletionPlan.Effect.DESTROY
                                                    ? "del.destroy." + step.kind()
                                                    : "del." + step.effect();
                                    String caption =
                                            messages.text(effect)
                                                    + " · "
                                                    + step.label()
                                                    + " · "
                                                    + messages.text("del." + row.status());
                                    mark.setAccessibleText(caption);
                                    setText(caption);
                                    setGraphic(mark);
                                }
                            });
            all.setOnAction(e -> run.selectAll(true));
            none.setOnAction(e -> run.selectAll(false));
            read.setOnAction(e -> run.refresh());
            start.setOnAction(
                    e ->
                            run.start()
                                    .thenRun(
                                            () ->
                                                    Platform.runLater(
                                                            () -> {
                                                                if (owner != null
                                                                        && owner
                                                                                == sessions
                                                                                        .current())
                                                                    reload.run();
                                                            })));
            stop.setOnAction(e -> run.cancel());
            var bar = new FlowPane(8, 8, all, none, read, start, stop);
            var box = new VBox(10, report, rows, bar);
            box.setPadding(new Insets(12));
            VBox.setVgrow(rows, Priority.ALWAYS);
            window.setScene(new Scene(box, 790, 480));
            messages.localizer().localeProperty().addListener(locale);
            window.setOnHidden(
                    e -> {
                        run.detach();
                        messages.localizer().localeProperty().removeListener(locale);
                        window = null;
                        owner = null;
                        rows.getItems().clear();
                        report.setText("");
                    });
            render(run.view());
            window.show();
        }

        /**
         * Updates the rows and buttons for the authenticated operation.
         *
         * @param state immutable run snapshot shown only with its owning session active
         */
        void render(DomainDeletion.View state) {
            if (window == null || owner != sessions.current()) return;
            window.setTitle(
                    messages.text("del.open") + " · " + title + " · " + owner.profile().name());
            report.setText(
                    owner.profile().name()
                            + " · "
                            + owner.session().username()
                            + " · "
                            + title
                            + " · "
                            + messages.text(state.reason()));
            all.setText(messages.text("del.all"));
            none.setText(messages.text("del.none"));
            read.setText(messages.text("del.read"));
            start.setText(messages.text("del.start"));
            stop.setText(messages.text("del.stop"));
            all.setDisable(state.rows().stream().noneMatch(DomainDeletion.Row::markable));
            none.setDisable(all.isDisabled());
            read.setDisable(state.busy());
            start.setDisable(
                    state.busy()
                            || state.needsRead()
                            || state.reason().equals("del.protected")
                            || state.rows().stream()
                                    .noneMatch(
                                            r ->
                                                    r.selected()
                                                            && r.status()
                                                                    == DomainDeletion.Status.OPEN));
            stop.setDisable(!state.busy());
            rows.getItems().setAll(state.rows());
            rows.refresh();
        }
    }
}
