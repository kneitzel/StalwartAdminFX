package de.neitzel.stalwartadminfx;

import de.neitzel.fx.i18n.Messages;
import de.neitzel.stalwartadminfx.checks.protocol.ProtocolTarget;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.stage.Window;

import java.util.*;
import java.util.function.Supplier;

/** Edits one non-secret diagnostic endpoint without initiating a measurement. */
final class ProtocolEditor {

    /** Groups the modal protocol-target editor entry points. */
    private ProtocolEditor() {}

    /**
     * Opens an endpoint editor with defaults from the selected session.
     *
     * @param window owner of this modal dialog
     * @param messages application translations
     * @param before previous endpoint or null when adding
     * @param active connected profile used only to prefill public settings
     * @return validated endpoint when saved
     */
    static Optional<ProtocolTarget> show(
            Window window,
            Messages messages,
            ProtocolTarget before,
            ProfileSessions.Context active) {
        var dialog = new Dialog<ProtocolTarget>();
        dialog.initOwner(window);
        dialog.setTitle(messages.text(before == null ? "probe.add" : "probe.edit"));
        var save = new ButtonType(messages.text("save"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);
        var grid = new GridPane(8, 6);
        grid.setPadding(new Insets(8));
        var name = new TextField(before == null ? "" : before.name());
        var alias = new TextField(before == null ? "" : before.alias());
        var method = new ComboBox<ProtocolTarget.Method>();
        method.setConverter(
                new javafx.util.StringConverter<>() {
                    @Override
                    public String toString(ProtocolTarget.Method value) {
                        return value == null
                                ? ""
                                : messages.text(
                                        "check.alias."
                                                + value.name()
                                                        .toLowerCase(Locale.ROOT)
                                                        .replace('_', '-'));
                    }

                    @Override
                    public ProtocolTarget.Method fromString(String text) {
                        throw new UnsupportedOperationException();
                    }
                });
        method.getItems().setAll(ProtocolTarget.Method.values());
        method.setValue(before == null ? ProtocolTarget.Method.TLS : before.method());
        var host =
                new TextField(
                        before != null
                                ? before.host()
                                : active != null ? active.profile().origin().getHost() : "");
        int defaultPort = active == null ? -1 : active.profile().origin().getPort();
        var port =
                new TextField(
                        String.valueOf(
                                before != null
                                        ? before.port()
                                        : defaultPort > 0 ? defaultPort : 443));
        var address = new TextField(before == null ? "" : before.address());
        var profile =
                new TextField(
                        before != null && before.serverProfile() != null
                                ? before.serverProfile().toString()
                                : active != null ? active.profile().id().toString() : "");
        var recipient = new TextField(before == null ? "" : before.recipient());
        var seconds = new TextField(String.valueOf(before == null ? 15 : before.timeoutSeconds()));
        var warn = new TextField(String.valueOf(before == null ? 30 : before.warningDays()));
        var names =
                List.of(
                        "name",
                        "alias",
                        "method",
                        "host",
                        "port",
                        "address",
                        "profile",
                        "recipient",
                        "seconds",
                        "warning");
        var fields =
                List.<Node>of(
                        name, alias, method, host, port, address, profile, recipient, seconds,
                        warn);
        for (int i = 0; i < fields.size(); i++) {
            var label = new Label(messages.text("probe." + names.get(i)));
            label.setLabelFor(fields.get(i));
            fields.get(i).setId("probe-" + names.get(i));
            grid.addRow(i, label, fields.get(i));
        }
        var validation = new Label();
        grid.add(validation, 0, fields.size(), 2, 1);
        var id = before == null ? UUID.randomUUID() : before.id();
        Supplier<ProtocolTarget> form =
                () ->
                        new ProtocolTarget(
                                id,
                                name.getText().strip(),
                                alias.getText().strip(),
                                method.getValue(),
                                host.getText().strip(),
                                Integer.parseInt(port.getText()),
                                address.isDisabled() ? null : address.getText(),
                                profile.isDisabled() || profile.getText().isBlank()
                                        ? null
                                        : UUID.fromString(profile.getText().strip()),
                                recipient.isDisabled() ? null : recipient.getText().strip(),
                                Integer.parseInt(seconds.getText()),
                                Integer.parseInt(warn.getText()));
        Runnable validate =
                () -> {
                    var selected = method.getValue();
                    profile.setDisable(!selected.authenticated());
                    recipient.setDisable(selected != ProtocolTarget.Method.MX_DELIVERY);
                    address.setDisable(
                            selected.authenticated()
                                    || selected == ProtocolTarget.Method.HTTPS_LIVE
                                    || selected == ProtocolTarget.Method.HTTPS_READY);
                    try {
                        form.get();
                        validation.setText("");
                        dialog.getDialogPane().lookupButton(save).setDisable(false);
                    } catch (RuntimeException invalid) {
                        validation.setText(messages.text("probe.invalid"));
                        dialog.getDialogPane().lookupButton(save).setDisable(true);
                    }
                };
        fields.stream()
                .filter(TextField.class::isInstance)
                .map(TextField.class::cast)
                .forEach(
                        field ->
                                field.textProperty()
                                        .addListener((obs, prev, next) -> validate.run()));
        method.valueProperty().addListener((obs, prev, next) -> validate.run());
        validate.run();
        dialog.getDialogPane().setContent(grid);
        dialog.setResultConverter(type -> type == save ? form.get() : null);
        return dialog.showAndWait();
    }
}
