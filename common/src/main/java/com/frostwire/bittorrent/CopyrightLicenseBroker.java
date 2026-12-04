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

package com.frostwire.bittorrent;

import com.frostwire.licenses.License;
import com.frostwire.licenses.Licenses;
import com.frostwire.util.Bencode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The license a torrent's publisher declares in the {@code license} dictionary of the torrent's
 * info section, together with the attribution (title, author, URL) the license asks for. The
 * dictionary holds one key naming the category ({@code creative-commons}, {@code open-source} or
 * {@code public-domain}) whose value carries {@code licenseUrl}, {@code attributionTitle}, {@code
 * attributionAuthor} and {@code attributionUrl}.
 *
 * @author gubatron
 * @author aldenml
 */
public class CopyrightLicenseBroker implements Mappable<String, Map<String, String>> {
  private static final List<String> validLicenseUrls;
  private static final Map<String, License> urlToLicense;

  static {
    validLicenseUrls = new ArrayList<>();
    validLicenseUrls.add(Licenses.CC_BY_4.getUrl());
    validLicenseUrls.add(Licenses.CC_BY_SA_4.getUrl());
    validLicenseUrls.add(Licenses.CC_BY_ND_4.getUrl());
    validLicenseUrls.add(Licenses.CC_BY_NC_4.getUrl());
    validLicenseUrls.add(Licenses.CC_BY_NC_SA_4.getUrl());
    validLicenseUrls.add(Licenses.CC_BY_NC_ND_4.getUrl());
    urlToLicense = new HashMap<>();
    urlToLicense.put(Licenses.CC_BY_4.getUrl(), Licenses.CC_BY_4);
    urlToLicense.put(Licenses.CC_BY_SA_4.getUrl(), Licenses.CC_BY_SA_4);
    urlToLicense.put(Licenses.CC_BY_ND_4.getUrl(), Licenses.CC_BY_ND_4);
    urlToLicense.put(Licenses.CC_BY_NC_4.getUrl(), Licenses.CC_BY_NC_4);
    urlToLicense.put(Licenses.CC_BY_NC_SA_4.getUrl(), Licenses.CC_BY_NC_SA_4);
    urlToLicense.put(Licenses.CC_BY_NC_ND_4.getUrl(), Licenses.CC_BY_NC_ND_4);
    urlToLicense.put(Licenses.APACHE.getUrl(), Licenses.APACHE);
    urlToLicense.put(Licenses.BSD_2_CLAUSE.getUrl(), Licenses.BSD_2_CLAUSE);
    urlToLicense.put(Licenses.BSD_3_CLAUSE.getUrl(), Licenses.BSD_3_CLAUSE);
    urlToLicense.put(Licenses.GPL3.getUrl(), Licenses.GPL3);
    urlToLicense.put(Licenses.LGPL.getUrl(), Licenses.LGPL);
    urlToLicense.put(Licenses.MIT.getUrl(), Licenses.MIT);
    urlToLicense.put(Licenses.MOZILLA.getUrl(), Licenses.MOZILLA);
    urlToLicense.put(Licenses.CDDL.getUrl(), Licenses.CDDL);
    urlToLicense.put(Licenses.ECLIPSE.getUrl(), Licenses.ECLIPSE);
    urlToLicense.put(Licenses.PUBLIC_DOMAIN_MARK.getUrl(), Licenses.PUBLIC_DOMAIN_MARK);
    urlToLicense.put(Licenses.PUBLIC_DOMAIN_CC0.getUrl(), Licenses.PUBLIC_DOMAIN_CC0);
  }

  private final LicenseCategory licenseCategory;

  /**
   * The resolved license, or {@code null} when the category is {@code NoLicense} or the declared
   * URL is unknown.
   */
  public final License license;

  private final String attributionTitle;
  private final String attributionAuthor;
  private final String attributionUrl;

  /**
   * Builds a Creative Commons 4.0 license from its three modifiers. Combinations that are not valid
   * are resolved the way {@link #getCreativeCommonsLicenseUrl(boolean, boolean, boolean)} does.
   *
   * @param shareAlike whether derivatives must carry the same license (SA)
   * @param nonCommercial whether commercial use is forbidden (NC)
   * @param noDerivatives whether derivatives are forbidden (ND)
   * @param attributionTitle title of the work
   * @param attributionAuthor author to credit
   * @param attributionURL URL of the work or of the author
   * @throws IllegalArgumentException if the resulting license URL is not a known Creative Commons
   *     4.0 license
   */
  @SuppressWarnings("unused")
  public CopyrightLicenseBroker(
      boolean shareAlike,
      boolean nonCommercial,
      boolean noDerivatives,
      String attributionTitle,
      String attributionAuthor,
      String attributionURL) {
    licenseCategory = LicenseCategory.CreativeCommons;
    final String licenseUrl =
        getCreativeCommonsLicenseUrl(shareAlike, nonCommercial, noDerivatives);
    if (!isInvalidLicense(licenseUrl)) {
      this.license = urlToLicense.get(licenseUrl);
      this.attributionTitle = attributionTitle;
      this.attributionAuthor = attributionAuthor;
      this.attributionUrl = attributionURL;
    } else {
      throw new IllegalArgumentException("The given license string is invalid.");
    }
  }

