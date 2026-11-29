package de.neitzel.stalwartadminfx;

import lombok.Getter;
import lombok.Setter;

/** NeitzelLib MVVM state for the passive telemetry dockable. */
@Getter
@Setter
public final class TelemetryDocument {
    /**
     * Localized observation-source status shown in the telemetry view.
     *
     * @return localized telemetry source status
     * @param status translated telemetry progress or outcome
     */
    private String status = "";

    /** Creates an empty telemetry view model. */
    public TelemetryDocument() {}
}
