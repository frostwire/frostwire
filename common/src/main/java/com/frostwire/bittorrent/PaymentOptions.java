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

import com.frostwire.util.Bencode;
import com.frostwire.util.StringUtils;
import com.frostwire.util.UrlUtils;
import java.util.HashMap;
import java.util.Map;

/**
 * The payment or donation information a torrent's publisher stores in the {@code paymentOptions}
 * dictionary of the torrent's info section: a Bitcoin URI and/or a PayPal URL, plus the name of the
 * item they are for (which is not serialized).
 *
 * @author gubatron
 * @author aldenml
 */
public class PaymentOptions implements Mappable<String, Map<String, String>> {
  /**
   * BitCoin URI, see BIP-0021 - https://github.com/bitcoin/bips/blob/master/bip-0021.mediawiki
   * bitcoinurn = "bitcoin:" bitcoinaddress [ "?" bitcoinparams ] bitcoinaddress = base58 *base58
   * Example: bitcoin:175tWpb8K1S7NmH4Zx6rewF9WQrcZv245W
   *
   * <p>To be serialized as dictionary in the .torrent as follows paymentOptions: { bitcoin:
   * "bitcoin:13hbpRfDT1HKmK4jejHgh7MM9W1NCPFT8v", paypalUrl: "https://frostwire.com/donate" }
   */
  public final String bitcoin;

  /**
   * The address of a payment page. In a torrent it is any text its publisher chose: open it only if
   * {@link #hasPaypalPage()}.
   */
  public final String paypalUrl;

  private String itemName;

  /** Creates an empty set of payment options. */
  public PaymentOptions() {
    bitcoin = null;
    paypalUrl = null;
  }

  /**
   * Creates payment options.
   *
   * @param bitcoin a BIP-21 {@code bitcoin:} URI, or {@code null}
   * @param paypal the PayPal URL, or {@code null}
   */
  public PaymentOptions(String bitcoin, String paypal) {
    this.bitcoin = bitcoin;
    this.paypalUrl = trim(paypal);
  }

  /**
   * Reads payment options from a decoded bencode dictionary. The map is expected to contain a
   * {@code paymentOptions} key whose value holds {@code bitcoin} and {@code paypalUrl}; when it
   * does not, both fields are {@code null}.
   *
   * @param paymentOptionsMap a map in the form {@link Bencode#decode} returns that holds the {@code
   *     paymentOptions} dictionary under that key
   */
  public PaymentOptions(Map<String, Object> paymentOptionsMap) {
    // Inner options that aren't a dictionary read as none; a non-string field as null.
    final Map<String, Object> dictionary =
        Bencode.asDictionary(paymentOptionsMap.get("paymentOptions"));
    if (dictionary != null) {
      this.bitcoin = Bencode.asString(dictionary.get("bitcoin"));
      this.paypalUrl = trim(Bencode.asString(dictionary.get("paypalUrl")));
    } else {
      this.bitcoin = null;
      this.paypalUrl = null;
    }
  }

  /**
   * Returns the form stored in the torrent: a map with the single key {@code paymentOptions} that
   * maps to the non-empty {@code bitcoin} and {@code paypalUrl} values, or an empty map when both
   * are missing.
   */
  public Map<String, Map<String, String>> asMap() {
    Map<String, String> innerMap = new HashMap<>();
    if (!StringUtils.isNullOrEmpty(bitcoin)) {
      innerMap.put("bitcoin", bitcoin);
    }
    if (!StringUtils.isNullOrEmpty(paypalUrl)) {
      innerMap.put("paypalUrl", paypalUrl);
    }
    Map<String, Map<String, String>> paymentOptions = new HashMap<>();
    if (!innerMap.isEmpty()) {
      paymentOptions.put("paymentOptions", innerMap);
    }
    return paymentOptions;
  }

  /**
   * Returns the name of the item these options are for (shown next to the payment buttons), or
   * {@code null} if none was set.
   */
  public String getItemName() {
    return itemName;
  }

  /**
   * Sets the name of the item these options are for. It is kept in memory only and is not written
   * by {@link #asMap()}.
   *
   * @param name the display name, may be {@code null}
   */
  public void setItemName(String name) {
    itemName = name;
  }

  /** Publishers paste it, often with a space at the end, and no browser is asked to open that. */
  private static String trim(String text) {
    return text == null ? null : text.trim();
  }

  /** Whether {@link #paypalUrl} is the address of a web page. */
  public boolean hasPaypalPage() {
    return UrlUtils.isWebAddress(paypalUrl);
  }

  /** Returns {@code true} when neither a Bitcoin URI nor a PayPal URL is set. */
  public boolean isEmpty() {
    return bitcoin == null && paypalUrl == null;
  }

  /** The payment methods FrostWire can offer for a torrent. */
  public enum PaymentMethod {
    /** Payment through a {@code bitcoin:} URI (see {@link #bitcoin}). */
    BITCOIN,
    /** Payment through a PayPal URL (see {@link #paypalUrl}). */
    PAYPAL
  }
}
