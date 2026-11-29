package de.neitzel.stalwartadminfx;

import de.neitzel.fx.i18n.Messages;
import de.neitzel.stalwartadminfx.checks.mail.MailTarget;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.stage.Window;

import java.util.*;
import java.util.function.Supplier;

/**
 * Edits an explicit mail delivery route. Password fields are represented only by runtime secret
 * references.
 */
final class MailEditor {

    /** Groups the modal mail-target editor entry points. */
    private MailEditor() {}

    /**
     * Edits the general timing, independent sender and destination, and optional DSN mailbox.
     *
     * @param window owning stage
     * @param m workbench translations
     * @param old prior target or null to create
     * @return saved non-secret configuration, or empty when dismissed
     */
    static Optional<MailTarget> show(Window window, Messages m, MailTarget old) {
        var dialog = new Dialog<MailTarget>();
        dialog.initOwner(window);
        dialog.setTitle(m.text("mail.add"));
        var save = new ButtonType(m.text("save"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);
        var tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        var general = grid();
        var name = new TextField(old == null ? "" : old.name());
        var alias = new TextField(old == null ? "" : old.alias());
        var route = new ComboBox<MailTarget.Route>();
        route.setConverter(
                new javafx.util.StringConverter<>() {
                    @Override
                    public String toString(MailTarget.Route value) {
                        return value == null ? "" : m.text("probe.result.route-" + value.name());
                    }

                    @Override
                    public MailTarget.Route fromString(String value) {
                        throw new UnsupportedOperationException();
                    }
                });
        route.getItems().setAll(MailTarget.Route.values());
        route.setValue(old == null ? MailTarget.Route.INTERNAL : old.route());
        var total = new TextField("" + (old == null ? 60 : old.timeoutSeconds()));
        var timeout = new TextField("" + (old == null ? 30 : old.receiptSeconds()));
        var grace = new TextField("" + (old == null ? 5 : old.graceSeconds()));
        var cleanup = new CheckBox(m.text("mail.cleanup"));
        cleanup.setSelected(old != null && old.cleanup());
        var bounce = new CheckBox(m.text("mail.dsn"));
        bounce.setSelected(old != null && old.bounceMailbox() != null);
        row(general, m, "probe.name", name);
        row(general, m, "probe.alias", alias);
        row(general, m, "mail.route", route);
        row(general, m, "probe.seconds", total);
        row(general, m, "mail.expected", timeout);
        row(general, m, "mail.grace", grace);
        general.addRow(general.getRowCount(), cleanup, bounce);
        var from =
                new AccountForm(
                        m,
                        "sender",
                        List.of(
                                MailTarget.Method.JMAP,
                                MailTarget.Method.SMTPS,
                                MailTarget.Method.SMTP_STARTTLS),
                        old == null ? null : old.sender());
        var to =
                new AccountForm(
                        m,
                        "receiver",
                        List.of(
                                MailTarget.Method.JMAP,
                                MailTarget.Method.IMAPS,
                                MailTarget.Method.IMAP_STARTTLS),
                        old == null ? null : old.recipient());
        var reports =
                new AccountForm(
                        m,
                        "dsn",
                        List.of(MailTarget.Method.IMAPS, MailTarget.Method.IMAP_STARTTLS),
                        old == null ? null : old.bounceMailbox());
        var dsnTab = new Tab(m.text("mail.dsnTab"), reports.grid);
        dsnTab.disableProperty().bind(bounce.selectedProperty().not());
        tabs.getTabs()
                .addAll(
                        new Tab(m.text("mail.general"), general),
                        new Tab(m.text("mail.sender"), from.grid),
                        new Tab(m.text("mail.receiver"), to.grid),
                        dsnTab);
        var id = old == null ? UUID.randomUUID() : old.id();
        Supplier<MailTarget> form =
                () ->
                        new MailTarget(
                                id,
                                name.getText().strip(),
                                alias.getText().strip(),
                                route.getValue(),
                                from.value(),
                                to.value(),
                                bounce.isSelected() ? reports.value() : null,
                                Integer.parseInt(total.getText()),
                                Integer.parseInt(timeout.getText()),
                                Integer.parseInt(grace.getText()),
                                cleanup.isSelected());
        var error = new Label();
        error.setWrapText(true);
        error.setStyle("-fx-padding: 4 8");
        var saveButton = (Button) dialog.getDialogPane().lookupButton(save);
        saveButton.addEventFilter(
                javafx.event.ActionEvent.ACTION,
                event -> {
                    try {
                        form.get();
                    } catch (RuntimeException invalid) {
                        error.setText(m.text("mail.invalid"));
                        event.consume();
                    }
                });
        dialog.getDialogPane().setContent(new javafx.scene.layout.VBox(6, tabs, error));
        dialog.setResultConverter(type -> type == save ? form.get() : null);
        return dialog.showAndWait();
    }

    /**
     * Creates a consistent tab form with label-control associations.
     *
     * @return grid for a dialog tab
     */
    private static GridPane grid() {
        var grid = new GridPane(8, 6);
        grid.setPadding(new Insets(8));
        return grid;
    }

    /**
     * Adds one labeled, keyboard-accessible form field.
     *
     * @param grid destination grid
     * @param m workbench translations
     * @param key label translation key
     * @param node labeled control
     */
    private static void row(GridPane grid, Messages m, String key, Node node) {
        var label = new Label(m.text(key));
        label.setLabelFor(node);
        grid.addRow(grid.getRowCount(), label, node);
    }

    /** Edits a single mailbox endpoint and its public credential lookup name. */
    private static final class AccountForm {
        /** Form containing inputs for a single mail endpoint. */
        final GridPane grid = grid();
        /** Selects one of the transport methods allowed for this endpoint role. */
        final ComboBox<MailTarget.Method> method = new ComboBox<>();
        /** Accepts the network host to contact. */
        final TextField host = new TextField();
        /** Accepts the port for the selected transport. */
        final TextField port = new TextField();
        /** Accepts the authentication username. */
        final TextField login = new TextField();
        /** Accepts the sender or recipient address for this endpoint. */
        final TextField address = new TextField();
        /** Accepts the reference used to resolve a secret at execution time. */
        final TextField credential = new TextField();
        /** Accepts the mailbox name used to store or verify the probe. */
        final TextField mailbox = new TextField();
        /** Accepts an explicit JMAP account ID when required. */
        final TextField account = new TextField();

        /**
         * Creates fields limited to the transport methods supported by this role.
         *
         * @param m workbench translations
         * @param prefix prefix for control IDs
         * @param choices methods allowed for this endpoint role
         * @param old previous settings or null for a new target
         */
        AccountForm(
                Messages m,
                String prefix,
                List<MailTarget.Method> choices,
                MailTarget.Endpoint old) {
            method.getItems().setAll(choices);
            method.setValue(old == null ? choices.getFirst() : old.method());
            method.valueProperty().addListener((obs, a, b) -> port.setText("" + defaultPort(b)));
            port.setText("" + (old == null ? defaultPort(method.getValue()) : old.port()));
            if (old != null) {
                host.setText(old.host());
                login.setText(old.login());
                address.setText(old.address());
                credential.setText(old.credential());
                mailbox.setText(old.mailbox());
                account.setText(old.accountId());
            }
            var keys =
                    List.of(
                            "method",
                            "host",
                            "port",
                            "login",
                            "address",
                            "credential",
                            "mailbox",
                            "account");
            var nodes =
                    List.<Node>of(method, host, port, login, address, credential, mailbox, account);
            for (int i = 0; i < keys.size(); i++) {
                nodes.get(i).setId("mail-" + prefix + "-" + keys.get(i));
                row(grid, m, "mail." + keys.get(i), nodes.get(i));
            }
        }

        /**
         * Chooses the standard port for new targets, which remains editable.
         *
         * @param method selected transport
         * @return default TCP port
         */
        static int defaultPort(MailTarget.Method method) {
            return switch (method) {
                case JMAP -> 443;
                case SMTPS -> 465;
                case SMTP_STARTTLS -> 587;
                case IMAPS -> 993;
                case IMAP_STARTTLS -> 143;
            };
        }

        /**
         * Builds a validated immutable endpoint from the displayed values.
         *
         * @return immutable, validated endpoint
         * @throws IllegalArgumentException when a field or port is invalid
         */
        MailTarget.Endpoint value() {
            return new MailTarget.Endpoint(
                    method.getValue(),
                    host.getText().strip(),
                    Integer.parseInt(port.getText()),
                    login.getText().strip(),
                    address.getText().strip(),
                    credential.getText().strip(),
                    mailbox.getText().strip(),
                    account.getText().strip());
        }
    }
}
