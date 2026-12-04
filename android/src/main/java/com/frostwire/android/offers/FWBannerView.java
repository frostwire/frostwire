/*
 *     Created by the FrostWire Android team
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

package com.frostwire.android.offers;

import android.content.Context;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.Nullable;
import com.frostwire.android.R;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.util.Logger;

/**
 * Simple in-house banner view used to display FrostWire support promotions. This replaces the
 * previous MAX/third-party integration while keeping a compatible public API for the rest of the
 * application.
 */
public class FWBannerView extends LinearLayout {

  /**
   * Ad unit id that the audio player screen passes to banner views. Kept from the ad-network era;
   * the in-house banner does not use it to pick content.
   */
  public static final String UNIT_ID_AUDIO_PLAYER = "support_audio_player";

  /**
   * Banner layers that can be shown or hidden with {@link #setLayersVisibility(Layers, boolean)}. A
   * legacy of the ad-network integration, now only the in-house support layer exists.
   */
  public enum Layers {
    /**
     * Legacy name of the third-party ad layer. Today it addresses the in-house support container.
     */
    APPLOVIN,
    /**
     * Fallback layer. Today it addresses the same in-house support container as {@link #APPLOVIN}.
     */
    FALLBACK,
    /** The whole banner view, including its support container. */
    ALL
  }

  /** Callback notified when the user dismisses the banner. */
  public interface OnBannerDismissedListener {
    /** Called after the user closed the banner, which is already hidden at this point. */
    void dispatch();
  }

  /** Callback notified when a support offer has been bound to the banner. */
  public interface OnBannerLoadedListener {
    /** Called after a support offer was bound to the banner. */
    void dispatch();
  }

  private static final Logger LOG = Logger.getLogger(FWBannerView.class);

  private LinearLayout supportContainer;
  private ImageView supportIcon;
  private TextView supportTitle;
  private TextView supportMessage;
  private Button supportAction;
  private ImageButton dismissButton;
  private ImageButton compactCloseButton;

  private OnBannerDismissedListener onBannerDismissedListener;
  private OnBannerLoadedListener onBannerLoadedListener;

  private SupportOffer currentOffer;
  private boolean compactMode;
  private int defaultPaddingStart;
  private int defaultPaddingTop;
  private int defaultPaddingEnd;
  private int defaultPaddingBottom;

  /**
   * Constructor used when the view is inflated from XML. The banner starts hidden until an offer is
   * loaded.
   *
   * @param context the Android context
   * @param attrs the XML attributes, may be null
   */
  public FWBannerView(Context context, @Nullable AttributeSet attrs) {
    super(context, attrs);
    init(context);
  }

  /**
   * Constructor kept source compatible with the old ad-network banner. Only {@code
   * showDismissButton} is honored; {@code showFallbackBannerOnDismiss}, {@code
   * showRemoveAdsTextView} and {@code adId} are ignored.
   *
   * @param context the Android context
   * @param attrs the XML attributes, may be null
   * @param showFallbackBannerOnDismiss ignored
   * @param showDismissButton whether to show the dismiss button
   * @param showRemoveAdsTextView ignored
   * @param adId ignored
   */
  public FWBannerView(
      Context context,
      @Nullable AttributeSet attrs,
      boolean showFallbackBannerOnDismiss,
      boolean showDismissButton,
      boolean showRemoveAdsTextView,
      String adId) {
    super(context, attrs);
    init(context);
    setShowDismissButton(showDismissButton);
  }

  private void init(Context context) {
    LayoutInflater inflater = LayoutInflater.from(context);
    inflater.inflate(R.layout.view_frostwire_banner, this, true);

    supportContainer = findViewById(R.id.fwbanner_support_container);
    supportIcon = findViewById(R.id.fwbanner_support_icon);
    supportTitle = findViewById(R.id.fwbanner_support_title);
    supportMessage = findViewById(R.id.fwbanner_support_message);
    supportAction = findViewById(R.id.fwbanner_support_action);
    dismissButton = findViewById(R.id.fwbanner_dismiss_button);
    compactCloseButton = findViewById(R.id.fwbanner_support_compact_close);

    if (supportContainer != null) {
      defaultPaddingStart = supportContainer.getPaddingStart();
      defaultPaddingTop = supportContainer.getPaddingTop();
      defaultPaddingEnd = supportContainer.getPaddingEnd();
      defaultPaddingBottom = supportContainer.getPaddingBottom();
    }

    dismissButton.setOnClickListener(v -> dismissBanner());
    if (compactCloseButton != null) {
      compactCloseButton.setOnClickListener(v -> dismissBanner());
    }
    setVisibility(GONE);
  }

  /**
   * Sets the listener called each time a support offer is bound to the banner.
   *
   * @param listener the listener, or null to remove it
   */
  public void setOnBannerLoadedListener(OnBannerLoadedListener listener) {
    this.onBannerLoadedListener = listener;
  }

  /**
   * Sets the listener called when the user dismisses the banner.
   *
   * @param listener the listener, or null to remove it
   */
  public void setOnBannerDismissedListener(OnBannerDismissedListener listener) {
    this.onBannerDismissedListener = listener;
  }

