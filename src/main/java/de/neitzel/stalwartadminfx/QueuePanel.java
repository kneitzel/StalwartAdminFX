package de.neitzel.stalwartadminfx;

import de.neitzel.fx.docking.Dockable;
import de.neitzel.fx.docking.DockableId;
import de.neitzel.fx.i18n.Localizer;
import de.neitzel.fx.i18n.Messages;
import de.neitzel.fx.view.LoadedView;
import de.neitzel.fx.view.ViewDependencies;
import de.neitzel.fx.view.ViewLoader;
import de.neitzel.fx.view.ViewModelContext;
import de.neitzel.net.jmap.core.JmapQuery;
import de.neitzel.net.jmap.core.JmapReadResult;
import de.neitzel.net.jmap.stalwart.management.DeliveryStatus;
import de.neitzel.net.jmap.stalwart.management.ManagementRead;
import de.neitzel.net.jmap.stalwart.management.QueuedMessage;
import de.neitzel.net.jmap.stalwart.management.QueuedRecipient;
import de.neitzel.net.jmap.stalwart.management.StalwartManagement;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.StringProperty;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Inspect-only queue list or recipient editor whose contents belong to one authenticated namespace.
 */
final class QueuePanel implements AutoCloseable {
    /** Maximum number of queued messages requested per page. */
    private static final int PAGE_SIZE = 25;
    /** Decoded address binding this panel to its profile and optional queue object. */
    private final QueueLocation location;
    /** Publishes identity changes that invalidate loaded queue data. */
    private final ObservableValue<ProfileSessions.Context> context;
    /** Checks session ownership before resolving a management read. */
    private final ProfileSessions sessions;
    /** Publishes workbench language changes. */
    private final Localizer language;
    /** Localizes queue columns, actions and operation outcomes. */
    private final Messages messages;
    /** Opens a canonical queue detail editor. */
    private final Consumer<String> open;

    /** Opens the directory with the identity that supplied the selected recipient. */
    private final BiConsumer<ProfileSessions.Context, String> showDomain;
    /** Opens check profiles matching a verified envelope domain. */
    private final BiConsumer<ProfileSessions.Context, String> diagnostic;

    /** Owns MVVM bindings for this dockable until disposal. */
    private final ViewModelContext models = new ViewModelContext();
    /** FXML content loaded with the queue document and its dependencies. */
    private final LoadedView view;
    /** Container for the queue controls and the active table. */
    private final VBox root;
    /** Displays the panel's access and load state. */
    private final Label access;
    /** Accepts the recipient substring applied by an explicit search. */
    private final TextField filter;
    /** Opens passive observations associated with the current message. */
    private final Button eventsButton = new Button();
    /** Requests a new server read for the current view. */
    private final Button refresh;
    /** Applies the recipient search using the current input. */
    private final Button search;
    /** Moves to the preceding page of queued messages. */
    private final Button previous = new Button();
    /** Moves to the following page of queued messages. */
    private final Button next = new Button();
    /** Displays the current page of queue messages. */
    private final TableView<QueuedMessage> messagesTable = new TableView<>();
    /** Displays per-recipient outcomes for the selected message. */
    private final TableView<Map.Entry<String, QueuedRecipient>> recipientTable = new TableView<>();
    /** Clears cached rows when the authenticated identity changes. */
    private final InvalidationListener sessionChange = ignored -> reset();
    /** Refreshes localized columns and messages on language changes. */
    private final InvalidationListener localeChange = ignored -> translate();
    /** Current management read, retained for cancellation. */
    private ManagementRead<?> pending;
    /** Queue IDs returned by the most recent successful query. */
    private List<String> ids = List.of();
    /** Verified message supplying the current recipient detail view. */
    private QueuedMessage detail;
    /** Translation key describing the current read or access state. */
    private String status = "profile.locked";
    /** Formatting arguments captured for the current status message. */
    private Object[] statusArgs = {};
    /** Zero-based index into the current result pages. */
    private int page;
    /** Revision used to reject superseded asynchronous results. */
    private long generation;
    /** Whether this dockable has released its bindings and listeners. */
    private boolean closed;

