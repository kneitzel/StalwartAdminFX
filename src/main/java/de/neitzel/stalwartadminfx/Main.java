package de.neitzel.stalwartadminfx;

import javafx.application.Application;

/** Classpath entry point for StalwartAdminFX. */
public final class Main {

    /** Provides the native launcher's static entry point. */
    private Main() { }

    /**
     * Starts the desktop application and waits until its windows close.
     * @param args JavaFX arguments, optionally including {@code --store=/path}
     */
    public static void main(String[] args) {
        Application.launch(StalwartAdminApp.class, args);
    }
}
