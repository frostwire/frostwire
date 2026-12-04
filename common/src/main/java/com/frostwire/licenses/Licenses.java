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

package com.frostwire.licenses;

import java.util.Arrays;
import java.util.List;

/**
 * Catalog of the licenses that search results and sources can declare.
 *
 * @author gubatron
 * @author aldenml
 */
public final class Licenses {
  /** Placeholder for a license that could not be determined; its URL is a web search. */
  public static final License UNKNOWN = new License("Unknown", "https://www.google.com/#q=license");

  /** Apache License 2.0. */
  public static final License APACHE =
      new License(
          "Apache License, Version 2.0", "https://www.apache.org/licenses/LICENSE-2.0.html");

  /** BSD 2-clause (FreeBSD) license. */
  public static final License BSD_2_CLAUSE =
      new License(
          "The FreeBSD Copyright License (BSD 2 Clause)",
          "http://www.freebsd.org/copyright/freebsd-license.html");

  /** BSD 3-clause license. */
  public static final License BSD_3_CLAUSE =
      new License(
          "The FreeBSD Copyright License (BSD 3 Clause)",
          "http://opensource.org/licenses/BSD-3-Clause");

  /** GNU General Public License version 3. */
  public static final License GPL3 =
      new License(
          "GNU General Public License Version 3 (GPL 3)", "https://www.gnu.org/licenses/gpl.html");

  /** GNU Lesser General Public License version 3. */
  public static final License LGPL =
      new License(
          "GNU Lesser General Public License Version 3 (LGPL 3)",
          "http://www.gnu.org/copyleft/lesser.html");

  /** The MIT license. */
  public static final License MIT =
      new License("The MIT License (MIT)", "http://opensource.org/licenses/MIT");

  /** Mozilla Public License 2.0. */
  public static final License MOZILLA =
      new License("Mozilla Public License (MPL 2.0)", "http://www.mozilla.org/MPL/2.0/");

  /** Common Development and Distribution License 1.0. */
  public static final License CDDL =
      new License(
          "Common Development and Distribution License (CDDL-1.0)",
          "http://opensource.org/licenses/CDDL-1.0");

  /** Eclipse Public License 1.0. */
  public static final License ECLIPSE =
      new License(
          "Eclipse Public License Version 1.0 (EPL-1.0)",
          "http://www.eclipse.org/legal/epl-v10.html");

  /** Creative Commons Attribution 4.0. */
  public static final License CC_BY_4 = CreativeCommonsLicense.standard("Attribution", "BY", "4.0");

  /** Creative Commons Attribution-ShareAlike 4.0. */
  public static final License CC_BY_SA_4 =
      CreativeCommonsLicense.standard("Attribution-ShareAlike", "BY-SA", "4.0");

  /** Creative Commons Attribution-NoDerivs 4.0. */
  public static final License CC_BY_ND_4 =
      CreativeCommonsLicense.standard("Attribution-NoDerivs", "BY-ND", "4.0");

  /** Creative Commons Attribution-NonCommercial 4.0. */
  public static final License CC_BY_NC_4 =
      CreativeCommonsLicense.standard("Attribution-NonCommercial", "BY-NC", "4.0");

  /** Creative Commons Attribution-NonCommercial-ShareAlike 4.0. */
  public static final License CC_BY_NC_SA_4 =
      CreativeCommonsLicense.standard("Attribution-NonCommercial-ShareAlike", "BY-NC-SA", "4.0");

  /** Creative Commons Attribution-NonCommercial-NoDerivs 4.0. */
  public static final License CC_BY_NC_ND_4 =
      CreativeCommonsLicense.standard("Attribution-NonCommercial-NoDerivs", "BY-NC-ND", "4.0");

  /** CC0 1.0 Universal public domain dedication. */
  public static final License PUBLIC_DOMAIN_CC0 =
      new CreativeCommonsLicense(
          "CC0 1.0 Universal Public Domain Dedication",
          "CC0 1.0",
          "http://creativecommons.org/publicdomain/zero/1.0/");

  /** Creative Commons Public Domain Mark 1.0. */
  public static final License PUBLIC_DOMAIN_MARK =
      new CreativeCommonsLicense(
          "Public Domain Mark 1.0",
          "Public Domain Mark 1.0",
          "http://creativecommons.org/publicdomain/mark/1.0/");

  private static final List<License> CREATIVE_COMMONS =
      Arrays.asList(
          CC_BY_4,
          CC_BY_SA_4,
          CC_BY_ND_4,
          CC_BY_NC_4,
          CC_BY_NC_SA_4,
          CC_BY_NC_ND_4,
          PUBLIC_DOMAIN_CC0,
          PUBLIC_DOMAIN_MARK);

  private Licenses() {}

  /**
   * Finds the Creative Commons license whose URL is contained in the given text (for example a
   * license link scraped from a page).
   *
   * @param url text that may contain a CC license URL; may be null
   * @return the matching license (the last match wins), or {@link #UNKNOWN} when null or nothing
   *     matches
   */
  public static License creativeCommonsByUrl(String url) {
    License lic = UNKNOWN;
    if (url != null) {
      for (License cc : CREATIVE_COMMONS) {
        if (url.contains(cc.getUrl())) {
          lic = cc;
        }
      }
    }
    return lic;
  }
}