    /**
     * Builds a managed MVVM view and loads its data when the active identity matches.
     *
     * @param location decoded queue view address
     * @param context observable current authenticated session or null
     * @param sessions session owner which guards asynchronous reads
     * @param language selected workbench locale
     * @param messages translated workbench strings
     * @param dependencies dependency provider shared with the workbench
     * @param open opens or focuses a canonical message editor
     * @param events opens passive observations for a queue ID and its known insertion time
     * @param diagnostic opens matching checks for the verified recipient domain
     * @param showDomain opens a directory domain for a recipient and its verified session
     */
    QueuePanel(
            QueueLocation location,
            ObservableValue<ProfileSessions.Context> context,
            ProfileSessions sessions,
            Localizer language,
            Messages messages,
            ViewDependencies dependencies,
            Consumer<String> open, java.util.function.BiConsumer<String,Instant> events,
            BiConsumer<ProfileSessions.Context, String> showDomain,
            BiConsumer<ProfileSessions.Context, String> diagnostic) {
        this.diagnostic = diagnostic;
        this.location = location;
        this.context = context;
        this.sessions = sessions;
        this.language = language;
        this.messages = messages;
        this.open = open;
        this.showDomain = showDomain;
        view =
                ViewLoader.loadWithDependencies(
                        QueuePanel.class.getResource("Queue.fxml"),
                        new QueueDocument(),
                        dependencies,
                        models);
        root = (VBox) view.getRoot();
        root.setPadding(new Insets(8));
        access = (Label) root.lookup("#areaAccess");
        filter = (TextField) root.lookup("#queueFilter");
        filter.promptTextProperty().bind(messages.observable("queue.filter"));
        filter.accessibleTextProperty().bind(messages.observable("queue.filter"));
        filter.setOnAction(event -> reload());
        search = (Button) root.lookup("#queueSearch");
        refresh = (Button) root.lookup("#queueRefresh");
        bindButton(search, "queueSearch", this::reload);
        bindButton(refresh, "queueRefresh", this::reload);
        FlowPane tools = (FlowPane) root.lookup("#queueTools");
        if (location.kind() != QueueLocation.Kind.LIST)
            tools.getChildren().removeAll(filter, search);
        if (isDetail()) {
            bindButton(eventsButton,"queueEvents",()->{if (detail!=null && currentOwner()!=null) events.accept(detail.id(),detail.createdAt());});
            tools.getChildren().add(eventsButton);
            buildRecipientTable();
        }
        else buildMessageTable(tools);
        context.addListener(sessionChange);
        language.localeProperty().addListener(localeChange);
        reset();
    }

    /**
     * Classifies the decoded queue location.
     * @return whether this dockable displays the recipients of a single queue object
     */
    private boolean isDetail() {
        return location.kind() == QueueLocation.Kind.MESSAGE;
    }

    /**
     * Installs stable resolution, localization and teardown for this dockable.
     *
     * @param id previously validated layout identifier
     * @return owned dockable
     */
    Dockable dockable(String id) {
        Dockable tab = new Dockable(new DockableId(id), root);
        var title =
                Bindings.createStringBinding(
                        () ->
                                currentOwner() == null
                                        ? messages.text("openQueue")
                                        : switch (location.kind()) {
                                            case LIST -> messages.text("openQueue");
                                            case DOMAIN ->
                                                    messages.text("queue.domain", location.value());
                                            case MESSAGE ->
                                                    messages.text(
                                                            "queue.message", location.value());
                                        },
                        context,
                        language.localeProperty());
        tab.titleProperty().bind(title);
        Runnable release =
                () -> {
                    tab.titleProperty().unbind();
                    title.dispose();
                    close();
                };
        tab.setOnClosed(release);
        tab.setOnDiscarded(release);
        return tab;
    }

    /**
     * Binds the translated button text and installs its keyboard-accessible command.
     *
     * @param button target control
     * @param id translation key and stable control ID
     * @param action action executed on the FX thread
     */
    private void bindButton(Button button, String id, Runnable action) {
        button.setId(id);
        button.textProperty().bind(messages.observable(id));
        button.setOnAction(event -> action.run());
    }

    /**
     * Builds page navigation and message columns.
     *
     * @param tools toolbar receiving the paging and inspection commands
     */
    private void buildMessageTable(FlowPane tools) {
        bindButton(previous, "queuePrevious", () -> showPage(page - 1));
        bindButton(next, "queueNext", () -> showPage(page + 1));
        var select = new Button();
        bindButton(select, "queueOpen", this::openSelected);
        select.disableProperty()
                .bind(messagesTable.getSelectionModel().selectedItemProperty().isNull());
        tools.getChildren().addAll(previous, next, select);
        messagesTable.setId("queueMessages");
        column(messagesTable, "queue.id", QueuedMessage::id);
        column(messagesTable, "queue.sender", row -> sender(row.returnPath()));
        column(
                messagesTable,
                "queue.recipients",
                row ->
                        row.recipients() == null
                                ? null
                                : String.join(", ", row.recipients().keySet()));
        column(messagesTable, "queue.wait", row -> waitTime(row.createdAt()));
        column(messagesTable, "queue.next", row -> date(row.nextRetry()));
        messagesTable.setRowFactory(
                table -> {
                    var row = new javafx.scene.control.TableRow<QueuedMessage>();
                    row.setOnMouseClicked(
                            event -> {
                                if (event.getClickCount() == 2 && !row.isEmpty()) openSelected();
                            });
                    return row;
                });
        messagesTable.setOnKeyPressed(
                event -> {
                    if (event.getCode() == KeyCode.ENTER) openSelected();
                });
        var help = new Label();
        help.textProperty().bind(messages.observable("queue.filters"));
        help.setWrapText(true);
        root.getChildren().addAll(help, messagesTable);
        VBox.setVgrow(messagesTable, Priority.ALWAYS);
    }

