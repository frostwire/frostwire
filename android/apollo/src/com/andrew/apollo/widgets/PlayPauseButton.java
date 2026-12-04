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

package com.andrew.apollo.widgets;

import android.content.Context;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.View.OnLongClickListener;
import androidx.appcompat.widget.AppCompatImageButton;
import com.andrew.apollo.utils.ApolloUtils;
import com.andrew.apollo.utils.MusicUtils;
import com.frostwire.android.R;

/**
 * A custom {@link AppCompatImageButton} that represents the "play and pause" button.
 *
 * @author Andrew Neal (andrewdneal@gmail.com)
 */
public final class PlayPauseButton extends AppCompatImageButton
    implements OnClickListener, OnLongClickListener {

  private int playDrawable;
  private int pauseDrawable;
  private boolean hasLongClickListener;

  /**
   * Creates the button as inflated from XML, with the default play and pause icons, clicking
   * toggling playback and a long press showing its content description as a tooltip.
   *
   * @param context the context the view runs in
   * @param attrs the attributes from the layout XML
   */
  public PlayPauseButton(final Context context, final AttributeSet attrs) {
    super(context, attrs);
    setBackgroundResource(R.drawable.holo_background_selector);
    // Control playback (play/pause)
    setOnClickListener(this);
    // Show the cheat sheet
    setOnLongClickListener(this);

    this.playDrawable = R.drawable.btn_playback_play;
    this.pauseDrawable = R.drawable.btn_playback_pause;
  }

  @Override
  public void onClick(final View v) {
    MusicUtils.playPauseOrResume();
    updateState();
  }

  @Override
  public boolean onLongClick(final View view) {
    if (TextUtils.isEmpty(view.getContentDescription())) {
      return false;
    } else {
      ApolloUtils.showCheatSheet(view);
      return true;
    }
  }

  /**
   * Sets the icon used while music is paused or stopped, shown after the next {@link
   * #updateState()}.
   *
   * @param resId drawable resource id
   */
  public void setPlayDrawable(int resId) {
    this.playDrawable = resId;
  }

  /**
   * Sets the icon used while music is playing, shown after the next {@link #updateState()}.
   *
   * @param resId drawable resource id
   */
  public void setPauseDrawable(int resId) {
    this.pauseDrawable = resId;
  }

  /** Sets the correct drawable for playback. */
  public void updateState() {
    boolean isPlaying = MusicUtils.isPlaying();
    if (isPlaying) {
      setContentDescription(getResources().getString(R.string.accessibility_pause));
      setImageResource(pauseDrawable);
    } else {
      setContentDescription(getResources().getString(R.string.accessibility_play));
      setImageResource(playDrawable);
    }
  }

  /**
   * Sets the long click listener, replacing the button's own cheat-sheet one, and remembers whether
   * it is non-null for {@link #hasOnLongClickListener()}.
   *
   * @param l the listener, or null to remove it
   */
  public void setOnLongClickListener(OnLongClickListener l) {
    super.setOnLongClickListener(l);
    hasLongClickListener = l != null;
  }

  /**
   * Returns whether a long click listener has been set, by anyone, through {@link
   * #setOnLongClickListener}; the button's own default listener counts.
   */
  public boolean hasOnLongClickListener() {
    return hasLongClickListener;
  }
}