  /**
   * Switches between the compact layout (message text hidden, small close button shown) and the
   * full layout.
   *
   * @param compactMode true for the compact layout
   */
  public void setCompactMode(boolean compactMode) {
    this.compactMode = compactMode;
    applyCompactMode();
  }

  /**
   * Shows or hides the dismiss button.
   *
   * @param showDismissButton true to make the button visible
   */
  public void setShowDismissButton(boolean showDismissButton) {
    if (dismissButton != null) {
      dismissButton.setVisibility(showDismissButton ? VISIBLE : GONE);
    }
  }

  /**
   * Binds a random {@link SupportOffer} to the view and makes it visible, or hides the view when
   * ads are disabled ({@link Offers#disabledAds()}). The name is historical from the MAX ad
   * network.
   */
  public void loadMaxBanner() {
    if (Offers.disabledAds()) {
      setVisibility(GONE);
      return;
    }
    bindOffer(SupportOffer.random());
  }

  /**
   * Same as {@link #loadMaxBanner()}; the ad unit id is ignored.
   *
   * @param ignoredAdUnitId ignored
   */
  public void loadFallbackBanner(String ignoredAdUnitId) {
    loadMaxBanner();
  }

  /**
   * Releases the listeners and the current offer and hides the view. Call when the owning screen is
   * destroyed.
   */
  public void destroy() {
    onBannerDismissedListener = null;
    onBannerLoadedListener = null;
    currentOffer = null;
    setVisibility(GONE);
  }

  /**
   * Shows or hides a layer of the banner. {@link Layers#ALL} changes the visibility of the whole
   * view; any other value changes the support container and hides the whole view if the container
   * is not visible.
   *
   * @param layer the layer to change
   * @param visible true to show it, false to hide it
   */
  public void setLayersVisibility(Layers layer, boolean visible) {
    int visibility = visible ? VISIBLE : GONE;
    if (layer == Layers.ALL) {
      setVisibility(visibility);
      return;
    }
    if (supportContainer != null) {
      supportContainer.setVisibility(visibility);
    }
    if (visible) {
      setVisibility(VISIBLE);
    } else if (supportContainer == null || supportContainer.getVisibility() != VISIBLE) {
      setVisibility(GONE);
    }
  }

  /**
   * Returns true if an offer has been bound and the banner is currently visible.
   *
   * @return whether the banner is showing an offer
   */
  public boolean isLoaded() {
    return getVisibility() == VISIBLE && currentOffer != null;
  }

  private void bindOffer(SupportOffer offer) {
    currentOffer = offer;

    if (supportContainer == null) {
      return;
    }

    try {
      if (offer.iconRes != 0) {
        supportIcon.setImageResource(offer.iconRes);
        supportIcon.setVisibility(VISIBLE);
      } else {
        supportIcon.setVisibility(GONE);
      }

      supportTitle.setText(offer.titleRes);
      supportMessage.setText(offer.messageRes);
      supportAction.setText(offer.actionTextRes);

      UIUtils.setupClickUrl(supportContainer, offer.getUrl());
      UIUtils.setupClickUrl(supportAction, offer.getUrl());
      UIUtils.setupClickUrl(this, offer.getUrl());

      applyCompactMode();

      // Post to handler to ensure visibility changes happen after layout pass completes.
      // This prevents ArrayIndexOutOfBoundsException in View$AttachInfo that can occur
      // when content capture events race with view visibility transitions.
      post(
          () -> {
            safeSetVisibility(this, VISIBLE);
            safeSetVisibility(supportContainer, VISIBLE);
          });

      if (onBannerLoadedListener != null) {
        onBannerLoadedListener.dispatch();
      }
    } catch (Exception e) {
      LOG.error("Error binding offer to banner view", e);
    }
  }

  /**
   * Safely set view visibility, catching any framework-level exceptions that may occur during
   * content capture event recording or other visibility-triggered callbacks. This prevents
   * ArrayIndexOutOfBoundsException that can occur in View$AttachInfo.
   */
  private void safeSetVisibility(View view, int visibility) {
    try {
      view.setVisibility(visibility);
    } catch (ArrayIndexOutOfBoundsException e) {
      LOG.warn("ArrayIndexOutOfBoundsException while setting visibility", e);
      // Log but don't crash - the view will be visible anyway or the operation
      // will be retried on the next frame
    } catch (Exception e) {
      LOG.error("Error setting view visibility", e);
    }
  }

  private void dismissBanner() {
    setVisibility(GONE);
    if (onBannerDismissedListener != null) {
      onBannerDismissedListener.dispatch();
    }
  }

  private void applyCompactMode() {
    if (supportContainer == null) {
      return;
    }

    supportContainer.setPaddingRelative(
        defaultPaddingStart, defaultPaddingTop, defaultPaddingEnd, defaultPaddingBottom);

    if (supportMessage != null) {
      if (compactMode) {
        supportMessage.setVisibility(GONE);
      } else {
        CharSequence text = supportMessage.getText();
        supportMessage.setVisibility(TextUtils.isEmpty(text) ? GONE : VISIBLE);
      }
    }

    if (compactCloseButton != null) {
      compactCloseButton.setVisibility(compactMode ? VISIBLE : GONE);
    }
  }
}
