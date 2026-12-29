/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Marcelina Knitter (@marcelinkaaa)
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

package com.frostwire.android.gui.adapters;

import static com.frostwire.android.util.SystemUtils.ensureBackgroundThreadOrCrash;
import static com.frostwire.android.util.SystemUtils.ensureUIThreadOrCrash;
import static com.frostwire.android.util.SystemUtils.postToHandler;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.graphics.Paint;
import android.net.Uri;
import android.view.View;
import android.view.View.OnClickListener;
import android.widget.ImageView;
import android.widget.TextView;
import com.frostwire.android.BuildConfig;
import com.frostwire.android.R;
import com.frostwire.android.core.Constants;
import com.frostwire.android.core.MediaType;
import com.frostwire.android.gui.SearchMediator;
import com.frostwire.android.gui.activities.PreviewPlayerActivity;
import com.frostwire.android.gui.adapters.menu.BrowseSharedTorrentsMenuAction;
import com.frostwire.android.gui.services.Engine;
import com.frostwire.android.gui.util.SearchResultUtils;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.AbstractListAdapter;
import com.frostwire.android.gui.views.ClickAdapter;
import com.frostwire.android.gui.views.MediaPlaybackOverlayPainter;
import com.frostwire.android.gui.views.MediaPlaybackStatusOverlayView;
import com.frostwire.android.gui.views.MenuAction;
import com.frostwire.android.gui.views.MenuAdapter;
import com.frostwire.android.util.FWImageLoader;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.licenses.Licenses;
import com.frostwire.search.FileSearchResult;
import com.frostwire.search.LibTorrentMagnetDownloader;
import com.frostwire.search.PerformersHelper;
import com.frostwire.search.SearchResult;
import com.frostwire.search.StreamableSearchResult;
import com.frostwire.search.soundcloud.SoundcloudSearchResult;
import com.frostwire.search.torrent.TorrentSearchResult;
import com.frostwire.util.Logger;
import com.frostwire.util.Ref;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.apache.commons.io.FilenameUtils;

/**
 * Base adapter for the list of search results. Keeps the full list of results, filters them by file
 * type (audio, video, ...) on the search performer handler thread into a {@link
 * FilteredSearchResults} snapshot, and shows the filtered result on the main thread. Rows show the
 * title, size, source and, for torrents, seeds and age; audio and YouTube rows get a preview play
 * overlay, and Distributed results whose holder shares its catalog get a long-press "browse shared
 * torrents" menu. Subclasses decide what a click on a result does.
 *
 * @author gubatron
 * @author aldenml
 */
public abstract class SearchResultListAdapter extends AbstractListAdapter<SearchResult> {
  private static final int NO_FILE_TYPE = -1;
  private final OnLinkClickListener linkListener;
  private final PreviewClickListener previewClickListener;
  private final FWImageLoader thumbLoader;
  private volatile int fileType;
  private final AtomicInteger fileTypeGeneration = new AtomicInteger();
  private volatile FilteredSearchResults filteredSearchResults;

  /**
   * Scores of the results for {@link #sortKeysQuery}, by identity. Guarded by {@code listLock};
   * replaced, never emptied, so a sort can tell that the list was cleared while it scored.
   */
  private Map<SearchResult, SortKey> sortKeys = new IdentityHashMap<>();

  private String sortKeysQuery;

  /**
   * Creates the adapter with no file type selected.
   *
   * @param context context used to inflate rows and load thumbnails
   */
  protected SearchResultListAdapter(Context context) {
    super(context, R.layout.view_bittorrent_search_result_list_item);
    this.linkListener = new OnLinkClickListener();
    this.previewClickListener = new PreviewClickListener(context, this);
    this.fileType = NO_FILE_TYPE;
    this.thumbLoader = FWImageLoader.getInstance(context);
  }

  /**
   * Returns the file type currently selected, one of the {@code Constants.FILE_TYPE_*} ids, or -1
   * before {@code setFileType} was first called.
   */
  public int getFileType() {
    return fileType;
  }

