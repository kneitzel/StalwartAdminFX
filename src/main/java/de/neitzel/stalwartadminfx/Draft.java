package de.neitzel.stalwartadminfx;

/** JavaBean for the editable text of one local note, used by the managed FXML binding. */
public final class Draft {
    private String text;

    /**
     * Opens a note with the most recently saved text.
     * @param text initial text, possibly empty
     */
    Draft(String text) { this.text = text; }

    /**
     * Returns the current note text.
     * @return current text from the editor
     */
    public String getText() { return text; }

    /**
     * Updates the in-memory draft through the editor binding.
     * @param value replacement text
     */
    public void setText(String value) { text = value; }
}
