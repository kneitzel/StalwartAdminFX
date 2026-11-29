package de.neitzel.stalwartadminfx;

import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;

/** Virtualized directory inspector and editor with keyboard-accessible relationship navigation. */
final class DirectoryDetails extends VBox {
    /** Provides translations and profile-scoped actions for the selected object. */
    private final DirectoryWorkspace model;
    /** Caption of the selected directory object. */
    private final Label title = new Label();
    /** Reports lookup or access status to the operator. */
    private final Label status = new Label();
    /** Lists fields and navigable relationships of the selected row. */
    private final ListView<DirectoryIndex.Detail> items = new ListView<>();
    /** Opens the object referenced by the selected detail. */
    private final Button follow = new Button();

    /** Opens the queue for the current primary DNS name or selected alias. */
    private final Button queue = new Button();

    /** Opens check profiles for the selected primary name or alias. */
    private final Button checks = new Button();
    /** Opens setup evidence for the selected domain. */
    private final Button setup = new Button();
    /** Opens the selected domain's deletion preview. */
    private final Button deletion = new Button();
    /** Opens a proposed patch for the selected object. */
    private final Button edit = new Button();
    /** Load state that supplied the selected object's details. */
    private DirectoryLoad.State state;
    /** Currently inspected directory row, or null before selection. */
    private DirectoryIndex.Row row;

    /**
     * Creates an inspector or editor for the currently authenticated directory.
     *
     * @param model active session and navigation owner
     */
    DirectoryDetails(DirectoryWorkspace model) {
        this.model = model;
        setSpacing(6);
        setPadding(new Insets(8));
        title.setId("directoryTitle");
        status.setWrapText(true);
        items.setId("directoryDetails");
        follow.setId("directoryFollow");
        queue.setId("directoryQueue");
        setup.setId("directorySetup");
        setup.managedProperty().bind(setup.visibleProperty());
        setup.setOnAction(e->{
            if(row!=null && row.record() instanceof de.neitzel.net.jmap.stalwart.directory.DirectoryDomain d
                    && model.state.get()!=null && model.state.get().index().row(row.key())==row)
                model.setup(model.context.get(),d.id(),d.name(),getScene().getWindow());
        });
        edit.setId("directoryEdit");
        edit.managedProperty().bind(edit.visibleProperty());
        edit.setOnAction(e -> model.edit(row, getScene().getWindow()));
        queue.managedProperty().bind(queue.visibleProperty());
        items.getSelectionModel()
                .selectedItemProperty()
                .addListener(
                        (o, before, after) ->
                                queue.setDisable(model.queueLocation(row, after) == null));
        queue.setOnAction(e -> model.openQueue(row, items.getSelectionModel().getSelectedItem()));
        checks.setId("directoryChecks");
        checks.managedProperty().bind(checks.visibleProperty());
        checks.setOnAction(e -> {
            String dns = model.diagnosticDomain(row, items.getSelectionModel().getSelectedItem());
            if (dns != null) model.diagnostic.accept(model.context.get(), dns);
        });
        items.setCellFactory(
                view ->
                        new ListCell<>() {
                            @Override
                            protected void updateItem(DirectoryIndex.Detail detail, boolean empty) {
                                super.updateItem(detail, empty);
                                setText(
                                        empty || detail == null
                                                ? null
                                                : model.text(detail.label())
                                                        + " · "
                                                        + model.value(detail)
                                                        + (detail.target() == null ? "" : "  ↗"));
                            }
                        });
        follow.disableProperty()
                .bind(
                        items.getSelectionModel()
                                .selectedItemProperty()
                                .map(v -> v.target() == null)
                                .orElse(true));
        follow.setOnAction(e -> navigate());
        items.setOnKeyPressed(
                e -> {
                    if (e.getCode() == KeyCode.ENTER) {
                        navigate();
                        e.consume();
                    }
                });
        items.setOnMouseClicked(
                e -> {
                    if (e.getClickCount() == 2) navigate();
                });
        VBox.setVgrow(items, Priority.ALWAYS);
        deletion.setId("directoryDeletion");
        deletion.setOnAction(
                e -> {
                    var owner = model.context.get();
                    if (row != null
                            && row.record()
                                    instanceof
                                    de.neitzel.net.jmap.stalwart.directory.DirectoryDomain domain
                            && getScene() != null)
                        model.deletions.open(owner, domain, getScene().getWindow());
                });
        getChildren().addAll(title, status, items, new FlowPane(8, 4, follow, queue, checks, edit, setup, deletion));
    }

