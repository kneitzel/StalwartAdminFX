package de.neitzel.stalwartadminfx;

import lombok.RequiredArgsConstructor;

import de.neitzel.fx.docking.Dockable;
import de.neitzel.fx.docking.DockableId;
import de.neitzel.fx.i18n.Localizer;
import de.neitzel.fx.i18n.Messages;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleObjectProperty;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Shows the selected server, manages interactive authentication and resolves session-bound areas.
 */
final class ProfileNavigation extends VBox implements AutoCloseable {
    /** Server areas available with independent effective permissions. */
    @RequiredArgsConstructor
    enum Area {
        /** Area for effective directory permissions. */
        DIRECTORY("openDirectory", "sysDomainQuery"),
        /** Area for queue inspection available independently of directory access. */
        QUEUE("openQueue", "sysQueuedMessageQuery"),
        /** Settings singleton and default-domain editor. */
        SETTINGS("openSettings","sysSystemSettingsGet");

        /** Localized command identifier. */
        final String key;

        /** Required Stalwart query permission. */
        final String permission;
    }

    /** Recognizes canonical server-area docking addresses. */
    private static final Pattern AREA_ID =
            Pattern.compile(
                    "server-(?:[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}-){3}(?:DIRECTORY|QUEUE|SETTINGS)");
    /** Shares the session-scoped directory across navigation actions. */
    private final DirectoryWorkspace directory;
    /** Stores the configured servers and their public metadata. */
    private final ServerProfiles catalog;
    /** Localizes profile actions and session diagnostics. */
    private final Messages messages;
    /** Publishes changes to the workbench language. */
    private final Localizer language;
    /** Serializes profile changes away from the application thread. */
    private final Executor writes;
    /** Manages authenticated identity and profile transport lifetimes. */
    private final ProfileSessions sessions;
    /** Observable authenticated identity exposed to docked views. */
    private final SimpleObjectProperty<ProfileSessions.Context> context =
            new SimpleObjectProperty<>();
    /** Selects the server profile to connect or edit. */
    private final ComboBox<ServerProfile> profiles = new ComboBox<>();
    /** Accepts a transient API key for the selected profile. */
    private final PasswordField key = new PasswordField();
    /** Controls whether credentials may be saved in the OS keyring. */
    private final CheckBox remember = new CheckBox();
    /** Starts authentication for the selected profile. */
    private final Button connect;
    /** Ends the active authenticated session. */
    private final Button logout;
    /** Requests an update of the active profile's connection state. */
    private final Button refresh;
    /** Opens the selected profile's settings. */
    private final Button edit;
    /** Shows the localized connection and identity state. */
    private final Label connection = new Label();
    /** Translation key for the most recent connection outcome. */
    private String statusKey = "profile.offline";
    /** Whether a login operation owns the navigation controls. */
    private boolean connecting;
    /** Whether navigation has been disposed. */
    private boolean closed;
    /** Revision used to reject stale connection completions. */
    private long revision;

    /**
     * Builds the main-window profile controls and their localized commands.
     *
     * @param catalog loaded server catalog, or null if its file is unreadable
     * @param language application language
     * @param messages workbench translation bundle
     * @param writes serial background writer
     * @param open opens or activates a scoped dockable ID on the FX thread
     * @param diagnostic opens checks for an authenticated recipient domain
     * @param vault operating system storage for opted-in credentials
     * @param browser launcher for interactive sign-in
     */
    ProfileNavigation(
            ServerProfiles catalog,
            Localizer language,
            Messages messages,
            Executor writes,
            Consumer<String> open,
            java.util.function.BiConsumer<ProfileSessions.Context, String> diagnostic,
            CredentialVault vault,
            ProfileSessions.Browser browser) {
        this.catalog = catalog;
        this.messages = messages;
        this.language = language;
        this.writes = writes;
        sessions = new ProfileSessions(vault, browser, this::sessionChanged);
        directory = new DirectoryWorkspace(sessions, context, messages, open, diagnostic);
        profiles.setId("serverProfiles");
        profiles.accessibleTextProperty().bind(messages.observable("profile.choose"));
        profiles.promptTextProperty().bind(messages.observable("profile.choose"));
        profiles.setPrefWidth(155);
        key.setId("profileKey");
        key.setPrefColumnCount(12);
        key.promptTextProperty().bind(messages.observable("profile.key"));
        key.accessibleTextProperty().bind(messages.observable("profile.key"));
        remember.setId("rememberCredential");
        remember.textProperty().bind(messages.observable("profile.remember"));
        Button add = button("profileAdd", () -> editProfile(null));
        add.setDisable(catalog == null);
        edit = button("profileEdit", () -> editProfile(profiles.getValue()));
        connect = button("profileConnect", this::connect);
        key.setOnAction(event -> connect.fire());
        logout =
                button(
                        "profileLogout",
                        () -> {
                            revision++;
                            connecting = false;
                            statusKey = "profile.offline";
                            sessions.logout();
                        });
        refresh =
                button(
                        "profileRefresh",
                        () -> {
                            var owner = sessions.current();
                            sessions.refreshAccess(owner)
                                    .whenComplete(
                                            (ignored, failure) ->
                                                    Platform.runLater(
                                                            () -> {
                                                                if (!closed
                                                                        && owner
                                                                                == sessions
                                                                                        .current()
                                                                        && failure != null) {
                                                                    statusKey =
                                                                            "profile.refreshError";
                                                                    render();
                                                                }
                                                            }));
                        });
        var commands =
                new FlowPane(8, 4, profiles, add, edit, key, remember, connect, logout, refresh);
        for (Area area : Area.values()) {
            var button =
                    button(
                            area.key,
                            () -> {
                                var active = sessions.current();
                                if (active != null && active.allows(area.permission))
                                    open.accept(id(active, area));
                            });
            button.disableProperty()
                    .bind(
                            Bindings.createBooleanBinding(
                                    () ->
                                            context.get() == null
                                                    || !context.get().allows(area.permission),
                                    context));
            commands.getChildren().add(button);
        }
        connection.setId("connectionStatus");
        connection.setWrapText(true);
        setSpacing(3);
        setPadding(new Insets(4, 12, 4, 12));
        getChildren().addAll(commands, connection);
        profiles.valueProperty()
                .addListener(
                        (observable, previous, next) -> {
                            revision++;
                            connecting = false;
                            statusKey = "profile.offline";
                            key.clear();
                            remember.setSelected(false);
                            sessions.logout();
                        });
        language.localeProperty().addListener((observable, previous, next) -> render());
        if (catalog != null) {
            profiles.getItems().setAll(catalog.all());
            profiles.getSelectionModel().selectFirst();
        }
        render();
    }

