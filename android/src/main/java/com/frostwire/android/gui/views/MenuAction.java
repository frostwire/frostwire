/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml), Marcelina Knitter (@marcelinkaaa)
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
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.fragment.app.FragmentManager;
import com.frostwire.util.Ref;
import java.lang.ref.WeakReference;

/**
 * One entry of a {@link MenuAdapter} menu: a label, a tinted icon and the action to run when it is
 * chosen. The context is held weakly, so an entry never keeps its activity alive; once the context
 * is gone the click does nothing. Subclasses implement {@link #onClick(Context)}.
 *
 * @author gubatron
 * @author aldenml
 * @author marcelinkaaa
 */
public abstract class MenuAction {

  private final WeakReference<Context> contextRef;
  private final Drawable image;
  private final String text;

  /**
   * Creates an entry from a literal label.
   *
   * @param context context used to load the icon; held weakly
   * @param imageId drawable resource of the icon
   * @param text label of the entry
   * @param tintColor color (ARGB) the icon is tinted with
   */
  public MenuAction(Context context, int imageId, String text, int tintColor) {
    this.contextRef = new WeakReference<>(context);

    Drawable drawable = ContextCompat.getDrawable(context, imageId);
    if (drawable != null) {
      drawable = DrawableCompat.wrap(drawable).mutate();
      DrawableCompat.setTint(drawable, tintColor);
    }
    this.image = drawable;
    this.text = text;
  }

  /**
   * Creates an entry whose label is a string resource.
   *
   * @param context context used to load the icon and the label; held weakly
   * @param imageId drawable resource of the icon
   * @param textId string resource of the label
   * @param tintColor color (ARGB) the icon is tinted with
   */
  public MenuAction(Context context, int imageId, int textId, int tintColor) {
    this(context, imageId, context.getResources().getString(textId), tintColor);
  }

  /**
   * Creates an entry whose label is a string resource formatted with arguments.
   *
   * @param context context used to load the icon and the label; held weakly
   * @param imageId drawable resource of the icon
   * @param textId string resource of the label, with format placeholders
   * @param tintColor color (ARGB) the icon is tinted with
   * @param formatArgs arguments for the placeholders of the label
   */
  public MenuAction(Context context, int imageId, int textId, int tintColor, Object... formatArgs) {
    this(context, imageId, context.getResources().getString(textId, formatArgs), tintColor);
  }

  /** Returns the label of the entry. */
  public String getText() {
    return text;
  }

  /** Returns the tinted icon, or null if the drawable resource could not be loaded. */
  public Drawable getImage() {
    return image;
  }

  /**
   * Runs the entry's action with its context, if that context is still alive; otherwise does
   * nothing. Call on the main thread, as it comes from a dialog click.
   */
  public final void onClick() {
    Context context = getContext();
    if (context != null) {
      onClick(context);
    }
  }

  /** Returns the context the entry was created with, or null if it has been garbage collected. */
  public Context getContext() {
    Context result = null;
    if (Ref.alive(contextRef)) {
      result = contextRef.get();
    }
    return result;
  }

  /** Returns the context as an {@code AppCompatActivity}, or null if it is gone or is not one. */
  public AppCompatActivity getAppCompatActivity() {
    Context context = getContext();
    if (context instanceof AppCompatActivity) {
      return (AppCompatActivity) context;
    }
    return null;
  }

  /**
   * Returns the support FragmentManager of the context's activity, or null if the context is gone
   * or is not an {@code AppCompatActivity}.
   */
  public FragmentManager getFragmentManager() {
    AppCompatActivity activity = getAppCompatActivity();
    if (activity != null) {
      return activity.getSupportFragmentManager();
    }
    return null;
  }

  /**
   * The action of the entry, run when the user chooses it.
   *
   * @param context the entry's context, never null here
   */
  public abstract void onClick(Context context);
}