  /**
   * Changes the fileType, extracts all the file search results, then filters them by type and
   * updates (FilteredSearchResults) filteredSearchResults (see getFilteredSearchResults()) on the
   * search performer thread. Then, on the main thread, it replaces the visible list with the
   * results and passes them to the callback, unless a later call has superseded this one.
   */
  public void setFileType(
      final int fileType,
      boolean appendToPreviouslyFilteredResults,
      Consumer<FilteredSearchResults> callback) {
    this.fileType = fileType;
    final int generation = fileTypeGeneration.incrementAndGet();
    postToHandler(
        SystemUtils.HandlerThreadName.SEARCH_PERFORMER,
        () -> {
          // Extract all FileSearchResult from full list
          List<FileSearchResult> fileSearchResults;
          synchronized (listLock) {
            fileSearchResults = extractFileSearchResults(getFullList());
          }
          // Filter the entire list by file type into a new object: the main thread may still be
          // reading the previous one, so it is never cleared or appended to in place.
          FilteredSearchResults previous = filteredSearchResults;
          FilteredSearchResults filtered =
              appendToPreviouslyFilteredResults && previous != null
                  ? appendFilteredSearchResults(
                      previous.copyFiltered(), fileSearchResults, fileType)
                  : newFilteredSearchResults(fileSearchResults, fileType);
          filteredSearchResults = filtered;
          // Views (the list, file type tabs, search view) change only on the main thread: off it
          // they race measure() and crash with "did not set the measured dimension"
          // (frostwire/frostwire#1384). One FIFO task per call, and a superseded call does
          // nothing, so the list always ends up showing the latest file type.
          SystemUtils.postToUIThread(
              () -> {
                if (generation != fileTypeGeneration.get()) {
                  return;
                }
                updateVisualListWithAllMediaTypeFilteredSearchResults(
                    filtered.mediaTypeFiltered, true);
                if (callback != null) {
                  callback.accept(filtered);
                }
              });
        });
  }

  /**
   * Selects a file type with a callback only; the filter starts from scratch (nothing from the
   * previous filtering is reused). See the three-argument overload.
   *
   * @param fileType one of the {@code Constants.FILE_TYPE_*} ids
   * @param callback called on the main thread with the new filter snapshot once the visible list
   *     was replaced; may be null; not called if a later {@code setFileType} or {@code clear}
   *     superseded this call
   */
  public void setFileType(final int fileType, Consumer<FilteredSearchResults> callback) {
    setFileType(fileType, false, callback);
  }

  /**
   * Also drops the filter updates still queued for the main thread, so they can't refill it, and
   * the scores of the results.
   */
  @Override
  public void clear() {
    fileTypeGeneration.incrementAndGet();
    synchronized (listLock) {
      sortKeys = new IdentityHashMap<>();
      fullList.clear(); // in the same step, so a sort never scores the old results again
    }
    super.clear();
  }

  /**
   * Returns the latest filter snapshot built by {@code setFileType}, or null if none was built yet.
   * The field is volatile and a snapshot is never modified after it is published.
   */
  public FilteredSearchResults getFilteredSearchResults() {
    return filteredSearchResults;
  }

  /**
   * Adds results to the full (unfiltered) list in a thread-safe way, a distributed peer's copy of a
   * torrent replacing a search engine's (see {@link SearchResultMerger}). It does not refresh what
   * is displayed; call {@code setFileType} to filter and show them.
   *
   * @param allNewResults results to add
   */
  public void addResults(List<? extends SearchResult> allNewResults) {
    synchronized (listLock) {
      SearchResultMerger.merge(fullList, allNewResults);
    }
  }

  /**
   * Same as {@link #addResults}, unless {@code wanted} is false. It is asked while no {@code clear}
   * can run, so results of a search that stops being wanted before a {@code clear} never end up in
   * the cleared list.
   *
   * @param wanted whether the search the results are from is still the current one
   * @param allNewResults results to add
   * @return whether they were added
   */
  public boolean addResultsIf(BooleanSupplier wanted, List<? extends SearchResult> allNewResults) {
    synchronized (listLock) {
      if (!wanted.getAsBoolean()) {
        return false;
      }
      addResults(allNewResults);
      return true;
    }
  }

  @Override
  protected void populateView(View view, SearchResult sr) {
    if (sr instanceof FileSearchResult) {
      populateFilePart(view, (FileSearchResult) sr);
    }
    if (sr instanceof TorrentSearchResult) {
      populateTorrentPart(view, (TorrentSearchResult) sr);
    }
    maybeMarkTitleOpened(view, sr);
    populateThumbnail(view, sr);
  }

