package de.neitzel.stalwartadminfx;

import de.neitzel.fx.docking.Dockable;
import de.neitzel.fx.docking.DockableId;
import de.neitzel.fx.i18n.Messages;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.util.*;
import java.util.function.Consumer;

/**
 * Directory view model and dockable lifecycle. An index and selections belong to one authenticated
 * context.
 */
final class DirectoryWorkspace implements AutoCloseable {
    final Messages messages;
    final ReadOnlyObjectProperty<ProfileSessions.Context> context;
    final SimpleObjectProperty<DirectoryLoad.State> state = new SimpleObjectProperty<>();
    final SimpleObjectProperty<DirectoryIndex.Row> selected = new SimpleObjectProperty<>();
    final DeletionWindows deletions;
    private final ProfileSessions sessions;
    private final Consumer<String> open;
    private DirectoryLoad load;
    private DirectoryBrowser browser;
    private long generation;
    private int views;
    private final InvalidationListener switchOwner = ignored -> reset();

    /**
     * Composes one directory workspace.
     *
     * @param sessions guarded session service
     * @param context currently verified FX session property
     * @param messages workbench translations
     * @param open docking command for a stable object ID
     */
    DirectoryWorkspace(
            ProfileSessions sessions,
            ReadOnlyObjectProperty<ProfileSessions.Context> context,
            Messages messages,
            Consumer<String> open) {
        this.sessions = sessions;
        this.context = context;
        this.messages = messages;
        this.open = open;
        deletions = new DeletionWindows(sessions, messages, this::reload);
        context.addListener(switchOwner);
    }

    /**
     * Invalidates prior-generation requests and removes their index and selection before another
     * login.
     */
    private void reset() {
        deletions.lock();
        generation++;
        if (load != null) load.cancel();
        load = null;
        selected.set(null);
        state.set(null);
        if (views > 0) reload();
    }

    /** Opens the scoped directory and focuses its search field after docking has selected it. */
    void search() {
        var owner = context.get();
        if (owner == null || owner != sessions.current() || !owner.allows("sysDomainQuery")) return;
        open.accept("server-" + owner.namespace() + "-DIRECTORY");
        Platform.runLater(
                () -> {
                    if (context.get() == owner && owner == sessions.current() && browser != null)
                        browser.focusSearch();
                });
    }

    /** Reloads all permitted collections against the currently active identity. */
    void reload() {
        var owner = context.get();
        if (owner == null || !owner.allows("sysDomainQuery")) return;
        long token = ++generation;
        if (load != null) load.cancel();
        var next =
                new DirectoryLoad(
                        sessions,
                        owner,
                        progress ->
                                Platform.runLater(
                                        () -> {
                                            if (token == generation
                                                    && sessions.current() == owner
                                                    && context.get() == owner) state.set(progress);
                                        }));
        load = next;
        next.start();
    }

    /** Stops the current scan and keeps the resulting partial index visible. */
    void cancel() {
        if (load != null) load.cancel();
    }

    /** Retains the index for a directory view and starts the first applicable scan. */
    private void attach() {
        views++;
        if (load == null && context.get() != null) reload();
    }

    /** Releases the index and stops its transport when the final directory view closes. */
    private void detach() {
        if (--views == 0) {
            generation++;
            if (load != null) load.cancel();
            load = null;
            state.set(null);
            selected.set(null);
        }
    }

    /**
     * Resolves an open location against the currently verified session.
     *
     * @param id scoped layout ID
     * @return verified context for this view, or null when locked
     */
    ProfileSessions.Context owner(String id) {
        var owner = context.get();
        if (owner == null || owner != sessions.current() || !owner.allows("sysDomainQuery"))
            return null;
        return (id.equals("server-" + owner.namespace() + "-DIRECTORY")
                        || id.startsWith("directory-" + owner.namespace() + "-"))
                ? owner
                : null;
    }

    /**
     * Executes a directory action or opens an editor for the current selection.
     *
     * @param row selected record or command
     */
    void activate(DirectoryIndex.Row row) {
        var owner = context.get();
        var current = state.get();
        if (row == null
                || owner == null
                || owner != sessions.current()
                || current == null
                || current.index().row(row.key()) != row) return;
        if (row.kind() == DirectoryIndex.Kind.ACTION) {
            if ("action:queue".equals(row.key()))
                open.accept("server-" + owner.namespace() + "-QUEUE");
            else reload();
            return;
        }
        selected.set(row);
        open.accept(DirectoryLocation.object(owner, row.key()));
    }

    /**
     * Resolves a catalog message using the current workbench locale.
     *
     * @param key localized catalog key
     * @param args substitutions
     * @return translated text
     */
    String text(String key, Object... args) {
        return messages.text(key, args);
    }

    /**
     * Returns the caption shown in the grid and editor tab.
     *
     * @param row indexed selection
     * @return localized action label or original registry name
     */
    String name(DirectoryIndex.Row row) {
        return row.kind() == DirectoryIndex.Kind.ACTION ? text(row.label()) : row.label();
    }

