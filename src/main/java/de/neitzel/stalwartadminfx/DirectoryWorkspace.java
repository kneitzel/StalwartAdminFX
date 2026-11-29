package de.neitzel.stalwartadminfx;

import de.neitzel.fx.docking.Dockable;
import de.neitzel.fx.docking.DockableId;
import de.neitzel.fx.i18n.Messages;
import de.neitzel.net.jmap.stalwart.directory.DirectoryDomain;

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
    /** Localized text shared by the directory grid, editors and inspector. */
    final Messages messages;
    /** Current verified identity on the JavaFX application thread. */
    final ReadOnlyObjectProperty<ProfileSessions.Context> context;
    /** Current progress and immutable index published by the active directory scan. */
    final SimpleObjectProperty<DirectoryLoad.State> state = new SimpleObjectProperty<>();
    /** Session-scoped directory row displayed in the relationship inspector. */
    final SimpleObjectProperty<DirectoryIndex.Row> selected = new SimpleObjectProperty<>();
    /** Owns the guarded preview and execution windows for this directory. */
    final DeletionWindows deletions;
    /** Owns the authenticated identity used for directory operations. */
    private final ProfileSessions sessions;
    /** Opens or focuses a dockable by its canonical address. */
    private final Consumer<String> open;
    /** Opens the operations tool for a verified recipient domain and session. */
    final java.util.function.BiConsumer<ProfileSessions.Context, String> diagnostic;
    /** Open setup windows keyed by domain ID for the current session. */
    private final java.util.Map<String,DomainSetupWindow> setups = new java.util.HashMap<>();
    /** Active directory read, retained for cancellation and refresh. */
    private DirectoryLoad load;
    /** Visible search view receiving updates from the current index. */
    private DirectoryBrowser browser;
    /** Revision used to discard results from superseded directory reads. */
    private long generation;
    /** Number of attached directory views sharing this workspace. */
    private int views;
    /** Clears the prior identity's data on session changes. */
    private final InvalidationListener switchOwner = ignored -> reset();

    /**
     * Composes one directory workspace.
     *
     * @param sessions guarded session service
     * @param context currently verified FX session property
     * @param messages workbench translations
     * @param diagnostic opens a selected domain's matching check profiles
     * @param open docking command for a stable object ID
     */
    DirectoryWorkspace(
            ProfileSessions sessions,
            ReadOnlyObjectProperty<ProfileSessions.Context> context,
            Messages messages,
            Consumer<String> open, java.util.function.BiConsumer<ProfileSessions.Context, String> diagnostic) {
        this.diagnostic = diagnostic;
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
        closeSetups();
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

    /**
     * Opens the registered domain for a selected queue recipient. If the directory has not yet been
     * read or does not contain the domain, opens the domain search with the recipient's DNS name.
     *
     * @param owner session that supplied the selected envelope
     * @param address exact selected SMTP recipient address
     */
    void showRecipientDomain(ProfileSessions.Context owner, String address) {
        if (owner == null
                || owner != context.get()
                || owner != sessions.current()
                || !owner.allows("sysDomainQuery")
                || !owner.allows("sysDomainGet")) return;
        int at = address.lastIndexOf('@');
        if (at < 1 || at == address.length() - 1) return;
        String dns = address.substring(at + 1);
        var progress = state.get();
        var domain = progress == null ? null : progress.index().domain(dns);
        if (domain != null) {
            activate(domain);
        } else {
            open.accept("server-" + owner.namespace() + "-DIRECTORY");
            if (owner == sessions.current() && owner == context.get() && browser != null)
                browser.findDomain(dns);
        }
    }

    /** Checks whether a selected index row has a qualified directory editor.
     * @param row selected row, null for the directory creation toolbar
     * @return true when the current identity may open this draft for inspection
     */
    boolean editable(DirectoryIndex.Row row) {
        if (context.get() == null || context.get() != sessions.current() || state.get() == null) {
            return false;
        }
        return row == null || switch (row.kind()) {
            case DOMAIN, USER, GROUP, RESOURCE, LIST, ALIAS -> true;
            default -> false;
        };
    }

    /** Opens a profile-bound draft with independent preflight and readback.
     * @param row selected object, or null to create an object
     * @param parent invoking workbench window
     */
    void edit(DirectoryIndex.Row row, javafx.stage.Window parent) {
        if (!editable(row)) return;
        var index = state.get().index();
        if (row != null) {
            row = index.row(row.key());
            if (row == null) return;
        }
        new DirectoryEditDialog(this, sessions, index, row, parent);
    }

    /** Opens or resumes the guided setup for the exact confirmed primary domain.
     * @param owner originating identity
     * @param id domain ID from the verified result or index
     * @param name confirmed primary DNS name
     * @param parent parent workbench window
     */
    void setup(ProfileSessions.Context owner,String id,String name,javafx.stage.Window parent){
        if (owner == null || owner != sessions.current() || owner != context.get() ||
                !owner.allows("sysDomainGet") || name == null || name.isBlank()) return;
        var previous=setups.get(id);
        if(previous!=null && !previous.represents(name)){
            setups.remove(id);
            previous.close();
        }
        var panel=setups.computeIfAbsent(id,k->new DomainSetupWindow(this,sessions,owner,id,name,parent,()->{
            if(owner==sessions.current())open.accept(DirectoryLocation.object(owner,"d:"+id));
        }));panel.show();
    }

    /** Clears domain setup selection and measurements when leaving the originating identity. */
    private void closeSetups(){setups.values().forEach(DomainSetupWindow::close);setups.clear();}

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

    /** Refreshes the shared directory index when an attached editor or browser displays it. */
    void refreshIfOpen(){ if (views > 0) reload(); }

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
     * Resolves the queue for a domain or a selected DNS alias against the active index and current
     * permissions. An invalid DNS name, stale row or inaccessible queue yields no navigation
     * target.
     *
     * @param domain originating domain row
     * @param detail selected field, or null to use the primary name
     * @return scoped queue docking address, or null if the address cannot be opened
     */
    String queueLocation(DirectoryIndex.Row domain, DirectoryIndex.Detail detail) {
        var owner = context.get();
        var dns = diagnosticDomain(domain, detail);
        if (dns == null || !owner.allows("sysQueuedMessageQuery") || !owner.allows("sysQueuedMessageGet")) return null;
        return QueueLocation.domain(owner, dns);
    }

    /**
     * Resolves a primary DNS name or selected, verified alias against the active directory index.
     * @param domain originating row
     * @param detail optional selected alias detail
     * @return canonical DNS name, or null for a stale identity, invalid row or invalid DNS name
     */
    String diagnosticDomain(DirectoryIndex.Row domain, DirectoryIndex.Detail detail) {
        var owner = context.get();
        var current = state.get();
        if (owner == null
                || owner != sessions.current()
                || current == null
                || domain == null
                || current.index().row(domain.key()) != domain
                || !(domain.record() instanceof DirectoryDomain record)) return null;
        String dns =
                detail != null
                                && "dir.domainAlias".equals(detail.label())
                                && record.aliases() != null
                                && record.aliases().contains(detail.value())
                        ? detail.value()
                        : record.name();
        if (dns == null || dns.isBlank()) return null;
        try {
            var location = QueueLocation.domain(owner, dns);
            var decoded = QueueLocation.parse(location);
            return decoded == null ? null : decoded.value();
        } catch (IllegalArgumentException invalidDns) {
            return null;
        }
    }

    /**
     * Opens the selected domain queue only while its row, namespace and permissions remain valid.
     *
     * @param domain originating domain row from this authenticated workspace
     * @param detail selected field, or null for the primary name
     */
    void openQueue(DirectoryIndex.Row domain, DirectoryIndex.Detail detail) {
        var location = queueLocation(domain, detail);
        if (location != null) open.accept(location);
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
        /** Owns the browser or detail content for one dockable across profile changes. */
        class Binding {
            /** Directory grid bound to this identity when displaying the root. */
            DirectoryBrowser grid;
            /** Object detail panel bound to this identity when displaying a child. */
            DirectoryDetails details;
            /** Identity that supplied the currently attached content. */
            ProfileSessions.Context previous;

            /** Rebinds the content to the authorized identity and renders current progress. */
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

            /** Releases the grid and drops references to the prior identity’s details. */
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
        closeSetups();
        deletions.close();
        context.removeListener(switchOwner);
        generation++;
        cancel();
        selected.set(null);
        state.set(null);
    }
}