  private void maybeMarkTitleOpened(View view, SearchResult sr) {
    int clickedColor =
        getContext()
            .getResources()
            .getColor(R.color.my_files_listview_item_inactive_foreground, null);
    int unclickedColor = getContext().getResources().getColor(R.color.app_text_primary, null);
    TextView title = findView(view, R.id.view_bittorrent_search_result_list_item_title);
    title.setTextColor(SearchMediator.instance().hasBeenOpened(sr) ? clickedColor : unclickedColor);
  }

  @SuppressLint("SetTextI18n")
  private void populateFilePart(View view, FileSearchResult sr) {
    ImageView fileTypeIcon =
        findView(view, R.id.view_bittorrent_search_result_list_item_filetype_icon);
    fileTypeIcon.setImageResource(getFileTypeIconId());
    TextView adIndicator =
        findView(view, R.id.view_bittorrent_search_result_list_item_ad_indicator);
    adIndicator.setVisibility(View.GONE);
    TextView title = findView(view, R.id.view_bittorrent_search_result_list_item_title);
    title.setText(sr.getDisplayName());
    TextView fileSize = findView(view, R.id.view_bittorrent_search_result_list_item_file_size);
    if (sr.getSize() > 0) {
      fileSize.setText(UIUtils.getBytesInHuman(sr.getSize()));
    } else {
      fileSize.setText("...");
    }
    TextView extra = findView(view, R.id.view_bittorrent_search_result_list_item_text_extra);
    extra.setText(FilenameUtils.getExtension(sr.getFilename()));
    TextView seeds = findView(view, R.id.view_bittorrent_search_result_list_item_text_seeds);
    seeds.setText("");
    TextView age = findView(view, R.id.view_bittorrent_ssearch_result_list_item_text_age);
    age.setText("");
    String license = "";
    if (sr.getLicense() != null) {
      license = sr.getLicense().equals(Licenses.UNKNOWN) ? "" : " - " + sr.getLicense();
    }
    TextView sourceLink = findView(view, R.id.view_bittorrent_search_result_list_item_text_source);
    sourceLink.setText(sr.getSource() + license); // TODO: ask for design
    boolean hasDetailsUrl = sr.getDetailsUrl() != null && !sr.getDetailsUrl().isEmpty();
    if (hasDetailsUrl) {
      sourceLink.setTag(sr.getDetailsUrl());
    } else {
      sourceLink.setTag(null);
    }
    sourceLink.setClickable(hasDetailsUrl);
    int underlineFlag = hasDetailsUrl ? Paint.UNDERLINE_TEXT_FLAG : 0;
    sourceLink.setPaintFlags(sourceLink.getPaintFlags() | underlineFlag);
    sourceLink.setOnClickListener(linkListener);
  }

  private void populateThumbnail(View view, SearchResult sr) {
    ImageView fileTypeIcon =
        findView(view, R.id.view_bittorrent_search_result_list_item_filetype_icon);
    if (sr.getThumbnailUrl() != null) {
      thumbLoader.load(Uri.parse(sr.getThumbnailUrl()), fileTypeIcon, 96, 96, getFileTypeIconId());
    } else {
      FWImageLoader.cancel(fileTypeIcon); // the thumbnail of the result this row showed before
    }
    MediaPlaybackStatusOverlayView overlayView =
        findView(
            view,
            R.id.view_bittorrent_search_result_list_item_filetype_icon_media_playback_overlay_view);
    fileTypeIcon.setOnClickListener(previewClickListener);
    if (isAudio(sr) || isTelluridePartialSearchResult(sr)) {
      fileTypeIcon.setTag(sr);
      overlayView.setTag(sr);
      overlayView.setVisibility(View.VISIBLE);
      overlayView.setPlaybackState(MediaPlaybackOverlayPainter.MediaPlaybackState.PREVIEW);
      overlayView.setOnClickListener(previewClickListener);
    } else {
      fileTypeIcon.setTag(null);
      overlayView.setTag(null);
      overlayView.setVisibility(View.GONE);
      overlayView.setPlaybackState(MediaPlaybackOverlayPainter.MediaPlaybackState.NONE);
    }
  }

  private void populateTorrentPart(View view, TorrentSearchResult sr) {
    TextView seeds = findView(view, R.id.view_bittorrent_search_result_list_item_text_seeds);
    if (sr.getSeeds() > 0) {
      seeds.setText(
          getContext()
              .getResources()
              .getQuantityString(R.plurals.count_seeds_source, sr.getSeeds(), sr.getSeeds()));
    } else {
      seeds.setText("");
    }
    TextView age = findView(view, R.id.view_bittorrent_ssearch_result_list_item_text_age);
    age.setText(
        SearchResultListAdapter.formatElapsedTime(view.getResources(), sr.getCreationTime()));
  }

