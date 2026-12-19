package de.neitzel.stalwartadminfx;

import de.neitzel.fx.docking.ActionResult;
import de.neitzel.fx.docking.CloseConsent;
import de.neitzel.fx.docking.DockPane;
import de.neitzel.fx.docking.DockTarget;
import de.neitzel.fx.docking.Dockable;
import de.neitzel.fx.docking.DockableId;
import de.neitzel.fx.docking.DockableResolution;
import de.neitzel.fx.docking.DockingManager;
import de.neitzel.fx.docking.DockingOptions;
import de.neitzel.fx.docking.LayoutSnapshot;
import de.neitzel.fx.docking.RestoreResult;
import de.neitzel.fx.docking.ShutdownDecision;
import de.neitzel.fx.i18n.LanguageMenu;
import de.neitzel.fx.i18n.Localizer;
import de.neitzel.fx.i18n.Messages;
import de.neitzel.fx.injection.NeitzelViewDependencies;
import de.neitzel.fx.theme.ThemeManager;
import de.neitzel.fx.view.ViewLoader;
import de.neitzel.fx.view.ViewModelContext;
import de.neitzel.injection.ApplicationContext;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Composes editor lifetimes, localized commands and docking destinations on the FX thread. */
final class Workspace {
    /** Stable identities of the workbench's built-in panels. */
    private static final List<String> PANELS = List.of("explorer", "domain-note", "queue-note", "inspector", "operations");
    /** Persists local preferences, notes and the docking layout. */
    private final WorkspaceFiles files;
    /** Coordinates desktop diagnostics and history commands. */
    private final CheckSession checks;
    /** Primary workbench window. */
    private final Stage stage;
    /** Publishes changes to the workbench's active locale. */
    private final Localizer language;
    /** Resolves translated text throughout the workbench. */
    private final Messages messages;
    /** Resolves dependencies when loading managed FXML views. */
    private final NeitzelViewDependencies dependencies;
    /** Applies the selected theme to workbench windows. */
    private final ThemeManager themes = new ThemeManager();
    /** Serializes persistence operations away from the JavaFX thread. */
    private final ExecutorService writes;
    /** Displays workbench-wide status and persistence failures. */
    private final Label status = new Label();
    /** Owns dockable registration, layout restoration and window placement. */
    private final DockingManager docking;
    /** Opens external links and browser-based authentication. */
    private final ProfileSessions.Browser browser;
    /** Coordinates server profile selection and session-aware navigation. */
    private final ProfileNavigation profiles;
    /** Sequence used to invalidate stale diagnostic navigation requests. */
    private long diagnosticRequest;
    /** Identifier of the selected workbench theme. */
    private String theme;
    /** Whether an unreadable saved layout must be preserved on disk. */
    private boolean preserveInvalidLayout;

