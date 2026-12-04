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

import android.content.BroadcastReceiver;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.view.ContextMenu;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.annotation.IdRes;
import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.view.ActionMode;
import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import com.frostwire.android.R;
import com.frostwire.android.gui.util.EdgeToEdgeInsets;
import com.frostwire.android.util.Debug;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

/**
 * Base class of FrostWire's activities. Inflates the layout given to the constructor in {@code
 * onCreate}, wires the {@code R.id.toolbar_main} toolbar as the support action bar (keeping its
 * title in sync with the activity title), installs edge-to-edge window insets, keeps track of the
 * tagged fragments attached to it and lets subclasses show icons in option, context and action
 * menus. All lifecycle methods run on the main thread, as for any activity.
 *
 * @author gubatron
 * @author aldenml
 */
public abstract class AbstractActivity extends AppCompatActivity {

  private final int layoutResId;
  private final ArrayList<String> fragmentTags;

  private boolean paused;

  private static boolean menuIconsVisible = false;

  /**
   * Creates the activity.
   *
   * @param layoutResId layout resource inflated with {@code setContentView} in {@code onCreate}
   */
  public AbstractActivity(@LayoutRes int layoutResId) {
    this.layoutResId = layoutResId;
    this.fragmentTags = new ArrayList<>();
    this.paused = false;
  }

  @Override
  protected void onResume() {
    paused = false;
    try {
      super.onResume();
    } catch (Throwable t) {
      // Rare exception, first seen on Jan 20th 2020, Android 9, Galaxy S9 (starqltesq) build 619
      // Caused by: java.lang.IllegalArgumentException:
      // at android.os.Parcel.createException (Parcel.java:1970)
      // at android.os.Parcel.readException (Parcel.java:1934)
      // at android.os.Parcel.readException (Parcel.java:1884)
      // at android.app.IActivityManager$Stub$Proxy.isTopOfTask (IActivityManager.java:7844)
      // at android.app.Activity.isTopOfTask (Activity.java:6543)
      // at android.app.Activity.onResume (Activity.java:1403)
      // at androidx.fragment.app.FragmentActivity.onResume (FragmentActivity.java:456)
      // at com.frostwire.android.gui.views.AbstractActivity.onResume (AbstractActivity.java:80)
    }
  }

  @Override
  protected void onPause() {
    paused = true;
    super.onPause();
  }

  /**
   * Returns whether the activity is between {@code onPause} and the next {@code onResume}. It is
   * {@code false} before the first {@code onResume}.
   */
  public boolean isPaused() {
    return paused;
  }

