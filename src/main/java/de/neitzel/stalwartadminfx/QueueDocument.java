package de.neitzel.stalwartadminfx;

/**
 * JavaBean backing the NeitzelLib MVVM filter and status bindings of a read-only queue dockable.
 */
public final class QueueDocument {
    private String filter = "";
    private String status = "";

    /** Creates the empty state of one queue view. */
    public QueueDocument() {}

    /**
     * Returns the operator's recipient filter.
     *
     * @return current input, applied on Search or Enter
     */
    public String getFilter() {
        return filter;
    }

    /**
     * Updates the input awaiting the next search.
     *
     * @param filter recipient address substring for the server-side filter
     */
    public void setFilter(String filter) {
        this.filter = filter;
    }

    /**
     * Returns the localized state of the current read.
     *
     * @return current status text
     */
    public String getStatus() {
        return status;
    }

    /**
     * Records a translated load, permission or completion message.
     *
     * @param status current message shown in this view
     */
    public void setStatus(String status) {
        this.status = status;
    }
}
