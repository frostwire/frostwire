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

package com.frostwire.android.gui.views;

import android.app.Activity;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.IdRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.view.ActionMode;
import androidx.fragment.app.Fragment;

/**
 * Base class of FrostWire's fragments. Inflates the layout given to the constructor in {@code
 * onCreateView} (skipping {@link #initComponents} in the layout editor's preview) and tracks
 * whether the fragment is paused. Lifecycle methods run on the main thread.
 *
 * @author gubatron
 * @author aldenml
 */
public abstract class AbstractFragment extends Fragment {

  private final int layoutResId;

  private boolean paused;

  /**
   * Creates the fragment.
   *
   * @param layoutResId layout resource inflated in {@code onCreateView}
   */
  public AbstractFragment(int layoutResId) {
    this.layoutResId = layoutResId;
    this.paused = false;
  }

  @Override
  public View onCreateView(
      LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
    View rootView = inflater.inflate(layoutResId, container, false);

    if (!rootView.isInEditMode()) {
      initComponents(rootView, savedInstanceState);
    }

    return rootView;
  }

  @Override
  public void onResume() {
    paused = false;
    super.onResume();
  }

  @Override
  public void onPause() {
    paused = true;
    super.onPause();
  }

  /**
   * Returns whether the fragment is between {@code onPause} and the next {@code onResume}. It is
   * {@code false} before the first {@code onResume}.
   */
  public boolean isPaused() {
    return paused;
  }

  /**
   * Starts a support action mode on the hosting activity.
   *
   * @param callback callback that creates and handles the action mode
   * @throws UnsupportedOperationException if the hosting activity is not an {@code
   *     AppCompatActivity}
   */
  public final void startActionMode(ActionMode.Callback callback) {
    Activity activity = getActivity();

    if (!(activity instanceof AppCompatActivity))
      throw new UnsupportedOperationException(
          "operation only supported when using AppCompatActivity");

    ((AppCompatActivity) activity).startSupportActionMode(callback);
  }

  /**
   * onCreateView calls this before it returns the rootView it has just inflated
   *
   * @param rootView
   * @param savedInstanceState
   */
  protected void initComponents(final View rootView, Bundle savedInstanceState) {}

  /**
   * Looks up a view under {@code v} by id, with the result cast to the type the caller expects.
   *
   * @param v root view to search, may be null
   * @param id id of the view
   * @return the view, or null if {@code v} is null or has no such view
   */
  protected final <T extends View> T findView(View v, @IdRes int id) {
    T result = null;
    if (v != null) {
      result = v.findViewById(id);
    }
    return result;
  }
}