  /**
   * Returns a list of the currently attached fragments with a non null TAG.
   *
   * <p>If you are in API >= 26, the new method {@link FragmentManager#getFragments()} give you
   * access to a list of all fragments that are added to the FragmentManager.
   *
   * @return the list of attached fragments with TAG.
   */
  public final List<Fragment> getFragments() {
    List<Fragment> result = new LinkedList<>();

    FragmentManager fm = getSupportFragmentManager();
    for (String tag : fragmentTags) {
      Fragment f = fm.findFragmentByTag(tag);
      if (f != null) {
        result.add(f);
      }
    }

    return result;
  }

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    getSupportFragmentManager()
        .registerFragmentLifecycleCallbacks(
            new FragmentManager.FragmentLifecycleCallbacks() {
              @Override
              public void onFragmentAttached(
                  @NonNull FragmentManager fm,
                  @NonNull Fragment fragment,
                  @NonNull Context context) {
                String tag = fragment.getTag();
                if (tag != null && !fragmentTags.contains(tag)) {
                  fragmentTags.add(tag);
                }
              }
            },
            false);
    setContentView(layoutResId);
    initComponents(savedInstanceState);
    setToolbar();
    installEdgeToEdge();
  }

  /**
   * Windows are edge-to-edge (enforced when targeting Android 15, no opt-out at 16): draw behind
   * the system bars and keep the content clear of them. Only the toolbar's colored bar reaches the
   * top of the screen, so with a toolbar the status bar icons are light.
   */
  private void installEdgeToEdge() {
    Toolbar toolbar = findToolbar();
    EdgeToEdge.enable(
        this,
        toolbar != null
            ? SystemBarStyle.dark(Color.TRANSPARENT)
            : SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT));
    View content = getInsetsTarget();
    if (content != null) {
      EdgeToEdgeInsets.install(content, toolbar);
    }
  }

  /**
   * The view that is kept clear of the system bars, the display cutout and the keyboard. The whole
   * content by default; a screen that has views which handle insets themselves (a navigation
   * drawer) returns just the part that does not.
   */
  @Nullable
  protected View getInsetsTarget() {
    return findViewById(android.R.id.content);
  }

  @Override
  protected void onDestroy() {
    super.onDestroy();
  }

  @Override
  protected void onTitleChanged(CharSequence title, int color) {
    super.onTitleChanged(title, color);
    Toolbar toolbar = findToolbar();
    if (toolbar != null) {
      toolbar.setTitle(title);
    }
  }

  @Override
  public boolean onOptionsItemSelected(MenuItem item) {
    if (item.getItemId() == android.R.id.home) {
      getOnBackPressedDispatcher().onBackPressed();
      return true;
    }
    return super.onOptionsItemSelected(item);
  }

  @Override
  public boolean onCreateOptionsMenu(Menu menu) {
    boolean r = super.onCreateOptionsMenu(menu);
    setMenuIconsVisible(menu);
    return r;
  }

  @Override
  public void onCreateContextMenu(ContextMenu menu, View v, ContextMenu.ContextMenuInfo menuInfo) {
    super.onCreateContextMenu(menu, v, menuInfo);
    setMenuIconsVisible(menu);
  }

  @Nullable
  @Override
  public ActionMode startSupportActionMode(@NonNull ActionMode.Callback callback) {
    return super.startSupportActionMode(new ActionModeCallback(callback));
  }

  @Override
  public void unregisterReceiver(BroadcastReceiver receiver) {
    try {
      super.unregisterReceiver(receiver);
    } catch (Throwable e) {
      if (Debug.isEnabled()) {
        // rethrow to actually see it and fix it
        throw e;
      }
      // else, ignore exception, it could be to a bad call from
      // third party frameworks
    }
  }

  /**
   * Hook called from {@code onCreate} right after the layout has been set, before the toolbar is
   * installed; subclasses look up and set up their views here. Does nothing by default.
   *
   * @param savedInstanceState the state passed to {@code onCreate}, or null
   */
  protected void initComponents(Bundle savedInstanceState) {}

  /**
   * Hook called once from {@code onCreate} after the toolbar was installed as the support action
   * bar and its title set. Not called when the layout has no {@code R.id.toolbar_main}. Does
   * nothing by default.
   *
   * @param toolbar the activity's main toolbar
   */
  protected void initToolbar(Toolbar toolbar) {}

  private void setToolbar() {
    Toolbar toolbar = findToolbar();
    if (toolbar != null) {
      setSupportActionBar(toolbar);
      toolbar.setTitle(getTitle());
      initToolbar(toolbar);
    }
  }

  /**
   * Looks up a view of this activity's layout by id, with the result cast to the type the caller
   * expects.
   *
   * @param id id of the view
   * @return the view, or null if the layout has no such view
   */
  protected final <T extends View> T findView(@IdRes int id) {
    return super.findViewById(id);
  }

  /**
   * Looks up a fragment hosted in a container of this activity's layout, using the support
   * FragmentManager.
   *
   * @param id id of the fragment's container view (or of the fragment)
   * @return the fragment, or null if none is found
   */
  @SuppressWarnings("unchecked")
  protected final <T extends Fragment> T findFragment(@IdRes int id) {
    return (T) getSupportFragmentManager().findFragmentById(id);
  }

  /**
   * Returns the first added fragment of type T in this activity, including fragments hosted by
   * other fragments.
   *
   * <p>This method should cover 98% of the actual UI designs, if you ever get to have two fragments
   * of the same type in the activity, review the components design. If you present two different
   * sets of information with the same type, that's not a good OOP design, and if you present the
   * same information, that's not a good UI/UX design.
   *
   * @param clazz the class of the fragment to lookup
   * @param <T> the type of the fragment to lookup
   * @return the first fragment of type T if found.
   */
  public final <T extends Fragment> T findFragment(Class<T> clazz) {
    return findFragment(getSupportFragmentManager(), clazz);
  }

  /**
   * The first added fragment of type T in {@code manager} or, depth first, in an added fragment's
   * child FragmentManager. Fragments hosted by another fragment (the music browser's tabs) live in
   * its child FragmentManager, which a search of the activity's alone never finds
   * (frostwire/frostwire#1456).
   */
  public static <T extends Fragment> T findFragment(FragmentManager manager, Class<T> clazz) {
    for (Fragment fragment : manager.getFragments()) {
      if (!fragment.isAdded()) {
        continue;
      }
      if (clazz.isInstance(fragment)) {
        return clazz.cast(fragment);
      }
      T child = findFragment(fragment.getChildFragmentManager(), clazz);
      if (child != null) {
        return child;
      }
    }
    return null;
  }

  /**
   * Returns the activity's main toolbar ({@code R.id.toolbar_main}), or null when the layout does
   * not have one.
   */
  public final Toolbar findToolbar() {
    return findView(R.id.toolbar_main);
  }

  /**
   * Replaces the contents of the toolbar placeholder ({@code R.id.toolbar_main_placeholder}) with
   * {@code view}, laid out as match-parent wide and wrap-content high. Does nothing when the layout
   * has no placeholder. Call on the main thread.
   *
   * @param view view to show in the toolbar, or null to just clear the placeholder
   * @param gravity {@link android.view.Gravity} flags used for the view inside the placeholder
   */
  protected final void setToolbarView(View view, int gravity) {
    FrameLayout placeholder = findView(R.id.toolbar_main_placeholder);
    if (placeholder != null) {
      placeholder.removeAllViews();
    }
    if (view != null && placeholder != null) {
      FrameLayout.LayoutParams params =
          new FrameLayout.LayoutParams(
              ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      params.gravity = gravity;
      placeholder.addView(view, params);
      placeholder.setVisibility(View.VISIBLE);
    }
  }

  /**
   * Shows {@code view} in the toolbar placeholder ({@code R.id.toolbar_main_placeholder}), aligned
   * start and centered vertically. Replaces whatever the placeholder held; see {@link
   * #setToolbarView(View, int)}. Call on the main thread.
   *
   * @param view view to show in the toolbar, or null to just clear the placeholder
   */
  protected final void setToolbarView(View view) {
    setToolbarView(view, Gravity.START | Gravity.CENTER_VERTICAL);
  }

  /**
   * This settings is application wide and apply to all activities and fragments that use our
   * internal abstract activity. This enable or disable the menu icons for both options and context
   * menu.
   *
   * @param visible if icons are visible or not
   */
  public static void setMenuIconsVisible(boolean visible) {
    menuIconsVisible = visible;
  }

  private static void setMenuIconsVisible(Menu menu) {
    if (menu == null) { // in case the framework changes
      return;
    }

    // android by default set the field to false
    if (!menuIconsVisible) {
      return; // quick return
    }

    Class<?> clazz = menu.getClass();
    Field f = null;
    while (clazz != null && f == null) {
      try {
        f = clazz.getDeclaredField("mOptionalIconsVisible");
      } catch (Throwable e) {
        // next, no need to get them all, balanced cost of exception
      }
      clazz = clazz.getSuperclass();
    }

    if (f == null) {
      // the menu framework changed, nothing we can do, but visual
      // will reveal that a fix is necessary
      return;
    }

    try {
      f.setAccessible(true);
      f.set(menu, menuIconsVisible);
    } catch (Throwable e) {
      // ignore, unable to set icons for the menu, but visual
      // will reveal that a fix is necessary
    }
  }

  private static final class ActionModeCallback implements ActionMode.Callback {

    private final ActionMode.Callback cb;

    private ActionModeCallback(ActionMode.Callback cb) {
      this.cb = cb;
    }

    @Override
    public boolean onCreateActionMode(ActionMode mode, Menu menu) {
      boolean r = cb.onCreateActionMode(mode, menu);
      setMenuIconsVisible(menu);
      return r;
    }

    @Override
    public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
      return cb.onPrepareActionMode(mode, menu);
    }

    @Override
    public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
      return cb.onActionItemClicked(mode, item);
    }

    @Override
    public void onDestroyActionMode(ActionMode mode) {
      cb.onDestroyActionMode(mode);
    }
  }
}
