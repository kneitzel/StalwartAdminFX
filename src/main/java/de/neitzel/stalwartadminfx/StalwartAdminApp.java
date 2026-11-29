package de.neitzel.stalwartadminfx;

import de.neitzel.core.config.ApplicationDirectories;
import javafx.application.Application;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.Locale;

/** JavaFX application owning the local workspace and its main window. */
public final class StalwartAdminApp extends Application {
    /** Workspace state loaded during launcher initialization and passed to the main window. */
    private WorkspaceFiles files;

    /** Creates the application instance for the JavaFX launcher. */
    public StalwartAdminApp() { }

    /** Reads the local workspace on the launcher thread before controls are built. */
    @Override public void init() {
        String selected = getParameters().getNamed().get("store");
        Path directory = selected == null ? ApplicationDirectories.configurationDirectory("StalwartAdminFX")
                : Path.of(selected);
        files = new WorkspaceFiles(directory);
    }

    /**
     * Restores the workspace and displays its main window on the FX thread.
     * @param stage the application's main window
     * @throws java.io.IOException if the bundled layout cannot be opened
     */
    @Override public void start(Stage stage) throws java.io.IOException {
        new Workspace(stage, files, Locale.getDefault(Locale.Category.DISPLAY));
        stage.show();
    }
}
