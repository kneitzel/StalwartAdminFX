package de.neitzel.stalwartadminfx;

import de.neitzel.net.jmap.stalwart.directory.*;
import de.neitzel.net.jmap.stalwart.management.RegistryWriter.Kind;
import de.neitzel.stalwartadminfx.DirectoryPlan.*;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.*;
import javafx.util.StringConverter;

import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * Session-bound editor for a reviewed list of directory patches. Confirmation and readback run off
 * the FX thread.
 */
final class DirectoryEditDialog {
    /** Operations offered by the qualified registry adapters. */
    enum Action {
        /** Create a domain. */
        DOMAIN,
        /** Create a user account. */
        USER,
        /** Create a group account. */
        GROUP,
        /** Create a resource account. */
        RESOURCE,
        /** Create a mailing list. */
        LIST,
        /** Change the owner name. */
        NAME,
        /** Change the owner description. */
        DESCRIPTION,
        /** Enable or disable a domain. */
        ENABLE,
        /** Add or edit an email alias. */
        ALIAS,
        /** Remove an email alias by its original key. */
        REMOVE_ALIAS,
        /** Add or remove one existing user's group membership. */
        MEMBERSHIP,
        /** Add or remove one exact recipient address. */
        RECIPIENT,
        /** Show why computed properties cannot be written. */
        READ_ONLY
    }

    /** Coordinates directory actions and refresh after applied changes. */
    private final DirectoryWorkspace model;
    /** Provides authenticated access to the preview's registry. */
    private final ProfileSessions sessions;
    /** Identity to which the draft and its readback belong. */
    private final ProfileSessions.Context owner;
    /** Snapshot used to resolve proposed relationships. */
    private final DirectoryIndex index;
    /** Directory object selected when opening this proposal, if any. */
    private final DirectoryIndex.Row selected;
    /** Resolved owner used for operations on aliases and memberships. */
    private final DirectoryIndex.Row principal;
    /** Modal window containing this patch proposal. */
    private final Stage stage = new Stage();
    /** Ordered changes accumulated for review and confirmation. */
    private final DirectoryPlan plan = new DirectoryPlan();
    /** Selects the operation to add to the proposal. */
    private final ComboBox<Action> actions = new ComboBox<>();
    /** Selects a related directory object required by the chosen operation. */
    private final ComboBox<DirectoryIndex.Row> related = new ComboBox<>();
    /** Selects or enters a recipient address for a list change. */
    private final ComboBox<String> recipient = new ComboBox<>();
    /** Accepts the text value for the current operation. */
    private final TextField value = new TextField();
    /** Supplies the boolean choice for the current operation. */
    private final CheckBox flag = new CheckBox();
    /** Shows which object and session own this draft. */
    private final Label context = new Label();
    /** Shows the localized validation or execution outcome. */
    private final Label status = new Label();
    /** Labels the value requested by the selected operation. */
    private final Label inputLabel = new Label();
    /** Displays proposed changes and per-line outcomes. */
    private final ListView<Line> preview = new ListView<>();
    /** Adds the current operation to the draft. */
    private final Button add = new Button();
    /** Executes the confirmed changes. */
    private final Button apply = new Button();
    /** Refreshes the review of proposed effects. */
    private final Button review = new Button();
    /** Drops a proposed change from the draft. */
    private final Button remove = new Button();
    /** Opens DNS and listener setup for the selected domain. */
    private final Button setupDomain=new Button();
    /** Groups the inputs required by the selected operation. */
    private final FlowPane form = new FlowPane(8, 4);
    /** Performs guarded registry reads, writes and readback. */
    private final DirectoryEditGateway gateway;
    /** Invalidates the draft when its session owner changes. */
    private final InvalidationListener auth = ignored -> ownerChanged();
    /** Whether this dialog can still accept asynchronous results. */
    private volatile boolean open = true;
    /** Whether a review or write currently owns the draft. */
    private boolean busy;
    /** Translation key for the latest edit outcome. */
    private String statusKey = "edit.prepare";

