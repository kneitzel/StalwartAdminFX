package de.neitzel.stalwartadminfx;

import lombok.Getter;
import lombok.Setter;

/**
 * JavaBean backing the NeitzelLib MVVM filter and status bindings of a read-only queue dockable.
 */
@Getter
@Setter
public final class QueueDocument {
    /**
     * Recipient substring awaiting the next explicit search.
     *
     * @return recipient filter applied on Search or Enter
     * @param filter replacement recipient substring for the next query
     */
    private String filter = "";

    /**
     * Localized progress, permission or completion message for this queue view.
     *
     * @return localized queue operation status
     * @param status translated queue progress or outcome
     */
    private String status = "";

    /** Creates the empty state of one queue view. */
    public QueueDocument() {}
}