  /**
   * Deserialization constructor
   *
   * @param map a torrent's {@code license} dictionary, in the form {@link Bencode#decode} returns
   */
  public CopyrightLicenseBroker(Map<String, Object> map) {
    if (map.containsKey("creative-commons")) {
      licenseCategory = LicenseCategory.CreativeCommons;
    } else if (map.containsKey("open-source")) {
      licenseCategory = LicenseCategory.OpenSource;
    } else if (map.containsKey("public-domain")) {
      licenseCategory = LicenseCategory.PublicDomain;
    } else {
      licenseCategory = LicenseCategory.NoLicense;
    }
    if (licenseCategory != LicenseCategory.NoLicense) {
      // A category that isn't a dictionary has no fields; a missing or non-string field is null.
      Map<String, Object> innerMap = Bencode.asDictionary(map.get(licenseCategory.toString()));
      if (innerMap == null) {
        innerMap = Collections.emptyMap();
      }
      String licenseUrl = Bencode.asString(innerMap.get("licenseUrl"));
      this.license = licenseAt(licenseUrl);
      this.attributionTitle = Bencode.asString(innerMap.get("attributionTitle"));
      this.attributionAuthor = Bencode.asString(innerMap.get("attributionAuthor"));
      this.attributionUrl = Bencode.asString(innerMap.get("attributionUrl"));
    } else {
      this.license = null;
      this.attributionTitle = null;
      this.attributionAuthor = null;
      this.attributionUrl = null;
    }
  }

  /**
   * Builds a broker from an already resolved license.
   *
   * @param category the license family
   * @param license the license, may be {@code null} for {@link LicenseCategory#NoLicense}
   * @param title title of the work
   * @param author author to credit
   * @param attributionUrl URL of the work or of the author
   */
  public CopyrightLicenseBroker(
      LicenseCategory category,
      License license,
      String title,
      String author,
      String attributionUrl) {
    licenseCategory = category;
    this.license = license;
    this.attributionTitle = title;
    this.attributionAuthor = author;
    this.attributionUrl = attributionUrl;
  }

  /**
   * The license whose URL is {@code url}, or null. Torrents made before the Creative Commons URLs
   * moved to https name the http ones.
   */
  private static License licenseAt(String url) {
    License license = urlToLicense.get(url);
    if (license == null && url != null && url.startsWith("http://creativecommons.org/")) {
      license = urlToLicense.get("https://" + url.substring("http://".length()));
    }
    return license;
  }

  private static boolean isInvalidLicense(String licenseStr) {
    return licenseStr == null || licenseStr.isEmpty() || !validLicenseUrls.contains(licenseStr);
  }

  /**
   * This method makes sure you input a valid license, even if you make a mistake combining these
   * parameters
   */
  public static String getCreativeCommonsLicenseUrl(
      boolean shareAlike, boolean nonCommercial, boolean noDerivatives) {
    if (nonCommercial && shareAlike) {
      noDerivatives = false;
    } else if (nonCommercial && noDerivatives) {
      shareAlike = false;
    } else if (shareAlike) {
      noDerivatives = false;
    }
    String licenseShortCode =
        "by-"
            + (nonCommercial ? "nc-" : "")
            + (shareAlike ? "sa" : "")
            + (noDerivatives ? "-nd" : "");
    licenseShortCode = licenseShortCode.replace("--", "-");
    if (licenseShortCode.endsWith("-")) {
      licenseShortCode = licenseShortCode.substring(0, licenseShortCode.length() - 1);
    }
    return "https://creativecommons.org/licenses/" + licenseShortCode + "/" + "4.0" + "/";
  }

  /**
   * Returns the form stored in the torrent: a one entry map from the category name (for example
   * {@code creative-commons}) to a map with {@code licenseUrl}, {@code attributionTitle}, {@code
   * attributionAuthor} and {@code attributionUrl}. Fails with a {@code NullPointerException} when
   * the broker has no license.
   */
  public Map<String, Map<String, String>> asMap() {
    Map<String, Map<String, String>> container = new HashMap<String, Map<String, String>>();
    Map<String, String> innerMap = new HashMap<String, String>();
    innerMap.put("licenseUrl", this.license.getUrl());
    innerMap.put("attributionTitle", this.attributionTitle);
    innerMap.put("attributionAuthor", this.attributionAuthor);
    innerMap.put("attributionUrl", this.attributionUrl);
    container.put(licenseCategory.toString(), innerMap);
    return container;
  }

  /**
   * Returns the human readable name of the license, or {@code null} when there is no license or its
   * URL is not a known one.
   */
  public String getLicenseName() {
    return license != null ? license.getName() : null;
  }

  /**
   * The license families a torrent can declare. Each constant's string form is the key used in the
   * torrent's {@code license} dictionary.
   */
  public enum LicenseCategory {
    /** A Creative Commons license (key {@code creative-commons}). */
    CreativeCommons("creative-commons"),
    /** An open source software license such as Apache, MIT or GPL (key {@code open-source}). */
    OpenSource("open-source"),
    /** A public domain dedication, the Public Domain Mark or CC0 (key {@code public-domain}). */
    PublicDomain("public-domain"),
    /** The torrent declares no license (key {@code no-license}). */
    NoLicense("no-license");
    private String name;

    LicenseCategory(String stringName) {
      name = stringName;
    }

    @Override
    public String toString() {
      return name;
    }
  }
}