    /** Assigns distinct accessibility and test IDs for the persistent inspector tool. */
    void inspectorIds() {
        setId("directoryInspector");
        title.setId("inspectorTitle");
        items.setId("inspectorFields");
        follow.setId("inspectorFollow");
        queue.setId("inspectorQueue");
        checks.setId("inspectorChecks");
        edit.setId("inspectorEdit"); setup.setId("inspectorSetup");
    }

    /**
     * Renders the selected row and its confirmed relationships.
     *
     * @param value selected directory row
     * @param progress current source coverage
     */
    void show(DirectoryIndex.Row value, DirectoryLoad.State progress) {
        boolean changed =
                state == null
                        || progress == null
                        || state.index() != progress.index()
                        || row != value;
        this.state = progress;
        row = value;
        title.setText(value == null ? model.text("dir.select") : model.name(value));
        status.setText(progress == null ? "" : model.progress(progress));
        follow.setText(model.text("dir.follow"));
        queue.setText(model.text("dir.queue"));
        checks.setText(model.text("queueChecks"));
        checks.setVisible(value != null && value.kind() == DirectoryIndex.Kind.DOMAIN);
        edit.setText(model.text("edit.button"));
        setup.setText(model.text("setup.title"));setup.setVisible(value != null && value.kind()==DirectoryIndex.Kind.DOMAIN);
        edit.setVisible(value != null && model.editable(value));
        queue.setVisible(value != null && value.kind() == DirectoryIndex.Kind.DOMAIN);
        queue.setDisable(
                model.queueLocation(value, items.getSelectionModel().getSelectedItem()) == null);

        deletion.setText(model.text("del.open"));
        boolean isDomain = value != null && value.kind() == DirectoryIndex.Kind.DOMAIN;
        deletion.setVisible(isDomain);
        deletion.setManaged(isDomain);
        var context = model.context.get();
        deletion.setDisable(
                context == null
                        || !context.allows("sysDomainDestroy")
                        || !context.schema().qualifiedForWrites());
        if (changed) {
            var fields = new java.util.ArrayList<DirectoryIndex.Detail>();
            if (value != null) {
                fields.addAll(progress.index().details(value));
                var owner = model.context.get();
                fields.add(
                        new DirectoryIndex.Detail("dir.col.profile", owner.profile().name(), null));
                fields.add(
                        new DirectoryIndex.Detail(
                                "dir.identity",
                                owner.session().username() + " (" + owner.accountId() + ")",
                                null));
                String right =
                        switch (value.kind()) {
                            case DOMAIN -> "sysDomainGet";
                            case LIST -> "sysMailingListGet";
                            case DKIM -> "sysDkimSignatureGet";
                            case TASK -> "sysTaskGet";
                            case ALIAS ->
                                    value.owner().startsWith("l:")
                                            ? "sysMailingListGet"
                                            : "sysAccountGet";
                            case ACTION -> "";
                            default -> "sysAccountGet";
                        };
                if (!right.isEmpty())
                    fields.add(new DirectoryIndex.Detail("dir.permission", right, null));
                fields.add(new DirectoryIndex.Detail("dir.schema", owner.schema().hash(), null));
                fields.add(
                        new DirectoryIndex.Detail(
                                "dir.observed",
                                java.time.format.DateTimeFormatter.ofLocalizedDateTime(
                                                java.time.format.FormatStyle.MEDIUM)
                                        .withLocale(model.messages.getLocale())
                                        .withZone(java.time.ZoneId.systemDefault())
                                        .format(progress.observedAt()),
                                null));
            }
            items.getItems().setAll(fields);
        }
        items.refresh();
    }

    /** Shows an unavailable restored record separately from an empty inspector selection. */
    void missingRecord() {
        title.setText(model.text("dir.unavailable"));
    }

    /** Opens the selected relationship through the current identity guard. */
    private void navigate() {
        var detail = items.getSelectionModel().getSelectedItem();
        if (state != null && detail != null && detail.target() != null)
            model.activate(state.index().row(detail.target()));
    }
}
