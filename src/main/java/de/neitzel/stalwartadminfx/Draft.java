package de.neitzel.stalwartadminfx;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;

/** JavaBean for the editable text of one local note, used by the managed FXML binding. */
@AllArgsConstructor(access = AccessLevel.PACKAGE)
@Getter
@Setter
public final class Draft {
    /**
     * Text held by the note editor. The managed FXML binding edits it in memory.
     *
     * @return current text held by the editor
     * @param text note text to display in the editor
     */
    private String text;
}