    /**
     * Creates a draft for one visible directory object or the creation toolbar.
     *
     * @param model shared directory index and translations
     * @param sessions authenticated service owning the transport
     * @param index confirmed directory snapshot used for the proposal
     * @param selected visible directory row, null for a new object
     * @param parent owner of this modal comparison
     */
    DirectoryEditDialog(
            DirectoryWorkspace model,
            ProfileSessions sessions,
            DirectoryIndex index,
            DirectoryIndex.Row selected,
            Window parent) {
        this.model = model;
        this.sessions = sessions;
        this.index = index;
        this.selected = selected;
        this.owner = model.context.get();
        principal =
                selected != null && selected.kind() == DirectoryIndex.Kind.ALIAS
                        ? index.row(selected.owner())
                        : selected;
        gateway = new DirectoryEditGateway(sessions, owner, () -> open);
        stage.initOwner(parent);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(model.text("edit.title"));
        var root = new VBox(9);
        root.setPadding(new Insets(12));
        actions.setId("editAction");
        related.setId("editRelated");
        recipient.setId("editRecipient");
        value.setId("editValue");
        flag.setId("editFlag");
        recipient.setEditable(true);
        preview.setId("editPreview");
        status.setId("editStatus");
        context.setId("editOwner");
        status.setWrapText(true);
        context.setWrapText(true);
        actions.setConverter(
                new StringConverter<>() {
                    /** {@inheritDoc} */
                    @Override
                    public String toString(Action a) {
                        return a == null ? "" : model.text("edit.action." + a);
                    }

                    /** {@inheritDoc} */
                    @Override
                    public Action fromString(String s) {
                        throw new UnsupportedOperationException();
                    }
                });
        related.setConverter(
                new StringConverter<>() {
                    /** {@inheritDoc} */
                    @Override
                    public String toString(DirectoryIndex.Row r) {
                        return r == null ? "" : display(r);
                    }

                    /** {@inheritDoc} */
                    @Override
                    public DirectoryIndex.Row fromString(String s) {
                        throw new UnsupportedOperationException();
                    }
                });
        List<Action> choices = choices();
        actions.getItems().setAll(choices);
        actions.setOnAction(e -> setup());
        configure(add, "editStage", "edit.stage", this::stageInput);
        configure(
                remove,
                "editRemove",
                "edit.unstage",
                () -> {
                    int i = preview.getSelectionModel().getSelectedIndex();
                    if (i >= 0) plan.remove(i);
                    render();
                });
        configure(apply, "editApply", "edit.apply", () -> run(true));
        configure(review, "editReview", "edit.review", () -> run(false));
        configure(setupDomain,"editSetup","setup.title",()->{
            var line=createdDomain();
            if(line!=null){
                stage.close();
                model.setup(owner,line.resultId(),line.change().key(),parent);
            }
        });
        setupDomain.managedProperty().bind(setupDomain.visibleProperty());
        preview.getSelectionModel().selectedItemProperty().addListener((o,b,a)->setupDomain.setVisible(!busy && createdDomain()!=null));
        var cancel = new Button(model.text("edit.close"));
        cancel.setOnAction(e -> stage.close());
        preview.setCellFactory(
                v ->
                        new ListCell<>() {
                            /** {@inheritDoc} */
                            @Override
                            protected void updateItem(Line l, boolean empty) {
                                super.updateItem(l, empty);
                                setText(empty || l == null ? null : describe(l));
                            }
                        });
        inputLabel.setWrapText(true);
        inputLabel.setLabelFor(value);
        VBox.setVgrow(preview, Priority.ALWAYS);
        root.getChildren()
                .addAll(
                        context,
                        actions,
                        inputLabel,
                        form,
                        add,
                        preview,
                        new FlowPane(8, 4, remove, review, apply, setupDomain, cancel),
                        status);
        stage.setScene(new Scene(root, 780, 420));
        stage.setOnHidden(
                e -> {
                    open = false;
                    model.context.removeListener(auth);
                });
        model.context.addListener(auth);
        if (!choices.isEmpty()) actions.setValue(choices.getFirst());
        setup();
        stage.show();
    }

