/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml), Marcelina Knitter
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

package com.frostwire.android.gui.views;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import com.frostwire.android.R;
import com.frostwire.android.gui.adapters.PromotionDownloader;
import com.frostwire.android.gui.adapters.PromotionsAdapter;
import com.frostwire.android.offers.Offers;
import com.frostwire.frostclick.Slide;
import java.util.List;

/**
 * Grid of promotion slides (featured downloads and ads). The slides are shown with a {@code
 * PromotionsAdapter}; tapping the last cell opens all the featured downloads. When ads are disabled
 * the slides flagged as advertisement are removed from the list that was set. Detaching the view
 * from the window unbinds the grid's drawables and destroys the banner. Use on the main thread.
 *
 * @author gubatron
 * @author aldenml
 */
public class PromotionsView extends LinearLayout {
  private GridView gridview;
  private List<Slide> slides;
  private PromotionDownloader promotionDownloader;

  /**
   * Constructor used by the layout inflater.
   *
   * @param context the context
   * @param attrs attributes from the layout XML
   */
  public PromotionsView(Context context, AttributeSet attrs) {
    super(context, attrs);
  }

  /**
   * Returns the slides last set with {@link #setSlides(List)}, or null if none were. The list is
   * the live one, which {@link #updateAdapter()} may filter in place.
   */
  public List<Slide> getSlides() {
    return slides;
  }

  /**
   * Sets the slides and refreshes the grid. Ignored (nothing changes) when the list is null or the
   * view has not been inflated yet.
   *
   * @param slides the slides to show
   */
  public void setSlides(List<Slide> slides) {
    if (gridview != null && slides != null) {
      this.slides = slides;
      updateAdapter();
    }
  }

  /**
   * Rebuilds the grid's adapter from the current slides. When ads are disabled the advertisement
   * slides are first removed from the list itself (the list is modified in place). Destroys the
   * previous banner first. Does nothing if no slides were set. Call on the main thread.
   */
  public void updateAdapter() {
    if (getSlides() != null) {
      List<Slide> slides = getSlides();
      if (Offers.disabledAds()) {
        // remove all ad slides flagged as advertisement
        removeAds(slides);
      }
      destroyPromotionsBanner();
      gridview.setAdapter(
          new PromotionsAdapter(gridview.getContext(), slides, promotionDownloader));
      gridview.invalidate();
    }
  }

  private void removeAds(List<Slide> slides) {
    slides.removeIf(next -> (next.flags & Slide.IS_ADVERTISEMENT) == Slide.IS_ADVERTISEMENT);
  }

  @Override
  protected void onFinishInflate() {
    super.onFinishInflate();

    View.inflate(getContext(), R.layout.view_promotions, this);

    if (isInEditMode()) {
      return;
    }

    gridview = findViewById(R.id.view_promotions_gridview);

    gridview.setOnItemClickListener(
        (parent, v, position, id) -> {
          if (gridview == null || gridview.getAdapter() == null) {
            return;
          }
          PromotionsAdapter promoAdapter = (PromotionsAdapter) gridview.getAdapter();
          // FROSTWIRE FEATURES VIEW
          if (position == promoAdapter.getCount() - 1) {
            promoAdapter.onAllFeaturedDownloadsClick("allFreeDownloadsButton");
          }
        });
  }

  @Override
  protected void onDetachedFromWindow() {
    super.onDetachedFromWindow();

    // aldenml: The need of this method is because don't have the best
    // use of saved states for fragments starting from the top activity.
    // When the activity configuration changes (for example, orientation)
    // the GridView is kept in memory, then the need of this forced unbind.
    //
    // Additionally, I'm recycling the image drawables for older devices.
    unbindPromotionDrawables();

    destroyPromotionsBanner();
  }

  /**
   * Tells the grid's adapter, if any, that its views are being destroyed so it can release the
   * banner. Safe to call before the view was inflated.
   */
  public void destroyPromotionsBanner() {
    if (gridview == null) {
      return;
    }
    PromotionsAdapter promotionsAdapter = (PromotionsAdapter) gridview.getAdapter();
    if (promotionsAdapter != null) {
      promotionsAdapter.onDestroyView();
    }
  }

  private void unbindPromotionDrawables() {
    for (int i = 0; gridview != null && i < gridview.getChildCount(); i++) {
      if (gridview.getChildAt(i) instanceof ImageView) {
        unbindPromotionDrawable((ImageView) gridview.getChildAt(i));
      }
    }
  }

  private void unbindPromotionDrawable(ImageView view) {
    if (view.getDrawable() != null) {
      Drawable d = view.getDrawable();
      d.setCallback(null);
      view.setImageDrawable(null);
    }
  }

  /**
   * Sets the downloader used by the slides' adapter, taking effect the next time the adapter is
   * built by {@link #updateAdapter()}.
   *
   * @param promotionDownloader the downloader
   */
  public void setPromotionDownloader(PromotionDownloader promotionDownloader) {
    this.promotionDownloader = promotionDownloader;
  }
}
