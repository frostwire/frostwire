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

package com.frostwire.android.gui.fragments;

import static com.frostwire.android.gui.util.UIUtils.setupClickUrl;

import android.os.Build;
import android.os.Bundle;
import android.text.Html;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import com.frostwire.android.BuildConfig;
import com.frostwire.android.R;
import com.frostwire.android.core.Constants;
import com.frostwire.android.core.Telluride;
import com.frostwire.android.gui.MainApplication;
import com.frostwire.android.gui.util.OpenSourceNotices;
import com.frostwire.android.gui.views.AbstractFragment;
import com.frostwire.android.gui.views.SafeLinkMovementMethod;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.jlibtorrent.LibTorrent;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.apache.commons.io.IOUtils;

/**
 * Screen showing the app name and version, build number and SDK level, the jlibtorrent and yt-dlp
 * (Telluride) versions, a changelog link, the "love FrostWire" donation button and social media
 * links. The yt-dlp version is read on the MISC handler thread because the first lookup loads a
 * native library, then set on the main thread.
 *
 * @author gubatron
 * @author aldenml
 * @author marcelinkaaa
 */
public final class AboutFragment extends AbstractFragment {

  /**
   * Creates the fragment with the {@code fragment_about} layout; required by the FragmentManager.
   */
  public AboutFragment() {
    super(R.layout.fragment_about);
  }

  @Override
  protected void initComponents(View rootView, Bundle savedInstanceState) {

    // Title, build number and changelog setup
    TextView title = findView(rootView, R.id.fragment_about_title);
    String basicOrPlus =
        (String) getText(Constants.IS_GOOGLE_PLAY_DISTRIBUTION ? R.string.basic : R.string.plus);
    title.setText("FrostWire " + basicOrPlus + " v" + Constants.FROSTWIRE_VERSION_STRING);

    TextView buildNumber = findView(rootView, R.id.fragment_about_build_number);
    buildNumber.setText(
        getText(R.string.build)
            + " "
            + BuildConfig.VERSION_CODE
            + ", sdk level "
            + Build.VERSION.SDK_INT);

    TextView jlibtorrentVersion = findView(rootView, R.id.fragment_about_jlibtorrent_version);
    jlibtorrentVersion.setText(jlibtorrentVersion());

    // The version is cached after the first lookup (MainApplication pre-warms it at startup), but
    // the first lookup loads the native library, so it never runs on the UI thread.
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          String version = Telluride.version();
          SystemUtils.postToUIThread(
              () -> {
                View v = getView();
                TextView ytDlpVersion =
                    v != null ? v.findViewById(R.id.fragment_about_yt_dlp_version) : null;
                if (ytDlpVersion != null) {
                  ytDlpVersion.setText(version);
                }
              });
        });

    TextView changelog = findView(rootView, R.id.fragment_about_changelog);
    setupClickUrl(changelog, Constants.CHANGELOG_URL);

    // Love FrostWire button and social media icons
    Button loveFrostWireButton = findView(rootView, R.id.fragment_about_love_frostwire);
    setupClickUrl(loveFrostWireButton, Constants.FROSTWIRE_GIVE_URL + "plus-about");

    ImageButton facebookButton = findView(rootView, R.id.fragment_about_facebook_button);
    ImageButton twitterButton = findView(rootView, R.id.fragment_about_twitter_button);
    ImageButton githubButton = findView(rootView, R.id.fragment_about_github_button);
    ImageButton slackButton = findView(rootView, R.id.fragment_about_slack_button);

    String referrerParam = "?ref=android_about";
    setupClickUrl(facebookButton, Constants.SOCIAL_URL_FACEBOOK_PAGE + referrerParam);
    setupClickUrl(twitterButton, Constants.SOCIAL_URL_TWITTER_PAGE + referrerParam);
    setupClickUrl(githubButton, Constants.SOCIAL_URL_GITHUB_PAGE + referrerParam);
    setupClickUrl(slackButton, Constants.SOCIAL_URL_SLACK_PAGE + referrerParam);

    // Remaining elements including text content
    TextView supportFrostWire = findView(rootView, R.id.fragment_about_support_frostwire);
    ImageView supportFrostWireDivider =
        findView(rootView, R.id.fragment_about_support_frostwire_divider);
    TextView translateHelp = findView(rootView, R.id.fragment_about_translate);
    TextView contactUs = findView(rootView, R.id.fragment_about_contact_us);

    setupClickUrl(supportFrostWire, Constants.STICKERS_SHOP_URL);
    setupClickUrl(translateHelp, Constants.TRANSLATE_HELP_URL);
    setupClickUrl(contactUs, Constants.CONTACT_US_URL);
    TextView openSourceLicenses = findView(rootView, R.id.fragment_about_open_source_licenses);
    openSourceLicenses.setOnClickListener(v -> showOpenSourceLicenses());

    TextView content = findView(rootView, R.id.fragment_about_content);
    String aboutHtml = getAboutText();
    content.setText(Html.fromHtml(aboutHtml, Html.FROM_HTML_MODE_LEGACY));
    content.setMovementMethod(SafeLinkMovementMethod.getInstance());

    if (Constants.IS_GOOGLE_PLAY_DISTRIBUTION) {
      loveFrostWireButton.setVisibility(View.GONE);
      supportFrostWire.setVisibility(View.GONE);
      supportFrostWireDivider.setVisibility(View.GONE);
    }
  }

  /**
   * Shows the notices of the bundled third-party software in a scrollable dialog. The file is read
   * on the MISC handler thread and the dialog opens on the main thread.
   */
  private void showOpenSourceLicenses() {
    final android.content.Context context = requireContext().getApplicationContext();
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          String text;
          try {
            text = OpenSourceNotices.load(context.getAssets());
          } catch (java.io.IOException e) {
            text = e.getMessage();
          }
          final String notices = text;
          SystemUtils.postToUIThread(
              () -> {
                if (!isAdded()) {
                  return;
                }
                TextView body = new TextView(requireContext());
                body.setText(notices);
                body.setTypeface(android.graphics.Typeface.MONOSPACE);
                body.setTextSize(11f);
                body.setTextIsSelectable(true);
                int pad = (int) (16 * getResources().getDisplayMetrics().density);
                body.setPadding(pad, pad, pad, pad);
                android.widget.ScrollView scroll = new android.widget.ScrollView(requireContext());
                scroll.addView(body);
                new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                    .setTitle(R.string.open_source_licenses)
                    .setView(scroll)
                    .setPositiveButton(R.string.ok, null)
                    .show();
              });
        });
  }

  private String getAboutText() {
    try {
      InputStream raw = getResources().openRawResource(R.raw.about);
      return IOUtils.toString(raw, StandardCharsets.UTF_8);
    } catch (Throwable e) {
      return "";
    }
  }

  private static String jlibtorrentVersion() {
    try {
      StringBuilder sb = new StringBuilder();
      sb.append("jlibtorrent v").append(LibTorrent.jlibtorrentVersion());

      if (LibTorrent.hasArmNeonSupport()) {
        sb.append("(arm neon)");
      }

      return sb.toString();
    } catch (Throwable t) {
      MainApplication.recordBTEngineInitializationFailure(t);
      return "jlibtorrent unavailable";
    }
  }
}