    /** Closes the editor immediately when its identity or effective grants change. */
    private void ownerChanged() {
        if (model.context.get() != owner || sessions.current() != owner) stage.close();
    }

    /**
     * Returns the object types and operations reachable from this selected row.
     *
     * @return the supported actions in operator presentation order
     */
    private List<Action> choices() {
        if (selected == null)
            return List.of(Action.DOMAIN, Action.USER, Action.GROUP, Action.RESOURCE, Action.LIST);
        return switch (selected.kind()) {
            case DOMAIN ->
                    List.of(Action.NAME, Action.DESCRIPTION, Action.ENABLE, Action.READ_ONLY);
            case ALIAS -> List.of(Action.ALIAS, Action.REMOVE_ALIAS, Action.READ_ONLY);
            case USER, GROUP ->
                    List.of(
                            Action.NAME,
                            Action.DESCRIPTION,
                            Action.MEMBERSHIP,
                            Action.ALIAS,
                            Action.READ_ONLY);
            case RESOURCE ->
                    List.of(Action.NAME, Action.DESCRIPTION, Action.ALIAS, Action.READ_ONLY);
            case LIST ->
                    List.of(
                            Action.NAME,
                            Action.DESCRIPTION,
                            Action.RECIPIENT,
                            Action.ALIAS,
                            Action.READ_ONLY);
            default -> List.of(Action.READ_ONLY);
        };
    }

    /**
     * Configures the input that belongs to the selected registry action without changing staged
     * proposals.
     */
    private void setup() {
        var action = actions.getValue();
        if (action == null) return;
        value.clear();
        related.getItems().clear();
        recipient.getItems().clear();
        recipient.getEditor().clear();
        flag.setSelected(true);
        flag.setText(model.text("edit.included"));
        inputLabel.setText(model.text("edit.hint." + action));
        var controls = form.getChildren();
        controls.clear();
        if (selected == null) {
            controls.add(value);
            if (action != Action.DOMAIN) {
                populate(DirectoryIndex.Kind.DOMAIN);
                controls.add(related);
            }
        } else
            switch (action) {
                case NAME -> {
                    value.setText(name(principal));
                    controls.add(value);
                }
                case DESCRIPTION -> {
                    value.setText(Objects.toString(description(principal), ""));
                    controls.add(value);
                }
                case ENABLE -> {
                    flag.setSelected(Boolean.TRUE.equals(principal.active()));
                    controls.add(flag);
                }
                case MEMBERSHIP -> {
                    populate(
                            selected.kind() == DirectoryIndex.Kind.GROUP
                                    ? DirectoryIndex.Kind.USER
                                    : DirectoryIndex.Kind.GROUP);
                    controls.addAll(related, flag);
                }
                case RECIPIENT -> {
                    var list = (MailingList) principal.record();
                    if (list.recipients() != null) recipient.getItems().addAll(list.recipients());
                    controls.addAll(recipient, flag);
                }
                case ALIAS -> {
                    populate(DirectoryIndex.Kind.DOMAIN);
                    if (selected.record() instanceof EmailAlias a) {
                        value.setText(a.name());
                        related.setValue(
                                index.row(
                                        selected.domain() == null ? "" : "d:" + selected.domain()));
                        flag.setSelected(Boolean.TRUE.equals(a.enabled()));
                    }
                    controls.addAll(value, related, flag);
                }
                case REMOVE_ALIAS -> {}
                case READ_ONLY ->
                        controls.add(
                                new Label(display(selected) + " · " + show(selected.address())));
                default -> throw new IllegalStateException();
            }
        value.setAccessibleText(inputLabel.getText());
        related.setAccessibleText(inputLabel.getText());
        recipient.setAccessibleText(inputLabel.getText());
        context.setText(
                owner.profile().name()
                        + " · "
                        + owner.session().username()
                        + " · "
                        + (principal == null ? model.text("edit.new") : display(principal)));
        render();
    }

