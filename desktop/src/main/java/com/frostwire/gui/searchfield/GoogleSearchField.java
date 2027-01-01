/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.gui.searchfield;

import com.frostwire.gui.theme.PlatformFonts;
import com.frostwire.gui.theme.ThemeMediator;
import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.OSUtils;
import com.frostwire.util.http.HttpClient;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.limegroup.gnutella.MediaType;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.GUIUtils;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.actions.FileMenuActions;
import com.limegroup.gnutella.gui.search.SearchInformation;
import com.limegroup.gnutella.gui.search.SearchMediator;
import com.limegroup.gnutella.gui.util.DesktopParallelExecutor;
import com.limegroup.gnutella.settings.ApplicationSettings;
import com.limegroup.gnutella.settings.SearchSettings;
import com.limegroup.gnutella.util.URLDecoder;
import java.awt.*;
import java.awt.event.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import org.limewire.util.StringUtils;

/**
 * The search box of the Search tab. It is a {@link SearchField} whose autocomplete popup is fed by
 * Google's (YouTube client) suggestion service instead of a local dictionary, and whose action runs
 * a FrostWire search: a pasted magnet or torrent URL is opened as a download, anything else starts
 * a keyword search. Suggestions are fetched on a daemon thread and shown back on the EDT; the
 * component itself must be used from the EDT.
 *
 * @author gubatron
 * @author aldenml
 */
public class GoogleSearchField extends SearchField {
  private static final String SUGGESTIONS_URL = buildSuggestionsUrl();
  private static final int HTTP_QUERY_TIMEOUT = 1000;
  private SuggestionsThread suggestionsThread;

  /** Localized prompt text shown in an empty search box, {@code "Search or enter target URL"}. */
  public static final String CLOUD_SEARCH_FIELD_HINT_TEXT = I18n.tr("Search or enter target URL");

  /**
   * Creates the field with an in-memory dictionary, the {@code "Hints by Google"} prompt, regular
   * search mode and dark text for readability, and wires it with {@link
   * #initCloudSearchField(GoogleSearchField)}. Call on the EDT.
   */
  public GoogleSearchField() {
    this.dict = createDefaultDictionary();
    setPrompt(I18n.tr("Hints by Google"));
    setSearchMode(SearchMode.REGULAR);
    // White in every theme: FlatDarkLaf's TextField.background is dark, under the dark ink below.
    setBackground(Color.WHITE);
    setDisabledTextColor(DISABLED_FOREGROUND);
    setForeground(INPUT_FOREGROUND);
    setCaretColor(INPUT_FOREGROUND);
    putClientProperty("promptForeground", PROMPT_FOREGROUND);
    initCloudSearchField(this);
  }

  private static String buildSuggestionsUrl() {
    String lang = ApplicationSettings.LANGUAGE.getValue();
    if (StringUtils.isNullOrEmpty(lang)) {
      lang = "en";
    }
    return "https://clients1.google.com/complete/search?client=youtube&q=%s&hl="
        + lang
        + "&gl=us&gs_rn=23&gs_ri=youtube&ds=yt&cp=2&gs_id=8&callback=google.sbox.p50";
  }

  /**
   * Requests suggestions for the current text. Cancels any suggestion request still in flight, and
   * if autocomplete is enabled starts a new background request whose result is shown in the popup
   * on the EDT. An empty field hides the popup instead.
   */
  public void autoCompleteInput() {
    String input = getText();
    if (input != null && input.length() > 0) {
      if (suggestionsThread != null) {
        suggestionsThread.cancel();
      }
      if (getAutoComplete()) {
        suggestionsThread = new SuggestionsThread(input, this);
        suggestionsThread.start();
      }
    } else {
      hidePopup();
    }
  }