    /**
     * Opens the previously read workspace, recreating recognized local dockables.
     * @param stage main window used by the docking manager
     * @param files previously loaded local workspace store
     * @param initialLanguage display language for a fresh workspace
     * @throws IOException if the bundled FXML layout cannot be loaded
     */
    Workspace(Stage stage, WorkspaceFiles files, Locale initialLanguage) throws IOException {
        this(stage, files, initialLanguage, Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().factory()));
    }

    /**
     * Opens a workspace with a dedicated serial executor for file operations.
     * @param stage main window used by the docking manager
     * @param files previously loaded local workspace store
     * @param initialLanguage display language for a fresh workspace
     * @param writes single-writer executor whose shutdown is owned by this workspace
     * @throws IOException if the bundled FXML layout cannot be loaded
     */
    Workspace(Stage stage, WorkspaceFiles files, Locale initialLanguage, ExecutorService writes) throws IOException {
        this(stage, files, initialLanguage, writes, CredentialVault.system(), uri -> java.awt.Desktop.getDesktop().browse(uri));
    }

    /**
     * Opens a workspace using the platform's credential store and browser launcher.
     * @param stage main window
     * @param files previously loaded workspace
     * @param initialLanguage preferred initial display language
     * @param writes serial workspace writer, closed with this workspace
     * @param vault persistent credential store
     * @param browser launcher for interactive OAuth authorization
     * @throws IOException if the bundled FXML layout cannot be loaded
     */
    Workspace(Stage stage, WorkspaceFiles files, Locale initialLanguage, ExecutorService writes,
              CredentialVault vault, ProfileSessions.Browser browser) throws IOException {
        this.browser = browser;
        this.writes = writes;
        this.files = files;
        this.stage = stage;
        var stored = files.saved();
        var locale = stored == null || stored.language() == null ? initialLanguage : Locale.forLanguageTag(stored.language());
        language = new Localizer(locale, Locale.ENGLISH, new Localizer.Catalog(Workspace.class, "Workbench"), LanguageMenu.CATALOG);
        messages = language.forClass(Workspace.class);
        ApplicationContext context = new ApplicationContext(Workspace.class);
        context.addSingleton(Localizer.class, language);
        dependencies = new NeitzelViewDependencies(context, Set.of());

        DockPane pane = FXMLLoader.load(Workspace.class.getResource("Workspace.fxml"));
        BorderPane shell = new BorderPane(pane);
        status.setPadding(new Insets(5, 12, 5, 12));
        profiles = new ProfileNavigation(files.profiles(), language, messages, writes, this::open, this::openChecks, vault, browser);
        checks = new CheckSession(files.directory(),new SessionProtocolChecks(profiles.sessions()));
        shell.setBottom(new VBox(profiles, status));
        status.managedProperty().bind(status.textProperty().isNotEmpty());
        stage.setTitle("StalwartAdminFX");
        stage.setScene(new Scene(shell, 1100, 720));
        themes.register(stage.getScene());
        selectTheme(stored != null && "dark".equals(stored.theme()) ? "dark" : "light");
        DockingOptions options = new DockingOptions();
        options.setResourceBundle(messages);
        options.setFloatingWindowCustomizer(configuration ->
                configuration.setMenuBarFactory(this::menus));
        options.setFallbackTarget(DockTarget.area("editors"));
        options.setBeforeShutdown(request -> {
            var saved = preserveInvalidLayout ? CompletableFuture.completedFuture(true) : saveLayout(request.snapshot());
            return saved.thenCompose(ok -> ok ? checks.close().thenApply(ignored -> ShutdownDecision.PROCEED)
                    : CompletableFuture.completedFuture(ShutdownDecision.CANCEL));
        });
        docking = DockingManager.attach(stage, pane, options);
        shell.setTop(menus(stage));
        stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN, event -> {
            profiles.close();
            themes.close();
            checks.close();
            writes.shutdown();
        });

        boolean restored = false;
        if (stored != null) {
            var result = docking.restore(stored.layout(), id -> (PANELS.contains(id.value()) || id.value().equals("telemetry") || ProfileNavigation.recognizes(id.value()))
                    ? new DockableResolution.Available(create(id.value())) : new DockableResolution.Missing());
            restored = result instanceof RestoreResult.Applied;
            if (restored) restoreFrame(stored.frame());
            else status.setText(docking.describeFailure(((RestoreResult.Rejected) result).failure()));
        }
        preserveInvalidLayout = files.loadError() != null || stored != null && !restored;
        if (!restored) {
            PANELS.forEach(this::open);
            docking.activate(new DockableId("domain-note"));
        }
        if (files.loadError() != null) status.setText(messages.text("load.error", files.loadError()));
    }

    /**
     * Gives server-backed views the currently authorized profile and guarded read operations.
     * @return workspace session owner
     */
    ProfileSessions sessions() { return profiles.sessions(); }

    /**
     * Provides placement and close operations for this workspace.
     * @return manager owning the live dockables
     */
    DockingManager docking() { return docking; }

    /**
     * Fits the main frame on an available screen after a monitor change.
     * @param frame saved visual bounds or null for initial sizing
     */
    private void restoreFrame(Rectangle2D frame) {
        if (frame == null || !Double.isFinite(frame.getMinX()) || !Double.isFinite(frame.getMinY())
                || !Double.isFinite(frame.getWidth()) || !Double.isFinite(frame.getHeight())
                || frame.getWidth() <= 0 || frame.getHeight() <= 0) return;
        var screens = Screen.getScreensForRectangle(frame);
        var available = (screens.isEmpty() ? Screen.getPrimary() : screens.getFirst()).getVisualBounds();
        double w = Math.min(frame.getWidth(), available.getWidth());
        double h = Math.min(frame.getHeight(), available.getHeight());
        stage.setWidth(w);
        stage.setHeight(h);
        stage.setX(Math.clamp(frame.getMinX(), available.getMinX(), available.getMaxX() - w));
        stage.setY(Math.clamp(frame.getMinY(), available.getMinY(), available.getMaxY() - h));
    }

    /**
     * Builds menus and shortcuts for opening panels, arranging the workspace and changing its appearance.
     * @param owner main or detached window that owns these commands
     * @return main application menu bar
     */
    private MenuBar menus(Window owner) {
        Menu workspace = menu("workspace");
        workspace.getItems().addAll(item("save.layout", "Shortcut+Shift+S", () -> saveLayout(docking.snapshot())),
                item("reset.layout", null, this::resetLayout),
                item("quit", "Shortcut+Q", docking::requestMainWindowClose));
        Menu windows = menu("windows");
        for (int index = 0; index < PANELS.size(); index++) {
            String panel = PANELS.get(index);
            windows.getItems().add(item(panel, "Shortcut+" + (index + 1), () -> open(panel)));
        }
        windows.getItems().add(item("telemetry","Shortcut+6",()->open("telemetry")));
        windows.getItems().add(item("dir.search", "Shortcut+K", profiles::searchDirectory));
        Menu appearance = menu("appearance");
        appearance.getItems().addAll(item("light", null, () -> selectTheme("light")),
                item("dark", null, () -> selectTheme("dark")), new SeparatorMenuItem(),
                item("german", null, () -> language.setLocale(Locale.GERMAN)),
                item("english", null, () -> language.setLocale(Locale.ENGLISH)));
        var help = menu("help");
        help.getItems().add(item("about", null, () -> showAbout(owner)));
        var bar = new MenuBar(workspace, windows, appearance, help);
        bar.setUseSystemMenuBar(System.getProperty("os.name").startsWith("Mac"));
        return bar;
    }

    /**
     * Shows the local build and runtime independently of the current server profile.
     * @param owner window that invoked the command
     */
    private void showAbout(Window owner) {
        var dialog = new Alert(Alert.AlertType.INFORMATION);
        dialog.initOwner(owner);
        dialog.setTitle(messages.text("about"));
        String version = ResourceBundle.getBundle("de.neitzel.stalwartadminfx.Build").getString("version");
        dialog.setHeaderText("StalwartAdminFX " + version);
        dialog.setContentText(messages.text("about.description")
                + "\n\n© 2026 Konrad Neitzel · MIT"
                + "\nJava " + System.getProperty("java.version") + " · JavaFX " + System.getProperty("javafx.version"));
        dialog.show();
    }

    /** Restores the open panels to their defaults and accepts that layout for the next save. */
    private void resetLayout() {
        ActionResult result = docking.resetLayout();
        if (result instanceof ActionResult.Rejected) report(result);
        else preserveInvalidLayout = false;
    }

    /**
     * Selects a shared NeitzelLib theme for the main and floating windows.
     * @param id bundled theme identifier
     */
    private void selectTheme(String id) {
        if (themes.select(id)) theme = id;
    }

    /**
     * Creates a menu whose title follows the active language.
     * @param key catalog key
     * @return localized menu
     */
    private Menu menu(String key) {
        Menu menu = new Menu();
        menu.textProperty().bind(messages.observable(key));
        return menu;
    }

    /**
     * Creates an application command and binds its localized title.
     * @param key command ID and catalog key
     * @param accelerator optional JavaFX key combination
     * @param action action invoked by the menu item
     * @return configured command
     */
    private MenuItem item(String key, String accelerator, Runnable action) {
        MenuItem item = new MenuItem();
        item.setId(key);
        item.textProperty().bind(messages.observable(key));
        if (accelerator != null) item.setAccelerator(KeyCombination.keyCombination(accelerator));
        item.setOnAction(event -> action.run());
        return item;
    }

    /**
     * Activates an open panel or creates it at its original destination.
     * @param name stable local panel ID
     */
    private void open(String name) {
        report(docking.open(new DockableId(name), () -> create(name),
                DockTarget.area(WorkspaceFiles.NOTES.contains(name) || ProfileNavigation.recognizes(name) ? "editors" : name.equals("telemetry") ? "operations" : name)));
    }

    /**
     * Opens the matching check history or asks which configured target to inspect when several
     * match. Opening a history never starts a measurement.
     * @param owner authenticated session that supplied the originating row
     * @param domain verified recipient or directory DNS name
     */
    private void openChecks(ProfileSessions.Context owner, String domain) {
        if (owner == null || owner != profiles.sessions().current()) return;
        long request = ++diagnosticRequest;
        checks.forDomain(owner.profile().id(), domain).whenComplete((matches, failure) ->
                javafx.application.Platform.runLater(() -> {
                    if (request != diagnosticRequest || owner != profiles.sessions().current()) return;
                    if (failure != null) { showStatus(messages.text("check.error")); return; }
                    if (matches.isEmpty()) { showStatus(messages.text("check.noMatch", domain)); return; }
                    var chosen = matches.getFirst();
                    if (matches.size() > 1) {
                        var options = new java.util.LinkedHashMap<String, CheckSession.Profile>();
                        for (var match : matches) options.put(match.name() + " · " + match.id(), match);
                        var dialog = new javafx.scene.control.ChoiceDialog<>(options.keySet().iterator().next(), options.keySet());
                        dialog.initOwner(stage);
                        dialog.setTitle(messages.text("queueChecks"));
                        dialog.setHeaderText(messages.text("check.chooseMatch", domain));
                        var selection = dialog.showAndWait();
                        if (selection.isEmpty() || request != diagnosticRequest || owner != profiles.sessions().current()) return;
                        chosen = options.get(selection.get());
                    }
                    open("operations");
                    var panel = docking.findDockable(new DockableId("operations"));
                    if (panel.isPresent()) ((OperationsView) panel.get().getContent()).selectTarget(chosen.id());
                }));
    }

    /**
     * Opens the lower observation window filtered to an authenticated queue object.
     *
     * @param queue original object ID
     * @param inserted timestamp of insertion, or null when absent
     */
    private void openTelemetry(String queue,java.time.Instant inserted) {
        open("telemetry");
        docking.findDockable(new DockableId("telemetry")).ifPresent(tab ->
                ((TelemetryPanel)tab.getContent().getUserData()).followQueue(queue,inserted));
    }

    /**
     * Displays a rejected docking operation in the status area.
     * @param result completed operation result
     */
    private void report(ActionResult result) {
        if (result instanceof ActionResult.Rejected rejected) {
            showStatus(docking.describeFailure(rejected.failure()));
        }
    }

    /**
     * Replaces the initial status binding with a diagnostic or saved message.
     * @param text localized message
     */
    private void showStatus(String text) {
        status.textProperty().unbind();
        status.setText(text);
    }

    /**
     * Resolves a known layout ID into a fresh dockable.
     * @param name recognized panel ID
     * @return newly prepared dockable
     */
    private Dockable create(String name) {
        var queue = QueueLocation.parse(name);
        if (queue != null) return profiles.queue(name, queue, dependencies, this::open, this::openTelemetry);
        if (name.equals("telemetry")) return new TelemetryPanel(profiles.context(),sessions(),language,messages,
                dependencies,browser,this::open).dockable();
        if (ProfileNavigation.recognizes(name)) return profiles.dockable(name);
        if (WorkspaceFiles.NOTES.contains(name)) return editor(name);
        if ("inspector".equals(name)) return profiles.inspector();
        Node content = switch (name) {
            case "explorer" -> explorer();
            case "operations" -> new OperationsView(checks, language, messages, profiles.sessions()::current);
            default -> throw new IllegalArgumentException(name);
        };
        Dockable dockable = new Dockable(new DockableId(name), content);
        dockable.titleProperty().bind(messages.observable(name));
        if (content instanceof OperationsView operations) {
            dockable.setOnClosed(operations::close);
            dockable.setOnDiscarded(operations::close);
        }
        return dockable;
    }

    /**
     * Provides keyboard-accessible links to the local sample editors.
     * @return explorer content
     */
    private VBox explorer() {
        VBox links = new VBox(6);
        links.setPadding(new Insets(12));
        links.getChildren().add(profiles.directoryLink());
        for (String name : WorkspaceFiles.NOTES) {
            Hyperlink link = new Hyperlink();
            link.textProperty().bind(messages.observable(name));
            link.setOnAction(event -> open(name));
            links.getChildren().add(link);
        }
        return links;
    }

    /**
     * Owns a managed FXML editor from preparation through close or discarded restore.
     * @param name local document ID
     * @return editor with asynchronous close consent and resource cleanup
     */
    private Dockable editor(String name) {
        String initial = files.note(name);
        if (initial == null) throw new IllegalStateException(messages.text("unreadable.note"));
        Draft draft = new Draft(initial);
        ViewModelContext models = new ViewModelContext();
        var view = ViewLoader.loadWithDependencies(Workspace.class.getResource("Draft.fxml"), draft, dependencies, models);
        Dockable tab = new Dockable(new DockableId(name), view.getRoot());
        TextArea input = (TextArea) view.getRoot().lookup("#draftText");
        var closing = docking.closingScopeProperty();
        var editable = javafx.beans.binding.Bindings.createBooleanBinding(
                () -> closing.get() == null || !closing.get().dockableIds().contains(tab.getId()), closing);
        input.editableProperty().bind(editable);
        tab.setFocusTarget(() -> input);
        input.accessibleTextProperty().bind(messages.observable(name));
        var savedText = new javafx.beans.property.SimpleStringProperty(initial);
        var draftText = view.property("text");
        var dirty = javafx.beans.binding.Bindings.createBooleanBinding(
                () -> !savedText.get().equals(draftText.getValue()), savedText, draftText);
        tab.titleProperty().bind(javafx.beans.binding.Bindings.createStringBinding(
                () -> messages.text(name) + (dirty.get() ? " *" : ""), language.localeProperty(), dirty));
        Runnable release = () -> {
            tab.titleProperty().unbind();
            input.accessibleTextProperty().unbind();
            input.editableProperty().unbind();
            editable.dispose();
            dirty.dispose();
            view.close();
            models.close();
        };
        tab.setOnClosed(release);
        tab.setOnDiscarded(release);
        tab.setCloseCheck(request -> {
            if (!dirty.get()) return CompletableFuture.completedFuture(CloseConsent.ALLOW);
            ButtonType save = new ButtonType(messages.text("save"), ButtonBar.ButtonData.YES);
            ButtonType discard = new ButtonType(messages.text("discard"), ButtonBar.ButtonData.NO);
            ButtonType cancel = new ButtonType(messages.text("continue"), ButtonBar.ButtonData.CANCEL_CLOSE);
            Alert dialog = new Alert(Alert.AlertType.CONFIRMATION, messages.text("dirty", messages.text(name)), save, discard, cancel);
            dialog.setHeaderText(null);
            dialog.setTitle(messages.text("unsaved"));
            dialog.initOwner(request.owner());
            var decision = new CompletableFuture<CloseConsent>();
            dialog.setOnHidden(event -> {
                if (dialog.getResult() == save) {
                    String value = draft.getText();
                    write(() -> files.saveNote(name, value)).thenAccept(ok -> {
                        if (ok) savedText.set(value);
                        decision.complete(ok ? CloseConsent.ALLOW : CloseConsent.VETO);
                    });
                } else decision.complete(dialog.getResult() == discard ? CloseConsent.ALLOW : CloseConsent.VETO);
            });
            dialog.show();
            return decision;
        });
        return tab;
    }

    /**
     * Captures immutable geometry and preferences on the FX thread and queues a file replacement.
     * @param snapshot committed arrangement
     * @return result completed on the FX thread after persistence
     */
    private CompletionStage<Boolean> saveLayout(LayoutSnapshot snapshot) {
        Rectangle2D frame = stage.isShowing()
                ? new Rectangle2D(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight()) : null;
        var prefs = new WorkspaceFiles.Saved(snapshot, frame, language.getLocale().toLanguageTag(), theme);
        return write(() -> files.saveLayout(prefs)).thenApply(ok -> {
            if (ok) {
                preserveInvalidLayout = false;
                showStatus(messages.text("saved.layout"));
            }
            return ok;
        });
    }

    /**
     * A local file operation serialized by the workspace writer.
     */
    @FunctionalInterface
    private interface FileWrite {
        /**
         * Persists the captured workspace change on the serialized writer.
         * @throws IOException if the destination cannot be written
         */
        void run() throws IOException;
    }

    /**
     * Executes a disk write in order with earlier saves and returns to the FX thread.
     * @param operation work to execute
     * @return success flag, after any write failure has been shown
     */
    private CompletionStage<Boolean> write(FileWrite operation) {
        var outcome = new CompletableFuture<Boolean>();
        writes.execute(() -> {
            try {
                operation.run();
                Platform.runLater(() -> outcome.complete(true));
            } catch (IOException | RuntimeException error) {
                Platform.runLater(() -> {
                    showStatus(messages.text("save.error", error.getMessage()));
                    outcome.complete(false);
                });
            }
        });
        return outcome;
    }
}