    /**
     * Fills a related-object chooser with confirmed identities in this same account.
     *
     * @param kind required related object kind
     */
    private void populate(DirectoryIndex.Kind kind) {
        related.getItems().setAll(index.rows().stream().filter(r -> r.kind() == kind).toList());
        if (!related.getItems().isEmpty()) related.setValue(related.getItems().getFirst());
    }

    /**
     * Returns the exact stored name, without any presentation fallback.
     *
     * @param row selected domain, account or mailing list
     * @return the observed name or null when missing
     */
    private static String name(DirectoryIndex.Row row) {
        return switch (row.record()) {
            case DirectoryDomain d -> d.name();
            case DirectoryAccount a -> a.name();
            case MailingList l -> l.name();
            default -> null;
        };
    }

    /**
     * Returns the originally observed owner description.
     *
     * @param row selected domain, account or mailing list
     * @return the observed description, possibly null
     */
    private static String description(DirectoryIndex.Row row) {
        return switch (row.record()) {
            case DirectoryDomain d -> d.description();
            case DirectoryAccount a -> a.description();
            case MailingList l -> l.description();
            default -> null;
        };
    }

    /**
     * Displays a target or related identity with its exact ID.
     *
     * @param row selected owner or linked object
     * @return operator-visible name and server ID
     */
    private String display(DirectoryIndex.Row row) {
        return model.name(row) + " [" + row.key().substring(2) + "]";
    }

    /**
     * Returns the typed wire target of a confirmed directory row.
     *
     * @param row actual domain, account or list that owns the edited field
     * @return registry kind, wire identity, variant and display label
     */
    private Target target(DirectoryIndex.Row row) {
        return switch (row.record()) {
            case DirectoryDomain d -> new Target(Kind.DOMAIN, d.id(), "", display(row));
            case DirectoryAccount a -> new Target(Kind.ACCOUNT, a.id(), a.variant(), display(row));
            case MailingList l -> new Target(Kind.MAILING_LIST, l.id(), "", display(row));
            default -> throw new IllegalArgumentException();
        };
    }

    /**
     * Requires a known domain, group or member from the current typed chooser.
     *
     * @return the selected related directory object
     * @throws NullPointerException when no related object is selected
     */
    private DirectoryIndex.Row choice() {
        return Objects.requireNonNull(related.getValue());
    }

    /**
     * Requires a nonempty name without silently rewriting the operator's spelling.
     *
     * @return proposed literal text
     * @throws IllegalArgumentException when the value is blank
     */
    private String nameInput() {
        if (value.getText().isBlank()) throw new IllegalArgumentException();
        return value.getText();
    }