    /** Builds separate recipient delivery rows without borrowing data from sibling recipients. */
    private void buildRecipientTable() {
        recipientTable.setId("queueRecipients");
        column(recipientTable, "queue.recipient", Map.Entry::getKey);
        column(recipientTable, "queue.delivery", row -> statusText(row.getValue().status()));
        column(recipientTable, "queue.error", row -> lastError(row.getValue().status()));
        column(recipientTable, "queue.reply", row -> reply(row.getValue().status()));
        column(recipientTable, "queue.next", row -> date(row.getValue().retryDue()));
        column(
                recipientTable,
                "queue.count",
                row ->
                        row.getValue().retryCount() == null
                                ? null
                                : row.getValue().retryCount().toString());
        var directory = new Button();
        bindButton(
                directory,
                "queueDirectory",
                () -> {
                    var owner = currentOwner();
                    var selected = recipientTable.getSelectionModel().getSelectedItem();
                    if (owner != null && selected != null)
                        showDomain.accept(owner, selected.getKey());
                });
        directory
                .disableProperty()
                .bind(
                        Bindings.createBooleanBinding(
                                () -> {
                                    var owner = currentOwner();
                                    var selected =
                                            recipientTable.getSelectionModel().getSelectedItem();
                                    return owner == null
                                            || selected == null
                                            || !owner.allows("sysDomainQuery")
                                            || !owner.allows("sysDomainGet")
                                            || !selected.getKey().contains("@");
                                },
                                context,
                                recipientTable.getSelectionModel().selectedItemProperty()));
        var checks = new Button();
        bindButton(checks, "queueChecks", () -> {
            var owner = currentOwner();
            var selected = recipientTable.getSelectionModel().getSelectedItem();
            if (owner != null && selected != null) {
                String domain = CheckSession.recipientDomain(selected.getKey());
                if (!domain.isEmpty()) diagnostic.accept(owner, domain);
            }
        });
        checks.disableProperty().bind(Bindings.createBooleanBinding(() -> {
            var selected = recipientTable.getSelectionModel().getSelectedItem();
            return currentOwner() == null || selected == null || CheckSession.recipientDomain(selected.getKey()).isEmpty();
        }, context, recipientTable.getSelectionModel().selectedItemProperty()));
        root.getChildren().addAll(recipientTable, new javafx.scene.layout.FlowPane(8, 4, directory, checks));
        VBox.setVgrow(recipientTable, Priority.ALWAYS);
    }

    /**
     * Adds one translated column with explicit unknown values for absent projected fields.
     *
     * @param <T> projected row type
     * @param table target table
     * @param key column title translation
     * @param field extracts the display value or null for an absent field
     */
    private <T> void column(TableView<T> table, String key, Function<T, String> field) {
        var col = new TableColumn<T, String>();
        col.textProperty().bind(messages.observable(key));
        col.setCellValueFactory(
                cell -> new ReadOnlyStringWrapper(known(field.apply(cell.getValue()))));
        col.setPrefWidth(150);
        col.setSortable(false);
        table.getColumns().add(col);
    }

    /**
     * Represents an omitted wire value explicitly.
     *
     * @param value nullable display value
     * @return supplied text or the localized unknown label
     */
    private String known(String value) {
        return value == null ? messages.text("queue.unknown") : value;
    }

    /**
     * Formats the envelope sender.
     *
     * @param value Stalwart returnPath
     * @return SMTP null reverse path, envelope address, or unknown when omitted
     */
    private String sender(String value) {
        return value != null && value.isEmpty() ? "<>" : known(value);
    }

