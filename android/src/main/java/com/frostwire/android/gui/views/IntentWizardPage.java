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
import android.content.Context;
import android.content.res.Resources;
import android.text.Html;
import android.util.AttributeSet;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.RelativeLayout;
import android.widget.TextView;
import com.frostwire.android.R;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.util.UIUtils;

/**
 * Last page of the first-run wizard: the user must accept the copyright notice and the terms of use
 * (with a link to them) to finish. The page is complete only while both check boxes are checked.
 * Finishing shows the social links dialog and then closes the hosting activity. It has no next
 * page.
 *
 * @author gubatron
 * @author aldenml
 */
public class IntentWizardPage extends RelativeLayout implements WizardPageView {
  private final CheckAcceptListener checkAcceptListener;
  private CheckBox checkCopyrightAccept;
  private CheckBox checkTOUAccept;
  private OnCompleteListener listener;

  /**
   * Constructor used by the layout inflater.
   *
   * @param context the context
   * @param attrs attributes from the layout XML
   */
  public IntentWizardPage(Context context, AttributeSet attrs) {
    super(context, attrs);
    this.checkAcceptListener = new CheckAcceptListener(this);
  }

  @Override
  public boolean hasPrevious() {
    return true;
  }

  @Override
  public boolean hasNext() {
    return false;
  }

  @Override
  public void load() {
    validate();
  }

  @Override
  public void finish() {
    UIUtils.showSocialLinksDialog(
        getContext(),
        true,
        dialog -> {
          if (getContext() instanceof Activity) {
            ((Activity) getContext()).finish();
          }
        },
        "wizard");
  }

  @Override
  public void setOnCompleteListener(OnCompleteListener listener) {
    this.listener = listener;
  }

  @Override
  protected void onFinishInflate() {
    super.onFinishInflate();
    View.inflate(getContext(), R.layout.view_intent_wizard_page, this);
    checkCopyrightAccept = findViewById(R.id.view_intent_wizard_page_check_accept_copyright);
    checkCopyrightAccept.setOnCheckedChangeListener(checkAcceptListener);
    checkTOUAccept = findViewById(R.id.view_intent_wizard_page_check_accept_tou);
    checkTOUAccept.setOnCheckedChangeListener(checkAcceptListener);
    Resources r = getResources();
    TextView tosTextView = findViewById(R.id.view_intent_wizard_page_text_tos);
    tosTextView.setMovementMethod(SafeLinkMovementMethod.getInstance());
    final String tou = r.getString(R.string.terms_of_use);
    String tosHtml = "<a href='" + Constants.TERMS_OF_USE_URL + "'>" + tou + "</a>";
    tosTextView.setText(Html.fromHtml(tosHtml, Html.FROM_HTML_MODE_LEGACY));
  }

  /**
   * Tells the {@link OnCompleteListener}, if any, whether the page is complete.
   *
   * @param complete true if both acceptances are checked
   */
  protected void onComplete(boolean complete) {
    if (listener != null) {
      listener.onComplete(this, complete);
    }
  }

  /** Put more complete/validation logic here. */
  private void validate() {
    onComplete(checkCopyrightAccept.isChecked() && checkTOUAccept.isChecked());
  }

  private static final class CheckAcceptListener extends ClickAdapter<IntentWizardPage> {
    CheckAcceptListener(IntentWizardPage owner) {
      super(owner);
    }

    @Override
    public void onCheckedChanged(
        IntentWizardPage owner, CompoundButton buttonView, boolean isChecked) {
      owner.validate();
    }
  }
}