    /**
     * Captures field-local before and after values from the displayed snapshot.
     *
     * @return the proposal attributed to its actual storage owner
     * @throws IllegalArgumentException for an unsupported operation or invalid input
     */
    private Change proposal() {
        Action action = actions.getValue();
        if (selected == null) {
            var kind =
                    action == Action.DOMAIN
                            ? Kind.DOMAIN
                            : action == Action.LIST ? Kind.MAILING_LIST : Kind.ACCOUNT;
            String variant =
                    switch (action) {
                        case USER -> "User";
                        case GROUP -> "Group";
                        case RESOURCE -> "Resource";
                        default -> "";
                    };
            String name = nameInput();
            var spec = new LinkedHashMap<String, Object>();
            spec.put("name", name);
            if (kind != Kind.DOMAIN) spec.put("domainId", target(choice()).id());
            if (kind == Kind.ACCOUNT) spec.put("@type", variant);
            String label = kind == Kind.DOMAIN ? name : name + "@" + choice().label();
            return new Change(
                    new Target(kind, null, variant, label),
                    Field.CREATE,
                    name,
                    null,
                    Map.copyOf(spec));
        }
        var t = target(principal);
        return switch (action) {
            case NAME -> new Change(t, Field.NAME, "", name(principal), nameInput());
            case DESCRIPTION ->
                    new Change(t, Field.DESCRIPTION, "", description(principal), value.getText());
            case ENABLE ->
                    new Change(
                            t,
                            Field.ENABLE,
                            "",
                            Objects.requireNonNull(principal.active()),
                            flag.isSelected());
            case RECIPIENT -> {
                String address = recipient.getEditor().getText();
                if (address.isBlank() || !address.contains("@"))
                    throw new IllegalArgumentException();
                var recipients =
                        Objects.requireNonNull(((MailingList) principal.record()).recipients());
                yield new Change(
                        t,
                        Field.RECIPIENT,
                        address,
                        recipients.contains(address),
                        flag.isSelected());
            }
            case MEMBERSHIP -> {
                var user = selected.kind() == DirectoryIndex.Kind.GROUP ? choice() : principal;
                var group = selected.kind() == DirectoryIndex.Kind.GROUP ? principal : choice();
                String groupId = target(group).id();
                var groups = Objects.requireNonNull(((DirectoryAccount) user.record()).groups());
                boolean contains = groups.stream().anyMatch(g -> groupId.equals(g.id()));
                yield new Change(
                        target(user), Field.MEMBERSHIP, groupId, contains, flag.isSelected());
            }
            case ALIAS, REMOVE_ALIAS -> {
                var current = selected.record() instanceof EmailAlias a ? a : null;
                String storage = current == null ? vacantKey() : current.key();
                var original = current == null ? null : alias(current);
                Object next = null;
                if (action != Action.REMOVE_ALIAS) {
                    var after = new LinkedHashMap<String, Object>();
                    if (original != null) after.putAll(original);
                    after.put("name", nameInput());
                    after.put("domainId", target(choice()).id());
                    after.put("enable", flag.isSelected());
                    next = Map.copyOf(after);
                }
                yield new Change(t, Field.ALIAS, storage, original, next);
            }
            default -> throw new IllegalArgumentException();
        };
    }

    /**
     * Projects the selected alias baseline, including fields that an edit must preserve.
     *
     * @param a alias with original storage key and selected domain
     * @return the qualified field values used for comparison
     */
    private static Map<String, Object> alias(EmailAlias a) {
        var map = new LinkedHashMap<String, Object>();
        map.put("name", Objects.requireNonNull(a.name()));
        map.put("domainId", Objects.requireNonNull(a.domain()).id());
        map.put("enable", Objects.requireNonNull(a.enabled()));
        if (a.description() != null) map.put("description", a.description());
        return Map.copyOf(map);
    }

    /**
     * Selects a vacant numeric key in the original sparse alias collection and this draft.
     *
     * @return an unused entry key to be checked again just before saving
     */
    private String vacantKey() {
        var aliases =
                principal.record() instanceof DirectoryAccount a
                        ? a.aliases()
                        : ((MailingList) principal.record()).aliases();
        var keys = new HashSet<>(Objects.requireNonNull(aliases).keySet());
        for (var l : plan.lines())
            if (l.change().field() == Field.ALIAS) keys.add(l.change().key());
        int i = 0;
        while (keys.contains(Integer.toString(i))) i++;
        return Integer.toString(i);
    }

    /** Stages the operator input while preserving all proposals on validation failure. */
    private void stageInput() {
        try {
            var change = proposal();
            if (!DirectoryEditGateway.allowed(
                    owner, change.target().kind(), change.field() == Field.CREATE)) {
                statusKey = "edit.blocked";
            } else if (Objects.equals(change.before(), change.after())) statusKey = "edit.noChange";
            else {
                plan.stage(change);
                statusKey = "edit.prepare";
            }
        } catch (RuntimeException invalid) {
            statusKey = "edit.invalid";
        }
        render();
    }

