/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.searchfield;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** Answers of the suggestion service come late and in any order. */
class GoogleSearchFieldSuggestionsTest {
  private final List<String> shown = new ArrayList<>();

  @Test
  void suggestionsForTheTextInTheFieldAreShown() throws Exception {
    onField(
        field -> {
          field.setText("ubuntu");
          field.showSuggestions("ubuntu", List.of("ubuntu iso"));
          assertEquals(List.of("ubuntu iso"), shown);
        });
  }

  @Test
  void theAnswerToAnEarlierTextIsNotShown() throws Exception {
    onField(
        field -> {
          field.setText("ubuntu");
          field.showSuggestions("ubu", List.of("uber"));
          field.setText("");
          field.showSuggestions("ubuntu", List.of("ubuntu iso"));
          assertEquals(List.of(), shown);
        });
  }

  @Test
  void suggestionsOfAnEarlierTextCloseWhenThereAreNoneForThisOne() throws Exception {
    onField(
        field -> {
          field.setText("ubu");
          field.showSuggestions("ubu", List.of("ubuntu"));
          field.setText("ubuxyz");
          field.showSuggestions("ubuxyz", List.of());
          assertEquals(List.of(), shown);
        });
  }

  @Test
  void nothingOpensOverAFieldTheUserLeft() throws Exception {
    onField(
        field -> {
          field.setText("ubuntu");
          field.focused = false;
          field.showSuggestions("ubuntu", List.of("ubuntu iso"));
          assertEquals(List.of(), shown);
        });
  }

  private void onField(Consumer<Field> test) throws Exception {
    SwingUtilities.invokeAndWait(() -> test.accept(new Field(shown)));
  }

  /** A field that asks no service and keeps what its popup shows. */
  private static final class Field extends GoogleSearchField {
    private static final long serialVersionUID = 1L;
    private final transient List<String> shown;
    private boolean focused = true;

    Field(List<String> shown) {
      this.shown = shown;
    }

    @Override
    boolean getAutoComplete() {
      return false;
    }

    @Override
    public boolean isFocusOwner() {
      return focused;
    }

    @Override
    void showPopup(Iterator<String> suggestions) {
      suggestions.forEachRemaining(shown::add);
    }

    @Override
    public void hidePopup() {
      if (shown != null) { // not while the super class is built
        shown.clear();
      }
    }
  }
}
