/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.util;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

/**
 * Keeps Google's libraries from connecting to Google Play Services on devices without Google's
 * services framework, such as Amazon's tablets (frostwire/frostwire#1756).
 *
 * <p>Play Services answers the connection there with a SecurityException, which Google's library
 * throws on the main thread, where nothing can catch it, and the app closes. Firebase Analytics
 * makes that connection even with its collection turned off. If the connection is refused, it just
 * finds Play Services missing, and Crashlytics, which doesn't need it, keeps reporting.
 */
public final class GooglePlayServices {

  static final String PACKAGE = "com.google.android.gms";

  /** The provider of Google's services framework that Play Services needs. */
  static final String GSERVICES_AUTHORITY = "com.google.android.gsf.gservices";

  private GooglePlayServices() {}

  /**
   * Whether the app may bind to {@code service}: always, unless it belongs to Google Play Services
   * and this device doesn't have what Play Services needs.
   */
  public static boolean mayBind(Context context, Intent service) {
    ComponentName component = service.getComponent();
    String target = component != null ? component.getPackageName() : service.getPackage();
    // Needs the provider in the manifest's <queries>, or Android 11+ hides it from us.
    return !PACKAGE.equals(target)
        || context.getPackageManager().resolveContentProvider(GSERVICES_AUTHORITY, 0) != null;
  }
}
