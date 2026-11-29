package de.neitzel.stalwartadminfx;

/** NeitzelLib MVVM state for the passive telemetry dockable. */
public final class TelemetryDocument {
    private String status = "";

    /** Creates an empty telemetry view model. */
    public TelemetryDocument() {}

    /**
     * Returns the localized source outcome.
     *
     * @return current source status
     */
    public String getStatus() {
        return status;
    }

    /**
     * Updates the visible source outcome.
     *
     * @param status localized source status
     */
    public void setStatus(String status) {
        this.status = status;
    }
}