  /**
   * Human friendly time elapsed, in minutes, hours, days, months and years. If we ever need this
   * elsewhere move it to a new common/.../DateUtils.java file For now it's overkill.
   */
  private static String formatElapsedTime(Resources res, long creationTimeInMs) {
    long secondsElapsed = (System.currentTimeMillis() - creationTimeInMs) / 1000;
    if (secondsElapsed <= 1) {
      return res.getString(R.string.one_second);
    }
    if (secondsElapsed < 60) {
      return res.getString(R.string.n_seconds, String.valueOf(secondsElapsed));
    }
    int minutesElapsed = (int) (secondsElapsed / 60);
    if (minutesElapsed <= 1) {
      return res.getString(R.string.one_minute);
    }
    if (minutesElapsed < 60) {
      return res.getString(R.string.n_minutes, String.valueOf(minutesElapsed));
    }
    int hoursElapsed = minutesElapsed / 60;
    if (hoursElapsed <= 1) {
      return res.getString(R.string.one_hour);
    }
    if (hoursElapsed < 24) {
      return res.getString(R.string.n_hours, String.valueOf(hoursElapsed));
    }
    int daysElapsed = hoursElapsed / 24;
    if (daysElapsed <= 1) {
      return res.getString(R.string.one_day);
    }
    if (daysElapsed < 30) {
      return res.getString(R.string.n_days, String.valueOf(daysElapsed));
    }
    int monthsElapsed = daysElapsed / 30;
    if (monthsElapsed <= 1) {
      return res.getString(R.string.one_month);
    }
    if (monthsElapsed < 12) {
      return res.getString(R.string.n_months, String.valueOf(monthsElapsed));
    }
    int yearsElapsed = monthsElapsed / 12;
    if (yearsElapsed <= 1) {
      return res.getString(R.string.one_year);
    }
    if (yearsElapsed > 20) {
      return "";
    }
    return res.getString(R.string.n_years, String.valueOf(yearsElapsed));
  }

  @Override
  protected void onItemClicked(View v) {
    SearchResult sr = (SearchResult) v.getTag();
    searchResultClicked(sr);
  }

  /**
   * Long-press menu, offered only for Distributed results whose holder shares its catalog (magnet
   * flag {@code x.hc=1} and an {@code x.hp} holder address). Every other row returns null, so
   * long-press remains a no-op for them.
   */
  @Override
  protected MenuAdapter getMenuAdapter(View view) {
    if (view == null || !(view.getTag() instanceof SearchResult)) {
      return null;
    }
    SearchResult sr = (SearchResult) view.getTag();
    String magnet = sr.getDetailsUrl();
    if (!LibTorrentMagnetDownloader.hasPublicCatalogFlag(magnet)) {
      return null;
    }
    byte[] holderPub = LibTorrentMagnetDownloader.parseHolderPub(magnet);
    if (holderPub == null) {
      return null;
    }
    List<MenuAction> items = new ArrayList<>(1);
    items.add(new BrowseSharedTorrentsMenuAction(getContext(), holderPub));
    return new MenuAdapter(getContext(), sr.getDisplayName(), items);
  }

  /**
   * Called when a result row is clicked, on the main thread.
   *
   * @param sr the result that was clicked, taken from the row's tag
   */
  protected abstract void searchResultClicked(SearchResult sr);

  /**
   * Puts file results into the visible list and notifies the list view. Must be called on the main
   * thread (it crashes otherwise).
   *
   * @param mediaTypeFiltered the results to show
   * @param clearBeforeAdding true to replace the visible list, false to append to it
   */
  public void updateVisualListWithAllMediaTypeFilteredSearchResults(
      List<FileSearchResult> mediaTypeFiltered, boolean clearBeforeAdding) {
    ensureUIThreadOrCrash("SearchResultListAdapter::updateVisualListWithFilteredSearchResults");
    try {
      synchronized (listLock) {
        if (clearBeforeAdding) {
          this.visualList.clear();
        }
        this.visualList.addAll(mediaTypeFiltered);
      }
      safeNotifyDataSetChanged();
    } catch (Throwable t) {
      t.printStackTrace();
    }
  }