    /**
     * Formats a Stalwart UTC instant in the system zone.
     *
     * @param value optional wire date
     * @return localized wall-clock representation or null
     */
    private String date(Instant value) {
        return value == null
                ? null
                : DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
                        .withLocale(language.getLocale())
                        .withZone(ZoneId.systemDefault())
                        .format(value);
    }

    /**
     * Computes the waiting time at display.
     *
     * @param value optional queue insertion instant
     * @return localized elapsed minutes, or null if insertion time is unknown
     */
    private String waitTime(Instant value) {
        return value == null
                ? null
                : messages.text(
                        "queue.minutes",
                        Math.max(0, Duration.between(value, Instant.now()).toMinutes()));
    }

    /**
     * Reads the status discriminator.
     *
     * @param value status of this recipient or null
     * @return exact wire discriminator, or null when absent
     */
    private static String statusText(DeliveryStatus value) {
        return value == null ? null : value.type();
    }

    /**
     * Selects error evidence from one recipient.
     *
     * @param value delivery outcome or null
     * @return diagnostic, error type or failed SMTP response when supplied
     */
    private static String lastError(DeliveryStatus value) {
        if (value == null) return null;
        if (value.errorMessage() != null) return value.errorMessage();
        if (value.errorType() != null) return value.errorType();
        return value.type() != null && value.type().endsWith("Failure") ? reply(value) : null;
    }

    /**
     * Formats the available SMTP reply fields.
     *
     * @param value delivery outcome or null
     * @return reply code, enhanced status and diagnostic, or null when all are absent
     */
    private static String reply(DeliveryStatus value) {
        if (value == null) return null;
        String result =
                java.util.stream.Stream.of(
                                value.responseCode(),
                                value.responseEnhanced(),
                                value.responseMessage())
                        .filter(java.util.Objects::nonNull)
                        .map(Object::toString)
                        .collect(java.util.stream.Collectors.joining(" "));
        return result.isEmpty() ? null : result;
    }

    /** Opens the selected object under the authenticated generation which owns the table. */
    private void openSelected() {
        var row = messagesTable.getSelectionModel().getSelectedItem();
        var owner = currentOwner();
        if (row != null && owner != null && owner.allows("sysQueuedMessageGet"))
            open.accept(QueueLocation.message(owner, row.id()));
    }

    /**
     * Resolves the identity authorized for this dockable.
     * @return current session only when all profile, identity and account namespace components
     *     match
     */
    private ProfileSessions.Context currentOwner() {
        var owner = context.getValue();
        return owner != null
                        && owner == sessions.current()
                        && owner.namespace().equals(location.namespace())
                ? owner
                : null;
    }

    /** Clears any user input from the prior identity before starting a fresh read. */
    private void reset() {
        filter.clear();
        reload();
    }

    /** Cancels the current page and invalidates even already-scheduled completion callbacks. */
    private void invalidate() {
        generation++;
        if (pending != null) pending.cancel();
        pending = null;
    }

    /** Re-queries a list, or retrieves the original editor ID directly after every refresh. */
    private void reload() {
        invalidate();
        page = 0;
        ids = List.of();
        detail = null;
        messagesTable.getItems().clear();
        recipientTable.getItems().clear();
        var owner = currentOwner();
        boolean allowed =
                owner != null
                        && owner.allows("sysQueuedMessageGet")
                        && (isDetail() || owner.allows("sysQueuedMessageQuery"));
        refresh.setDisable(!allowed);
        search.setDisable(!allowed);
        filter.setDisable(!allowed);
        if (!allowed) {
            setStatus(owner == null ? "profile.locked" : "queue.denied");
            return;
        }
        var api = new StalwartManagement(owner.client(), owner.session(), owner.accountId());
        if (isDetail()) {
            read(
                    owner,
                    () -> api.queue(List.of(location.value())),
                    result -> {
                        if (result.notFound().contains(location.value())) {
                            setStatus("queue.removed");
                            return;
                        }
                        detail =
                                result.values().stream()
                                        .filter(row -> location.value().equals(row.id()))
                                        .findFirst()
                                        .orElse(null);
                        if (detail == null || detail.recipients() == null) {
                            setStatus("queue.gap");
                            return;
                        }
                        recipientTable.getItems().setAll(detail.recipients().entrySet());
                        setStatus("queue.detail", detail.id(), detail.recipients().size());
                    });
        } else {
            String term =
                    location.kind() == QueueLocation.Kind.DOMAIN
                            ? "@" + location.value()
                            : filter.getText().strip();
            var query = new JmapQuery(PAGE_SIZE);
            var request = term.isEmpty() ? query : query.filter(Map.of("to", term));
            read(
                    owner,
                    () -> api.queryQueue(request),
                    result -> {
                        ids = result.values();
                        if (ids.isEmpty()) setStatus("queue.empty");
                        else showPage(0);
                    });
        }
    }