    /**
     * Runs the confirmed save or a read-only conflict comparison on a virtual thread.
     *
     * @param write whether to save ready entries or to review existing outcomes
     */
    private void run(boolean write) {
        if (busy || !open || owner != sessions.current()) return;
        busy = true;
        statusKey = "edit.busy";
        render();
        CompletableFuture.runAsync(
                        () -> {
                            if (write) plan.apply(gateway);
                            else plan.review(gateway);
                        },
                        Thread::startVirtualThread)
                .whenComplete(
                        (v, e) ->
                                Platform.runLater(
                                        () -> {
                                            boolean active = owner == sessions.current();
                                            if (active && write) model.refreshIfOpen();
                                            if (!open || !active) return;
                                            busy = false;
                                            statusKey = e == null ? "edit.result" : "edit.failed";
                                            render();
                                        }));
    }

    /**
     * Builds a complete before/after/result line, including the real patch owner.
     *
     * @param line proposal and observed outcome
     * @return translated comparison for the operator
     */
    private String describe(Line line) {
        var c = line.change();
        boolean observed =
                line.observed() != null
                        || switch (line.status()) {
                            case VERIFIED, CONFLICT, MISMATCH -> true;
                            default -> false;
                        };
        return c.target().label()
                + " · "
                + model.text("edit.field." + c.field())
                + " "
                + c.key()
                + " · "
                + show(c.before())
                + " → "
                + show(c.after())
                + " · "
                + model.text("edit.status." + line.status())
                + (observed
                        ? " · " + model.text("edit.observed") + " " + show(line.observed())
                        : "")
                + (line.resultId() == null ? "" : " [" + line.resultId() + "]")
                + (line.error().isEmpty() ? "" : " · " + line.error());
    }

    /**
     * Renders an absent value visibly in a comparison.
     *
     * @param v observed or proposed value
     * @return display representation including an absence marker
     */
    private String show(Object v) {
        return v == null ? "∅" : v.toString();
    }

    /**
     * Binds a local command and its stable UI identifier.
     *
     * @param b command control
     * @param id accessible UI identifier
     * @param key translation key
     * @param action handler for the command
     */
    private void configure(Button b, String id, String key, Runnable action) {
        b.setId(id);
        b.setText(model.text(key));
        b.setOnAction(e -> action.run());
    }

    /** Returns the selected independently verified domain creation.
     * @return confirmed row or null until a created domain is selected
     */
    private Line createdDomain(){
        Line selected=preview.getSelectionModel().getSelectedItem();
        if(selected==null && preview.getItems().size()==1)selected=preview.getItems().getFirst();
        return selected!=null && selected.status()==Status.VERIFIED && selected.resultId()!=null &&
                selected.change().field()==Field.CREATE && selected.change().target().kind()==Kind.DOMAIN?selected:null;
    }

    /** Updates draft outcomes and disables edits while the worker owns the plan. */
    private void render() {
        var action = actions.getValue();
        Kind kind =
                principal == null
                        ? (action == Action.DOMAIN
                                ? Kind.DOMAIN
                                : action == Action.LIST ? Kind.MAILING_LIST : Kind.ACCOUNT)
                        : target(principal).kind();
        boolean allowed = DirectoryEditGateway.allowed(owner, kind, principal == null);
        actions.setDisable(busy);
        form.setDisable(busy);
        add.setDisable(busy || !allowed || action == Action.READ_ONLY);
        if (!busy) {
            preview.getItems().setAll(plan.lines());
            preview.refresh();
        }
        apply.setDisable(busy || plan.lines().stream().noneMatch(l -> l.status() == Status.READY));
        remove.setDisable(busy || plan.lines().isEmpty());
        review.setDisable(busy || plan.lines().isEmpty());
        setupDomain.setVisible(!busy && createdDomain()!=null);
        status.setText(
                model.text(
                        !allowed
                                ? "edit.blocked"
                                : action == Action.READ_ONLY ? "edit.readOnly" : statusKey));
    }
}