  /**
   * Filters results by file type from scratch. Must not be called on the main thread (it crashes
   * otherwise).
   *
   * @param allFileSearchResults the results to classify by the media type of their file extension
   * @param fileType one of the {@code Constants.FILE_TYPE_*} ids; results of this type go in {@code
   *     mediaTypeFiltered}
   * @return a new snapshot with per-type counts and the matching results
   */
  public FilteredSearchResults newFilteredSearchResults(
      List<FileSearchResult> allFileSearchResults, int fileType) {
    ensureBackgroundThreadOrCrash("SearchResultListAdapter::newFilteredResults(results, fileType)");
    FilteredSearchResults fsr = new FilteredSearchResults();
    return appendFilteredSearchResults(fsr, allFileSearchResults, fileType);
  }

  /**
   * Classifies results by the media type of their file extension and adds them to a snapshot: every
   * result with a known media type increments its type's total, and those of {@code fileType} are
   * also added to {@code mediaTypeFiltered} and the filtered counts. Results with unknown
   * extensions are skipped. Must not be called on the main thread (it crashes otherwise).
   *
   * @param fsr the snapshot to update in place
   * @param allFileSearchResults the results to classify
   * @param fileType one of the {@code Constants.FILE_TYPE_*} ids selecting which results pass the
   *     filter
   * @return {@code fsr}
   */
  public FilteredSearchResults appendFilteredSearchResults(
      FilteredSearchResults fsr, List<FileSearchResult> allFileSearchResults, int fileType) {
    ensureBackgroundThreadOrCrash(
        "SearchResultListAdapter::appendFilteredSearchResults(results, fileType)");
    allFileSearchResults.forEach(
        fileSearchResult -> {
          String fileExtension = FilenameUtils.getExtension(fileSearchResult.getFilename());
          MediaType mediaTypeForExtension = MediaType.getMediaTypeForExtension(fileExtension);
          if (mediaTypeForExtension == null || mediaTypeForExtension == MediaType.TYPE_UNKNOWN) {
            return;
          }
          if (fileType == mediaTypeForExtension.getId()) {
            fsr.increment(mediaTypeForExtension, true);
            fsr.mediaTypeFiltered.add(fileSearchResult);
            return;
          }
          fsr.increment(mediaTypeForExtension, false);
        });
    return fsr;
  }

  /**
   * From all search results, returns a list with only those that are FileSearchResult (so we can do
   * .getFilename())
   */
  @SuppressWarnings("unchecked")
  public static List<FileSearchResult> extractFileSearchResults(
      List<? extends SearchResult> allSearchResults) {
    return (List<FileSearchResult>)
        allSearchResults.stream()
            .filter(r -> r instanceof FileSearchResult)
            .collect(Collectors.toList());
  }

  private static boolean isAudio(SearchResult sr) {
    return sr instanceof SoundcloudSearchResult;
  }

  private static boolean isTelluridePartialSearchResult(SearchResult sr) {
    // YouTube results are "Telluride Preliminary Search Results" that need format/quality selection
    return SearchResultUtils.isYouTubeSearchResult(sr);
  }

  private int getFileTypeIconId() {
    return switch (fileType) {
      case Constants.FILE_TYPE_APPLICATIONS -> R.drawable.list_item_application_icon;
      case Constants.FILE_TYPE_AUDIO -> R.drawable.list_item_audio_icon;
      case Constants.FILE_TYPE_DOCUMENTS -> R.drawable.list_item_document_icon;
      case Constants.FILE_TYPE_PICTURES -> R.drawable.list_item_picture_icon;
      case Constants.FILE_TYPE_VIDEOS -> R.drawable.list_item_video_icon;
      case Constants.FILE_TYPE_TORRENTS -> R.drawable.list_item_torrent_icon;
      default -> R.drawable.list_item_question_mark;
    };
  }

  /**
   * Reorders the full result list so the results that best match the query come first: more matched
   * keyword tokens first, ties broken by a smaller Levenshtein distance to the query. Runs on the
   * search performer handler thread, so a {@code setFileType} called right after it filters the
   * sorted list. Each result is scored once per query. It does nothing for a null or empty query.
   *
   * @param currentQuery the user's search query
   */
  public void sortByKeywordsRelevance(String currentQuery) {
    if (currentQuery == null || currentQuery.isEmpty()) {
      return;
    }
    postToHandler(
        SystemUtils.HandlerThreadName.SEARCH_PERFORMER, () -> scoreAndSortFullList(currentQuery));
  }