    /**
     * Loads detail projections for one displayed page from the confirmed query snapshot.
     *
     * @param target zero-based page of the retained message IDs
     */
    private void showPage(int target) {
        var owner = currentOwner();
        if (owner == null || target < 0 || target >= pages()) return;
        invalidate();
        page = target;
        messagesTable.getItems().clear();
        var api = new StalwartManagement(owner.client(), owner.session(), owner.accountId());
        int start = page * PAGE_SIZE;
        var pageIds = ids.subList(start, Math.min(start + PAGE_SIZE, ids.size()));
        read(
                owner,
                () -> api.queue(pageIds),
                result -> {
                    var rows = result.values().stream().filter(this::inDomain).toList();
                    messagesTable.getItems().setAll(rows);
                    setStatus(
                            result.notFound().isEmpty() ? "queue.page" : "queue.pageChanged",
                            page + 1,
                            pages(),
                            rows.size());
                });
    }

    /**
     * Checks recipient domains exactly after the server substring filter.
     *
     * @param row message projected from the current query page
     * @return true for an exact recipient domain or for an unscoped view
     */
    private boolean inDomain(QueuedMessage row) {
        if (location.kind() != QueueLocation.Kind.DOMAIN) return true;
        return row.recipients() != null
                && row.recipients().keySet().stream()
                        .anyMatch(
                                address ->
                                        address.toLowerCase(Locale.ROOT)
                                                .endsWith("@" + location.value()));
    }

    /**
     * Computes the navigation range for the current query.
     * @return count of visible pages of IDs in the current server-side result
     */
    private int pages() {
        return Math.ceilDiv(ids.size(), PAGE_SIZE);
    }

    /**
     * Starts and tracks one cancellable session-guarded operation.
     *
     * @param <T> projected reply element
     * @param owner verified owner of this read
     * @param start starts the library operation under the session guard
     * @param complete receives complete results on the FX thread if the same owner remains current
     */
    private <T> void read(
            ProfileSessions.Context owner,
            java.util.function.Supplier<ManagementRead<T>> start,
            Consumer<ManagementRead.Result<T>> complete) {
        long revision = generation;
        setStatus("queue.loading");
        sessions.read(
                        owner,
                        active -> {
                            var operation = start.get();
                            pending = operation;
                            return operation.result().toCompletableFuture();
                        })
                .whenComplete(
                        (result, failure) ->
                                Platform.runLater(
                                        () -> {
                                            if (closed
                                                    || revision != generation
                                                    || owner != currentOwner()) return;
                                            pending = null;
                                            if (failure != null)
                                                setStatus(
                                                        ProfileSessions.accessDenied(failure)
                                                                ? "queue.denied"
                                                                : "queue.failed");
                                            else if (result.status()
                                                    == JmapReadResult.Status.COMPLETE)
                                                complete.accept(result);
                                            else if ("forbidden".equals(result.errorType())
                                                    || "accountReadOnly".equals(result.errorType()))
                                                setStatus("queue.denied");
                                            else setStatus("queue.gap");
                                        }));
    }

    /**
     * Remembers the state independently of its translation and updates page navigation.
     *
     * @param key message key for the new state
     * @param args message arguments for this view
     */
    private void setStatus(String key, Object... args) {
        status = key;
        statusArgs = args;
        previous.setDisable(page == 0 || "queue.loading".equals(key));
        next.setDisable(page + 1 >= pages() || "queue.loading".equals(key));
        translate();
    }

    /** Refreshes localized text and derived cell values without re-reading the server. */
    private void translate() {
        ((StringProperty) view.property("status")).set(messages.text(status, statusArgs));
        var owner = currentOwner();
        String header =
                owner == null
                        ? messages.text("profile.locked")
                        : owner.profile().name() + " · " + owner.info().edition();
        if (detail != null)
            header +=
                    " · "
                            + messages.text(
                                    "queue.envelope",
                                    sender(detail.returnPath()),
                                    known(waitTime(detail.createdAt())),
                                    known(date(detail.nextRetry())));
        eventsButton.setDisable(detail == null || owner == null);
        access.setText(header);
        messagesTable.refresh();
        recipientTable.refresh();
    }

    /** Releases network work, locale/session listeners and the managed view/model lifetime. */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        invalidate();
        context.removeListener(sessionChange);
        language.localeProperty().removeListener(localeChange);
        view.close();
        models.close();
    }
}