    /**
     * Creates a localized, keyboard-accessible command.
     *
     * @param id translation key and control ID
     * @param action FX action
     * @return configured button
     */
    private Button button(String id, Runnable action) {
        Button result = new Button();
        result.setId(id);
        result.textProperty().bind(messages.observable(id));
        result.setOnAction(event -> action.run());
        return result;
    }

    /** Captures credentials from the field and publishes only the current sign-in attempt. */
    private void connect() {
        var profile = profiles.getValue();
        if (profile == null || connecting) return;
        long generation = ++revision;
        connecting = true;
        statusKey = "profile.connecting";
        String value = profile.method() == ServerProfile.Method.API_KEY ? key.getText() : null;
        key.clear();
        boolean keep = remember.isSelected();
        sessions.connect(profile, value, keep)
                .whenComplete(
                        (active, failure) ->
                                Platform.runLater(
                                        () -> {
                                            if (closed || generation != revision) return;
                                            connecting = false;
                                            statusKey =
                                                    failure != null
                                                            ? "profile.failed"
                                                            : keep && !active.remembered()
                                                                    ? "profile.temporary"
                                                                    : "profile.online";
                                            render();
                                        }));
        render();
    }

    /**
     * Erases identity-bound UI immediately on the FX thread, including after a server-side expiry.
     */
    private void sessionChanged() {
        Runnable update =
                () -> {
                    if (closed) return;
                    if (context.get() != null
                            && sessions.current() == null
                            && !connecting
                            && !"profile.offline".equals(statusKey)) {
                        statusKey = "profile.expired";
                    }
                    render();
                };
        if (Platform.isFxApplicationThread()) update.run();
        else Platform.runLater(update);
    }

    /**
     * Updates visible profile, account and connection state from the current session generation.
     */
    private void render() {
        var active = sessions.current();
        context.set(active);
        var selected = profiles.getValue();
        edit.setDisable(selected == null);
        refresh.setDisable(active == null);
        connect.setDisable(selected == null || connecting);
        logout.setDisable(active == null && !connecting);
        boolean api = selected != null && selected.method() == ServerProfile.Method.API_KEY;
        key.setVisible(api);
        key.setManaged(api);
        key.setDisable(connecting);
        String status = messages.text(catalog == null ? "profile.catalogError" : statusKey);
        if (active != null && (!active.allows("sysDomainQuery") || !active.allows("sysDomainGet")))
            status += " · " + messages.text("dir.noAccess");
        if (active != null && !active.allows(Area.QUEUE.permission))
            status += " · " + messages.text("queue.denied");
        connection.setText(
                selected == null
                        ? status
                        : selected
                                + " · "
                                + (active == null
                                        ? ""
                                        : active.session().username()
                                                + " ("
                                                + active.accountId()
                                                + ") · ")
                                + status);
    }