  private void scoreAndSortFullList(String query) {
    final Map<SearchResult, SortKey> keys;
    final List<SearchResult> unscored = new ArrayList<>();
    synchronized (listLock) {
      if (!query.equals(sortKeysQuery)) {
        sortKeysQuery = query;
        sortKeys = new IdentityHashMap<>();
      }
      keys = sortKeys;
      for (SearchResult r : fullList) {
        if (!keys.containsKey(r)) {
          unscored.add(r);
        }
      }
    }

    // Scoring is slow, so it stays outside the lock: the main thread takes it too.
    List<String> tokens = PerformersHelper.tokenizeSearchKeywords(query.toLowerCase());
    tokens.removeIf(PerformersHelper.stopwords::contains);
    List<SortKey> newKeys = new ArrayList<>(unscored.size());
    for (SearchResult r : unscored) {
      String normalized = PerformersHelper.searchResultAsNormalizedString(r).toLowerCase();
      newKeys.add(
          new SortKey(
              PerformersHelper.countMatchedTokens(normalized, tokens),
              PerformersHelper.levenshteinDistance(normalized, query)));
    }

    synchronized (listLock) {
      if (keys != sortKeys) {
        return; // cleared meanwhile: these results are gone
      }
      for (int i = 0; i < newKeys.size(); i++) {
        keys.put(unscored.get(i), newKeys.get(i));
      }
      // Sorts the list itself, not a copy: results may have been added or removed meanwhile. The
      // added ones go last until the sort of their own batch.
      fullList.sort(Comparator.comparing(r -> keys.getOrDefault(r, SortKey.UNSCORED)));
    }
  }

  /** How well a result matches the query. The best match sorts first. */
  private static final class SortKey implements Comparable<SortKey> {
    static final SortKey UNSCORED = new SortKey(-1, Integer.MAX_VALUE);

    private final int matchedTokens;
    private final int levenshteinDistance;

    SortKey(int matchedTokens, int levenshteinDistance) {
      this.matchedTokens = matchedTokens;
      this.levenshteinDistance = levenshteinDistance;
    }

    @Override
    public int compareTo(SortKey other) {
      if (matchedTokens != other.matchedTokens) {
        return Integer.compare(other.matchedTokens, matchedTokens);
      }
      return Integer.compare(levenshteinDistance, other.levenshteinDistance);
    }
  }

  private static class OnLinkClickListener implements OnClickListener {
    @Override
    public void onClick(View v) {
      if (!v.isClickable() || v.getTag() == null) {
        return;
      }
      Object tag = v.getTag();
      String url = null;

      if (tag instanceof String) {
        url = (String) tag;
      } else if (tag instanceof SearchResult) {
        SearchResult sr = (SearchResult) tag;
        url = sr.getDetailsUrl();
      }

      if (url != null && !url.isEmpty()) {
        UIUtils.openURL(v.getContext(), url);
      }
    }
  }

  /**
   * Snapshot of search results filtered by one file type, with how many results of every type were
   * seen and how many of them passed the filter.
   */
  public static class FilteredSearchResults {
    /** Results whose file type is the selected one, in the order they were classified. */
    public final List<FileSearchResult> mediaTypeFiltered = new ArrayList<>();

    // Maybe this comes back in a simpler form
    // public List<SearchResult> keywordFiltered;

    /** Number of results seen with an audio media type, whether or not they passed the filter. */
    public int numAudio;

    /** Number of results seen with a video media type, whether or not they passed the filter. */
    public int numVideo;

    /** Number of results seen with a picture media type, whether or not they passed the filter. */
    public int numPictures;

    /**
     * Number of results seen with an application media type, whether or not they passed the filter.
     */
    public int numApplications;

    /** Number of results seen with a document media type, whether or not they passed the filter. */
    public int numDocuments;

    /** Number of results seen with a torrent media type, whether or not they passed the filter. */
    public int numTorrents;

    /** Number of audio results that passed the filter (the selected file type is audio). */
    public int numFilteredAudio;

    /** Number of video results that passed the filter (the selected file type is video). */
    public int numFilteredVideo;

    /** Number of picture results that passed the filter (the selected file type is pictures). */
    public int numFilteredPictures;

    /**
     * Number of application results that passed the filter (the selected file type is
     * applications).
     */
    public int numFilteredApplications;

