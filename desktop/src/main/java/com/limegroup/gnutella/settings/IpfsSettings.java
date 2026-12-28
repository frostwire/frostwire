/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.settings;

import com.frostwire.ipfs.IpfsAddress;
import org.limewire.setting.BooleanSetting;
import org.limewire.setting.StringSetting;

/** Settings for working with an IPFS node the user already runs. Everything is off by default. */
public final class IpfsSettings extends LimeProps {
  private IpfsSettings() {}

  /** Whether IPFS web seeds are fetched through the gateway at {@link #GATEWAY_ADDRESS}. */
  public static final BooleanSetting USE_GATEWAY =
      FACTORY.createBooleanSetting("IPFS_USE_GATEWAY", false);

  /** The http or https address of the user's gateway. */
  public static final StringSetting GATEWAY_ADDRESS =
      FACTORY.createStringSetting("IPFS_GATEWAY_ADDRESS", IpfsAddress.DEFAULT_GATEWAY);

  /** Whether the user's gateway replaces the public ones for the files it has. */
  public static final BooleanSetting ONLY_LOCAL_GATEWAY =
      FACTORY.createBooleanSetting("IPFS_ONLY_LOCAL_GATEWAY", false);

  /** Whether finished downloads are added to the node at {@link #NODE_ADDRESS}: this is public. */
  public static final BooleanSetting ADD_TO_NODE =
      FACTORY.createBooleanSetting("IPFS_ADD_TO_NODE", false);

  /** The http or https address of the RPC interface of the user's node. */
  public static final StringSetting NODE_ADDRESS =
      FACTORY.createStringSetting("IPFS_NODE_ADDRESS", IpfsAddress.DEFAULT_RPC);
}
