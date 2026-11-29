package de.neitzel.stalwartadminfx;

import de.neitzel.fx.i18n.Messages;

import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.stage.Window;

import java.net.URI;
import java.util.Optional;
import java.util.UUID;

/** Edits non-secret metadata independently of the selected session's authentication. */
final class ProfileEditor {

    /** Groups the modal server-profile editor entry points. */
    private ProfileEditor() {}

    /**
     * Shows a validated profile form owned by the workspace window.
     *
     * @param owner parent window
     * @param messages localized workbench bundle
     * @param previous existing settings, or null for a new profile
     * @return saved settings or empty after cancel
     */
    static Optional<ServerProfile> show(Window owner, Messages messages, ServerProfile previous) {
        var dialog = new Dialog<ServerProfile>();
        dialog.initOwner(owner);
        dialog.setTitle(messages.text(previous == null ? "profileAdd" : "profileEdit"));
        var save = new ButtonType(messages.text("save"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);
        var fields = new GridPane(8, 8);
        fields.setPadding(new Insets(12));
        var name = new TextField(previous == null ? "" : previous.name());
        var environment = new TextField(previous == null ? "" : previous.environment());
        var origin = new TextField(previous == null ? "" : previous.origin().toString());
        var method = new ComboBox<ServerProfile.Method>();
        method.getItems().setAll(ServerProfile.Method.values());
        method.setValue(previous == null ? ServerProfile.Method.OAUTH : previous.method());
        var client = new TextField(previous == null ? "" : previous.clientId());
        var monitoring = new TextField(previous == null || previous.monitoring() == null ? "" : previous.monitoring().toString());
        int row = 0;
        for (var control : new Control[] {name, environment, origin, method, client, monitoring}) {
            String key = new String[] {"name", "environment", "origin", "method", "client", "monitoring"}[row];
            var label = new Label(messages.text("profile." + key));
            label.setLabelFor(control);
            control.setId("profile-" + key);
            fields.addRow(row++, label, control);
        }
        client.disableProperty()
                .bind(method.valueProperty().isEqualTo(ServerProfile.Method.API_KEY));
        var validation = new Label();
        fields.add(validation, 0, row, 2, 1);
        dialog.getDialogPane().setContent(fields);
        var candidate = new java.util.concurrent.atomic.AtomicReference<ServerProfile>();
        UUID id = previous == null ? UUID.randomUUID() : previous.id();
        dialog.getDialogPane()
                .lookupButton(save)
                .addEventFilter(
                        javafx.event.ActionEvent.ACTION,
                        event -> {
                            try {
                                candidate.set(
                                        new ServerProfile(
                                                id,
                                                name.getText(),
                                                environment.getText(),
                                                URI.create(origin.getText().strip()),
                                                method.getValue(),
                                                client.getText(),monitoring.getText().isBlank()?null:URI.create(monitoring.getText().strip())));
                            } catch (IllegalArgumentException invalid) {
                                validation.setText(messages.text("profile.invalid"));
                                event.consume();
                            }
                        });
        dialog.setResultConverter(choice -> choice == save ? candidate.get() : null);
        return dialog.showAndWait();
    }
}
