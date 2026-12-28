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

package com.andrew.apollo.ui;

import android.view.View;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import android.widget.TextView;
import com.frostwire.android.R;
import com.frostwire.util.Ref;
import java.lang.ref.WeakReference;

/**
 * Used to efficiently cache and recycle the {@link View}s used in the artist, album, song,
 * playlist, and genre adapters.
 *
 * @author Andrew Neal (andrewdneal@gmail.com)
 */
public class MusicViewHolder {
  /**
   * The recycled row view this holder was created for, held weakly so a destroyed list does not
   * stay in memory through the holder.
   */
  public WeakReference<View> mConvertView;

  /** This is the overlay ontop of the background artist, playlist, or genre image */
  public WeakReference<RelativeLayout> mOverlay;

  /** This is the background artist, playlist, or genre image */
  public WeakReference<ImageView> mBackground;

  /** This is the artist or album image */
  public WeakReference<ImageView> mImage;

  /**
   * This is the first line displayed in the list or grid
   *
   * @see {@code #getView()} of a specific adapter for more detailed info
   */
  public WeakReference<TextView> mLineOne;

  /**
   * This is displayed on the right side of the first line in the list or grid
   *
   * @see {@code #getView()} of a specific adapter for more detailed info
   */
  public WeakReference<TextView> mLineOneRight;

  /**
   * This is the second line displayed in the list or grid
   *
   * @see {@code #getView()} of a specific adapter for more detailed info
   */
  public WeakReference<TextView> mLineTwo;

  /**
   * This is the third line displayed in the list or grid
   *
   * @see {@code #getView()} of a specific adapter for more detailed info
   */
  public WeakReference<TextView> mLineThree;

  /**
   * The item the row shows now. The list reuses rows, so what was looked up for an item is only for
   * this row while it is still the same object.
   */
  public Object mShownItem;

  /** Constructor of <code>ViewHolder</code> */
  public MusicViewHolder(final View view) {
    super();
    mConvertView = new WeakReference<>(view);

    // Initialize mOverlay
    mOverlay = new WeakReference<>(view.findViewById(R.id.image_background));

    // Initialize mBackground
    mBackground = new WeakReference<>(view.findViewById(R.id.list_item_background));

    // Initialize mImage
    mImage = new WeakReference<>(view.findViewById(R.id.list_item_image));

    // Initialize mLineOne
    mLineOne = new WeakReference<>(view.findViewById(R.id.line_one));

    // Initialize mLineOneRight
    mLineOneRight = new WeakReference<>(view.findViewById(R.id.line_one_right));

    // Initialize mLineTwo
    mLineTwo = new WeakReference<>(view.findViewById(R.id.line_two));

    // Initialize mLineThree
    mLineThree = new WeakReference<>(view.findViewById(R.id.line_three));
  }

  /**
   * Frees what the row holds before it is recycled: clears the background and artwork images and
   * the first, second and third text lines. The first-line-right text and the overlay are left as
   * they are.
   */
  public void reset() {
    // Release mBackground's reference
    if (Ref.alive(mBackground)) {
      mBackground.get().setImageDrawable(null);
      mBackground.get().setImageBitmap(null);
    }

    // Release mImage's reference
    if (Ref.alive(mImage)) {
      mImage.get().setImageDrawable(null);
      mImage.get().setImageBitmap(null);
    }

    // Release mLineOne's reference
    if (Ref.alive(mLineOne)) {
      mLineOne.get().setText(null);
    }

    // Release mLineTwo's reference
    if (Ref.alive(mLineTwo)) {
      mLineTwo.get().setText(null);
    }

    // Release mLineThree's reference
    if (Ref.alive(mLineThree)) {
      mLineThree.get().setText(null);
    }
  }

  /** The {@link View} used to initialize content */
  public static final class DataHolder {

    /** This is the ID of the item being loaded in the adapter */
    public long mItemId;

    /**
     * Optional: The parent ID of the item being loaded in the adapter. e.g. Album Id if item loaded
     * is a song
     */
    public long mParentId = -1;

    /**
     * This is the first line displayed in the list or grid
     *
     * @see {@code #getView()} of a specific adapter for more detailed info
     */
    public String mLineOne;

    /**
     * This is displayed on the right side of the first line in the list or grid
     *
     * @see {@code #getView()} of a specific adapter for more detailed info
     */
    public String mLineOneRight;

    /**
     * This is the second line displayed in the list or grid
     *
     * @see {@code #getView()} of a specific adapter for more detailed info
     */
    public String mLineTwo;

    /**
     * This is the third line displayed in the list or grid
     *
     * @see {@code #getView()} of a specific adapter for more detailed info
     */
    public String mLineThree;

    /** Constructor of <code>DataHolder</code> */
    public DataHolder() {
      super();
    }
  }
}