    /** Number of document results that passed the filter (the selected file type is documents). */
    public int numFilteredDocuments;

    /** Number of torrent results that passed the filter (the selected file type is torrents). */
    public int numFilteredTorrents;

    /**
     * A copy to append another file type to, so readers of this one never see it change. Only the
     * filtered list and counts are kept: appending counts every result's type again.
     */
    FilteredSearchResults copyFiltered() {
      FilteredSearchResults copy = new FilteredSearchResults();
      copy.mediaTypeFiltered.addAll(mediaTypeFiltered);
      copy.numFilteredAudio = numFilteredAudio;
      copy.numFilteredVideo = numFilteredVideo;
      copy.numFilteredPictures = numFilteredPictures;
      copy.numFilteredApplications = numFilteredApplications;
      copy.numFilteredDocuments = numFilteredDocuments;
      copy.numFilteredTorrents = numFilteredTorrents;
      return copy;
    }

    private void increment(MediaType mt, boolean passedFilter) {
      if (mt != null) {
        switch (mt.getId()) {
          case Constants.FILE_TYPE_AUDIO:
            numAudio++;
            numFilteredAudio += passedFilter ? 1 : 0;
            break;
          case Constants.FILE_TYPE_VIDEOS:
            numVideo++;
            numFilteredVideo += passedFilter ? 1 : 0;
            break;
          case Constants.FILE_TYPE_PICTURES:
            numPictures++;
            numFilteredPictures += passedFilter ? 1 : 0;
            break;
          case Constants.FILE_TYPE_APPLICATIONS:
            numApplications++;
            numFilteredApplications += passedFilter ? 1 : 0;
            break;
          case Constants.FILE_TYPE_DOCUMENTS:
            numDocuments++;
            numFilteredDocuments += passedFilter ? 1 : 0;
            break;
          case Constants.FILE_TYPE_TORRENTS:
            numTorrents++;
            numFilteredTorrents += passedFilter ? 1 : 0;
            break;
        }
      }
    }

    /** Empties {@code mediaTypeFiltered}; the counters are left untouched. */
    public void clear() {
      mediaTypeFiltered.clear();
    }
  }

  private static final class PreviewClickListener extends ClickAdapter<Context> {
    final WeakReference<SearchResultListAdapter> adapterRef;

    private static final Logger LOG = Logger.getLogger(PreviewClickListener.class);

    PreviewClickListener(Context ctx, SearchResultListAdapter adapter) {
      super(ctx);
      adapterRef = Ref.weak(adapter);
    }

    @Override
    public void onClick(Context ctx, View v) {
      if (v == null) {
        return;
      }
      Object tag = v.getTag();
      if (isTelluridePartialSearchResult((SearchResult) tag)) {
        UIUtils.openURL(ctx, ((SearchResult) tag).getDetailsUrl());
      } else if (tag instanceof StreamableSearchResult) {
        final StreamableSearchResult sr = (StreamableSearchResult) v.getTag();
        if (sr != null && ctx != null) {
          WeakReference<Context> ctxRef = Ref.weak(ctx);
          Engine.instance()
              .getThreadPool()
              .execute(
                  () -> {
                    if (!Ref.alive(ctxRef)) {
                      return;
                    }
                    Activity activity = (Activity) ctxRef.get();
                    final Intent i = new Intent(activity, PreviewPlayerActivity.class);
                    PreviewPlayerActivity.srRef = Ref.weak((FileSearchResult) sr);
                    i.putExtra("displayName", sr.getDisplayName());
                    i.putExtra("source", sr.getSource());
                    i.putExtra("thumbnailUrl", sr.getThumbnailUrl());
                    i.putExtra("streamUrl", sr.getStreamUrl());
                    i.putExtra("audio", isAudio(sr));
                    i.putExtra("hasVideo", false);

                    activity.runOnUiThread(
                        () -> {
                          if (!Ref.alive(ctxRef)) {
                            return;
                          }
                          try {
                            SearchMediator.instance()
                                .markOpened(sr, (Ref.alive(adapterRef)) ? adapterRef.get() : null);
                            ctxRef.get().startActivity(i);
                          } catch (Throwable t) {
                            if (BuildConfig.DEBUG) {
                              throw t;
                            }
                            LOG.error(
                                "SearchResultListAdapter::PreviewClickListener::onClick() "
                                    + t.getMessage(),
                                t);
                          }
                        });
                  });
        }
      }
    }
  }
}