    /**
     * Formats a detail value according to its server or catalog origin.
     *
     * @param value symbolic UI value or server data
     * @return localized display text
     */
    String value(DirectoryIndex.Detail value) {
        return value.localized() ? text(value.value()) : value.value();
    }

    /**
     * Summarizes indexing progress, missing permissions and partial results.
     *
     * @param progress source-level index coverage
     * @return localized load, rights and completeness status
     */
    String progress(DirectoryLoad.State progress) {
        if (progress == null) return text("dir.loading");
        var issue = new ArrayList<String>();
        progress.issues().forEach((k, v) -> issue.add(text("dir." + k) + " · " + text(v)));
        var status =
                progress.cancelled()
                        ? text("dir.cancelled")
                        : progress.done()
                                ? text("dir.ready")
                                : text(
                                        "dir.scan",
                                        progress.source() == null
                                                ? ""
                                                : text("dir." + progress.source()),
                                        progress.loaded(),
                                        progress.total() < 0
                                                ? "…"
                                                : Integer.toString(progress.total()));
        if (!issue.isEmpty() || progress.cancelled())
            status += " · " + text("dir.incomplete") + " " + String.join(", ", issue);
        return status;
    }

    /**
     * Creates a guarded root grid or object editor for a saved location.
     *
     * @param id validated root or object location
     * @return an identity-gated dockable
     */
    Dockable dockable(String id) {
        boolean root = id.endsWith("-DIRECTORY");
        var holder = new BorderPane();
        var dock = new Dockable(new DockableId(id), holder);
        class Binding {
            DirectoryBrowser grid;
            DirectoryDetails details;
            ProfileSessions.Context previous;

            void refresh() {
                var owner = owner(id);
                if (owner == null) {
                    dispose();
                    previous = null;
                    var locked = new Label(text("profile.locked"));
                    locked.setId("areaAccess");
                    holder.setCenter(locked);
                    dock.setTitle(text("openDirectory"));
                    return;
                }
                if (previous != owner) {
                    dispose();
                    previous = owner;
                    if (root) {
                        grid = new DirectoryBrowser(DirectoryWorkspace.this, owner);
                        browser = grid;
                        holder.setCenter(grid);
                    } else {
                        details = new DirectoryDetails(DirectoryWorkspace.this);
                        holder.setCenter(details);
                    }
                }
                var progress = state.get();
                if (root) {
                    grid.display(progress);
                    dock.setTitle(text("openDirectory") + " · " + owner.profile().name());
                } else {
                    var row = progress == null ? null : progress.index().editor(id);
                    details.show(row, progress);
                    if (row == null && progress != null && progress.done()) details.missingRecord();
                    dock.setTitle(
                            (row == null ? text("dir.object") : name(row))
                                    + " · "
                                    + owner.profile().name());
                }
            }

            void dispose() {
                if (grid != null) {
                    if (browser == grid) browser = null;
                    grid.close();
                    grid = null;
                }
                details = null;
            }
        }
        var binding = new Binding();
        InvalidationListener listener = unused -> binding.refresh();
        context.addListener(listener);
        state.addListener(listener);
        messages.localizer().localeProperty().addListener(listener);
        attach();
        binding.refresh();
        Runnable release =
                () -> {
                    context.removeListener(listener);
                    state.removeListener(listener);
                    messages.localizer().localeProperty().removeListener(listener);
                    binding.dispose();
                    detach();
                };
        dock.setOnClosed(release);
        dock.setOnDiscarded(release);
        return dock;
    }

    /**
     * Creates the tool window following the current directory selection.
     *
     * @return the right-side selection inspector shared by directory browsers
     */
    Dockable inspector() {
        var view = new DirectoryDetails(this);
        view.inspectorIds();
        var dock = new Dockable(new DockableId("inspector"), view);
        dock.titleProperty().bind(messages.observable("inspector"));
        Runnable render =
                () -> {
                    var current = state.get();
                    var sel = selected.get();
                    var row =
                            sel == null || current == null ? null : current.index().row(sel.key());
                    if (context.get() == null || context.get() != sessions.current()) row = null;
                    view.show(row, current);
                };
        InvalidationListener listener = unused -> render.run();
        selected.addListener(listener);
        state.addListener(listener);
        messages.localizer().localeProperty().addListener(listener);
        render.run();
        Runnable release =
                () -> {
                    selected.removeListener(listener);
                    state.removeListener(listener);
                    messages.localizer().localeProperty().removeListener(listener);
                    dock.titleProperty().unbind();
                };
        dock.setOnClosed(release);
        dock.setOnDiscarded(release);
        return dock;
    }

    /** Disposes the load and disconnects session notifications. */
    @Override
    public void close() {
        deletions.close();
        context.removeListener(switchOwner);
        generation++;
        cancel();
        selected.set(null);
        state.set(null);
    }
}