  /**
   * The answer to the request for {@code typed}: shows the suggestions, or hides those of an
   * earlier text when there are none. Does nothing when the field has another text by now, or the
   * user left it.
   */
  void showSuggestions(String typed, List<String> suggestions) {
    if (!typed.equals(getText())) {
      return;
    }
    if (suggestions.isEmpty()) {
      hidePopup();
    } else if (isFocusOwner()) {
      showPopup(suggestions.iterator());
    }
  }

  private static String lastClipboardSearchQuery = null;

  /**
   * Forgets the last magnet or URL that was auto-searched from the clipboard when the field gained
   * focus, so the same clipboard content can trigger a search again.
   */
  public static void eraseLastClipboardSearchQuery() {
    lastClipboardSearchQuery = null;
  }

  /**
   * Wires {@code cloudSearchField} for use as the main search box: registers a {@link
   * SearchListener} as its action listener, sets the hint prompt, the platform search font, a small
   * left margin and a maximum height equal to its preferred height, clears the hint text on mouse
   * click, and adds the clipboard listener that automatically searches a copied {@code http} or
   * {@code magnet} link when the field gains focus (if the {@code AUTO_SEARCH_CLIPBOARD_URL}
   * setting is on). Call on the EDT.
   */
  public static void initCloudSearchField(GoogleSearchField cloudSearchField) {
    cloudSearchField.addActionListener(new GoogleSearchField.SearchListener(cloudSearchField));
    cloudSearchField.setPrompt(CLOUD_SEARCH_FIELD_HINT_TEXT);
    cloudSearchField.setFont(PlatformFonts.searchField(cloudSearchField.getFont()));
    cloudSearchField.setMargin(new Insets(0, 2, 0, 0));
    cloudSearchField.setMaximumSize(
        new Dimension(Integer.MAX_VALUE, cloudSearchField.getPreferredSize().height));
    cloudSearchField.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            if (cloudSearchField.getText().equals(CLOUD_SEARCH_FIELD_HINT_TEXT)) {
              cloudSearchField.setText("");
            }
          }
        });
    cloudSearchField.addFocusListener(
        new ClipboardSearchFocusListener(
            cloudSearchField,
            () -> SearchSettings.AUTO_SEARCH_CLIPBOARD_URL.getValue(),
            () ->
                GUIUtils.extractStringContentFromClipboard(
                    Toolkit.getDefaultToolkit().getSystemClipboard()),
            s -> {
              if (lastClipboardSearchQuery != null && lastClipboardSearchQuery.equals(s)) {
                return;
              }
              if (s.startsWith("http") || s.startsWith("magnet")) {
                cloudSearchField.setText(s);
                lastClipboardSearchQuery = s;
                cloudSearchField.getActionListeners()[0].actionPerformed(null);
                cloudSearchField.setText("");
              }
            },
            DesktopParallelExecutor::execute));
  }

  /**
   * Returns the suggestions popup panel, a scroll pane around an {@code AutoCompleteList}, creating
   * it on the first call and reusing it afterwards.
   */
  protected JComponent getPopupComponent() {
    if (entryPanel != null) return entryPanel;
    entryPanel = new JPanel(new GridBagLayout());
    entryPanel.setBorder(createPopupBorder());
    entryPanel.setBackground(UIManager.getColor("List.background"));
    GridBagConstraints c = new GridBagConstraints();
    c.fill = GridBagConstraints.BOTH;
    c.gridwidth = GridBagConstraints.REMAINDER;
    entryList = new AutoCompleteList();
    JScrollPane entryScrollPane = new JScrollPane(entryList);
    entryScrollPane.setBorder(BorderFactory.createEmptyBorder());
    entryScrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
    entryScrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    entryPanel.add(entryScrollPane, c);
    Font origFont = getFont();
    Font newFont = origFont;
    if (OSUtils.isWindows()) {
      newFont = ThemeMediator.DIALOG_FONT.deriveFont(origFont.getSize2D());
    }
    entryList.setFont(newFont);
    return entryPanel;
  }

  private static final class SuggestionsThread extends Thread {
    private final String constraint;
    private final GoogleSearchField input;
    private volatile boolean cancelled;

    SuggestionsThread(String constraint, GoogleSearchField input) {
      this.constraint = constraint;
      this.input = input;
      this.setName("SuggestionsThread: " + constraint);
      this.setDaemon(true);
    }

    boolean isCancelled() {
      return cancelled;
    }

    void cancel() {
      cancelled = true;
    }

    public void run() {
      List<String> suggestions = fetch();
      if (!isCancelled()) {
        GUIMediator.safeInvokeLater(() -> input.showSuggestions(constraint, suggestions));
      }
    }

    /** What the service suggests, empty when it does not answer. */
    private List<String> fetch() {
      try {
        String url =
            String.format(SUGGESTIONS_URL, URLEncoder.encode(constraint, StandardCharsets.UTF_8));
        HttpClient httpClient = HttpClientFactory.getInstance(HttpClientFactory.HttpContext.MISC);
        String js = httpClient.get(url, HTTP_QUERY_TIMEOUT);
        JsonArray answer = JsonParser.parseString(stripJs(js)).getAsJsonArray();
        return readSuggestions(answer.get(1).getAsJsonArray());
      } catch (Throwable e) {
        return List.of();
      }
    }

    private List<String> readSuggestions(JsonArray array) {
      List<String> suggestions = new ArrayList<>(array.size());
      if (!StringUtils.isNullOrEmpty(constraint, true)) {
        for (int i = 0; i < array.size(); i++) {
          try {
            // Plain text: the popup renderer bolds the typed part without the HTML engine.
            suggestions.add(array.get(i).getAsJsonArray().get(0).getAsString());
          } catch (Throwable e) {
            // e.printStackTrace();
          }
        }
      }
      return suggestions;
    }

    private String stripJs(String js) {
      js = js.replace("google.sbox.p50 && google.sbox.p50(", "");
      js = js.replace("}])", "}]");
      return js;
    }
  }

  /**
   * Action listener of the search box: switches to the Search tab and either opens a typed magnet
   * or torrent URL as a download or starts a keyword search with the typed text. On a successful
   * keyword search the text is added to the field's dictionary and the field is cleared.
   */
  public static class SearchListener implements ActionListener {
    private final GoogleSearchField cloudSearchField;

    /** Creates a listener that reads its query from, and clears, {@code searchField}. */
    public SearchListener(GoogleSearchField searchField) {
      cloudSearchField = searchField;
    }

    /**
     * Runs the search for the field's current text, as described on the class. A FrostClick or
     * preview player link carrying a {@code detailsUrl} parameter is first reduced to that decoded
     * URL. Runs on the EDT; the event may be {@code null}, as when triggered from the clipboard
     * listener.
     */
    public void actionPerformed(ActionEvent e) {
      // Keep the query if there was one before switching to the search tab.
      String query = cloudSearchField.getText();
      String queryTitle = query;
      GUIMediator.instance().setWindow(GUIMediator.Tabs.SEARCH);
      // Start a download from the search box by entering a URL.
      if (FileMenuActions.openMagnetOrTorrent(query)) {
        cloudSearchField.setText("");
        cloudSearchField.hidePopup();
        return;
      }
      if (query.contains("www.frostclick.com/cloudplayer/?type=yt")
          || query.contains("frostwire-preview.com/?type=yt")) {
        try {
          query = query.split("detailsUrl=")[1];
          query = URLDecoder.decode(query);
        } catch (Exception e1) {
          e1.printStackTrace();
        }
      }

      final SearchInformation info =
          SearchInformation.createTitledKeywordSearch(
              query, null, MediaType.getTorrentMediaType(), queryTitle);
      // If the search worked, store & clear it.
      if (SearchMediator.instance().triggerSearch(info) != 0) {
        if (info.isKeywordSearch()) {
          cloudSearchField.addToDictionary();
          // Clear the existing search.
          cloudSearchField.setText("");
          cloudSearchField.hidePopup();
        }
      }
    }
  }
}