    /**
     * Opens metadata editing, then commits the result on the serial workspace writer.
     *
     * @param before previous settings or null to create a new server profile
     */
    private void editProfile(ServerProfile before) {
        var chosen = ProfileEditor.show(getScene().getWindow(), messages, before);
        chosen.ifPresent(
                profile -> {
                    writes.execute(
                            () -> {
                                try {
                                    catalog.save(profile);
                                    Platform.runLater(
                                            () -> {
                                                if (closed) return;
                                                profiles.getItems().setAll(catalog.all());
                                                profiles.getSelectionModel().select(profile);
                                            });
                                } catch (Exception failed) {
                                    Platform.runLater(
                                            () -> {
                                                if (!closed) {
                                                    statusKey = "profile.saveError";
                                                    render();
                                                }
                                            });
                                }
                            });
                });
    }

    /**
     * Validates persisted IDs before admitting them to the layout resolver.
     *
     * @param id persisted layout ID
     * @return whether the ID identifies a supported server area
     */
    static boolean recognizes(String id) {
        return AREA_ID.matcher(id).matches()
                || QueueLocation.parse(id) != null
                || DirectoryLocation.matches(id);
    }

    /**
     * Builds a non-secret stable identifier for an authenticated namespace.
     *
     * @param owner verified management account
     * @param area authorized area
     * @return stable layout ID
     */
    private static String id(ProfileSessions.Context owner, Area area) {
        return "server-" + owner.namespace() + "-" + area.name();
    }

    /**
     * Supplies authenticated context changes to passive observation windows.
     *
     * @return authenticated identity and grants published on the FX thread
     */
    javafx.beans.value.ObservableValue<ProfileSessions.Context> context() { return context; }

    /**
     * Creates a queue panel that follows this navigation's current authenticated context.
     * @param id validated docking ID
     * @param location decoded queue address
     * @param dependencies workspace-owned NeitzelLib view dependencies
     * @param open opens or focuses another canonical queue address
     * @param events opens passive observations for a message in this account
     * @return dockable that releases in-flight reads and bindings on close
     */
    Dockable queue(String id, QueueLocation location, de.neitzel.fx.view.ViewDependencies dependencies,
                   Consumer<String> open, java.util.function.BiConsumer<String,java.time.Instant> events) {
        return new QueuePanel(location, context, sessions, language, messages, dependencies, open, events, directory::showRecipientDomain, directory.diagnostic).dockable(id);
    }

    /**
     * Restores a neutral tab whose content depends on the currently authorized identity.
     *
     * @param id validated area ID
     * @return dockable that relinquishes its binding when discarded or closed
     */
    Dockable dockable(String id) {
        if (id.endsWith("-SETTINGS")) return new DefaultDomainEditor(id,sessions,context,messages,directory::refreshIfOpen).dockable();
        if (DirectoryLocation.matches(id) || id.endsWith("-DIRECTORY")) return directory.dockable(id);
        var area = Area.valueOf(id.substring(id.lastIndexOf('-') + 1));
        var details = new Label();
        details.setId("areaAccess");
        details.setPadding(new Insets(12));
        details.setWrapText(true);
        var text =
                Bindings.createStringBinding(
                        () -> {
                            var active = context.get();
                            if (active == null
                                    || !id(active, area).equals(id)
                                    || !active.allows(area.permission))
                                return messages.text("profile.locked");
                            return messages.text(
                                    "profile.access",
                                    active.profile().name(),
                                    active.session().username(),
                                    active.accountId(),
                                    active.info().edition(),
                                    area.permission,
                                    active.schema().hash());
                        },
                        context,
                        language.localeProperty());
        details.textProperty().bind(text);
        var result = new Dockable(new DockableId(id), new VBox(details));
        result.titleProperty().bind(messages.observable(area.key));
        Runnable release =
                () -> {
                    details.textProperty().unbind();
                    result.titleProperty().unbind();
                    text.dispose();
                };
        result.setOnClosed(release);
        result.setOnDiscarded(release);
        return result;
    }

    /**
     * Supplies the session owner for identity-bound operations in other workbench tools.
     *
     * @return manager for the current workbench
     */
    ProfileSessions sessions() {
        return sessions;
    }

    /** Opens the searchable directory for the currently authorized profile. */
    void searchDirectory() {
        var owner = sessions.current();
        if (owner != null && owner.allows(Area.DIRECTORY.permission)) directory.search();
    }

    /**
     * Creates the Explorer entry point for directory search.
     *
     * @return an accessible command bound to the active directory permission
     */
    Hyperlink directoryLink() {
        var link = new Hyperlink();
        link.textProperty().bind(messages.observable("openDirectory"));
        link.disableProperty().bind(context.map(owner -> !owner.allows(Area.DIRECTORY.permission)).orElse(true));
        link.setOnAction(event -> searchDirectory());
        return link;
    }

    /**
     * Creates the relationship inspector for the workspace.
     *
     * @return the right-hand directory inspector dockable
     */
    Dockable inspector() { return directory.inspector(); }

    /** Cancels outstanding authentication and closes all session resources. */
    @Override
    public void close() {
        closed = true;
        directory.close();
        sessions.close();
        context.set(null);
    }
}
