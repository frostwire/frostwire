/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Grzesiek Rzaca (grzesiekrzaca)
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

package com.frostwire.android.gui.activities;

import static androidx.fragment.app.FragmentTransaction.TRANSIT_FRAGMENT_FADE;

import android.content.Intent;
import android.os.Bundle;
import android.preference.PreferenceActivity;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragment;
import com.frostwire.android.R;
import com.frostwire.android.gui.fragments.preference.ApplicationPreferencesFragment;
import com.frostwire.android.gui.views.AbstractActivity;

/**
 * Hosts the preference screens. It shows the fragment named by {@link #EXTRA_SHOW_FRAGMENT} (the
 * application preferences fragment when absent); opening a nested preference screen starts a new
 * instance of this activity with that fragment, since only the single-pane layout is implemented.
 *
 * @author gubatron
 * @author aldenml
 * @author grzesiekrzaca
 */
@SuppressWarnings("deprecation")
public final class SettingsActivity extends AbstractActivity
    implements PreferenceFragment.OnPreferenceStartFragmentCallback {

  /**
   * When starting this activity, the invoking Intent can contain this extra string to specify which
   * fragment should be initially displayed.
   */
  public static final String EXTRA_SHOW_FRAGMENT = PreferenceActivity.EXTRA_SHOW_FRAGMENT;

  /**
   * When starting this activity and using {@link #EXTRA_SHOW_FRAGMENT}, this extra can also be
   * specified to supply a Bundle of arguments to pass to that fragment when it is instantiated
   * during the initial creation of the activity.
   */
  public static final String EXTRA_SHOW_FRAGMENT_ARGUMENTS =
      PreferenceActivity.EXTRA_SHOW_FRAGMENT_ARGUMENTS;

  /**
   * When starting this activity and using {@link #EXTRA_SHOW_FRAGMENT}, this extra can also be
   * specify to supply the title to be shown for that fragment.
   */
  public static final String EXTRA_SHOW_FRAGMENT_TITLE =
      PreferenceActivity.EXTRA_SHOW_FRAGMENT_TITLE;

  // keep this field as a starting point to support multipane settings in tablet
  // see PreferenceFragment source code
  private final boolean singlePane;

  /** Creates the activity bound to the {@code activity_settings} layout, in single-pane mode. */
  public SettingsActivity() {
    super(R.layout.activity_settings);
    singlePane = true;
  }

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);

    Intent intent = getIntent();
    String fragmentName = intent.getStringExtra(EXTRA_SHOW_FRAGMENT);
    Bundle fragmentArgs = intent.getBundleExtra(EXTRA_SHOW_FRAGMENT_ARGUMENTS);
    CharSequence fragmentTitle = intent.getCharSequenceExtra(EXTRA_SHOW_FRAGMENT_TITLE);

    if (fragmentName == null) {
      fragmentName = ApplicationPreferencesFragment.class.getName();
    }

    switchToFragment(fragmentName, fragmentArgs, fragmentTitle);
  }

  @Override
  public boolean onPreferenceStartFragment(PreferenceFragment caller, Preference pref) {
    startPreferencePanel(pref.getFragment(), pref.getExtras(), pref.getTitle());
    return true;
  }

  private void startPreferencePanel(String fragmentClass, Bundle args, CharSequence title) {
    if (singlePane) {
      startWithFragment(fragmentClass, args, title);
    } else {
      // check singlePane comment
      throw new UnsupportedOperationException("Not implemented");
    }
  }

  private void startWithFragment(String fragmentName, Bundle args, CharSequence title) {
    Intent intent = buildStartFragmentIntent(fragmentName, args, title);
    startActivity(intent);
  }

  private Intent buildStartFragmentIntent(String fragmentName, Bundle args, CharSequence title) {
    Intent intent = new Intent(Intent.ACTION_MAIN);
    intent.setClass(this, getClass());
    intent.putExtra(EXTRA_SHOW_FRAGMENT, fragmentName);
    intent.putExtra(EXTRA_SHOW_FRAGMENT_ARGUMENTS, args);
    intent.putExtra(EXTRA_SHOW_FRAGMENT_TITLE, title);
    return intent;
  }

  private void switchToFragment(String fragmentName, Bundle args, CharSequence title) {
    try {
      // Use reflection to instantiate the fragment class instead of deprecated
      // Fragment.instantiate()
      Class<?> fragmentClass = Class.forName(fragmentName);
      androidx.fragment.app.Fragment f =
          (androidx.fragment.app.Fragment) fragmentClass.getDeclaredConstructor().newInstance();
      if (args != null) {
        f.setArguments(args);
      }
      androidx.fragment.app.FragmentTransaction transaction =
          getSupportFragmentManager().beginTransaction();
      transaction.setTransition(TRANSIT_FRAGMENT_FADE);
      transaction.replace(R.id.activity_settings_content, f);
      transaction.commitAllowingStateLoss();

      if (title != null) {
        setTitle(title);
      }
    } catch (Exception e) {
      throw new RuntimeException("Cannot instantiate fragment: " + fragmentName, e);
    }
  }
}
