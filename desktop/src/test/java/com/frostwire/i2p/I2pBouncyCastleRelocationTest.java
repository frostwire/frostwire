/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import net.i2p.crypto.EncType;
import net.i2p.router.crypto.pqc.MLKEM;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * I2P 2.14.1's router jar bundles unsigned BouncyCastle classes for ML-KEM. They are relocated to
 * {@code net.i2p.shaded.org.bouncycastle} at build time (gradle/relocate-i2p-bouncycastle.gradle)
 * so they cannot clash with the signed bcprov/bcpkix jars.
 */
class I2pBouncyCastleRelocationTest {

  private static final String RELOCATED = "net.i2p.shaded.org.bouncycastle.";
  private static final String[] I2P_DIR_KEYS = {
    "i2p.dir.base", "i2p.dir.config", "i2p.dir.router", "i2p.dir.pid", "i2p.dir.log", "i2p.dir.app"
  };

  @Test
  void mlKemRoundTripsThroughI2pWithRelocatedClasses(@TempDir Path dir) throws Exception {
    // MLKEM.generateKeys() touches I2PAppContext.getGlobalContext(), which caches i2p.dir.config
    // for the lifetime of the JVM (falling back to user.dir, causing later Router.shutdown() calls
    // to write desktop/prngseed.rnd into the checkout). Point it at a temp directory first.
    Map<String, String> previous = new HashMap<>();
    String abs = dir.toAbsolutePath().toString();
    for (String key : I2P_DIR_KEYS) {
      previous.put(key, System.getProperty(key));
      System.setProperty(key, abs);
    }
    try {
      for (EncType type :
          new EncType[] {
            EncType.MLKEM512_X25519_INT, EncType.MLKEM768_X25519_INT, EncType.MLKEM1024_X25519_INT
          }) {
        byte[][] keys = MLKEM.generateKeys(type);
        byte[] publicKey = keys[0];
        byte[] privateKey = keys[1];
        byte[][] encaps = MLKEM.encaps(type, publicKey);
        byte[] cipherText = encaps[0];
        byte[] secret = encaps[1];
        assertNotNull(secret);
        assertArrayEquals(secret, MLKEM.decaps(type, cipherText, privateKey));
      }
    } finally {
      for (Map.Entry<String, String> entry : previous.entrySet()) {
        if (entry.getValue() == null) {
          System.clearProperty(entry.getKey());
        } else {
          System.setProperty(entry.getKey(), entry.getValue());
        }
      }
    }
  }

  @Test
  void bouncyCastleClassesUsedByI2pAreRelocated() throws Exception {
    Class<?> generator = Class.forName(RELOCATED + "pqc.crypto.mlkem.MLKEMKeyPairGenerator");
    assertTrue(generator.getName().startsWith(RELOCATED));
    // The original package must not hold the ML-KEM classes any more.
    assertFalse(classExists("org.bouncycastle.pqc.crypto.mlkem.MLKEMKeyPairGenerator"));
  }

  @Test
  void crossPackageClassesComeFromTheSignedBouncyCastleJar() throws Exception {
    Class<?> cryptoException = Class.forName("org.bouncycastle.crypto.CryptoException");
    assertNotNull(cryptoException.getProtectionDomain().getCodeSource());
    String location =
        cryptoException.getProtectionDomain().getCodeSource().getLocation().toString();
    assertTrue(location.contains("bc"), location);
    assertFalse(location.contains("router"), location);
  }

  private static boolean classExists(String name) {
    try {
      Class.forName(name);
      return true;
    } catch (ClassNotFoundException e) {
      return false;
    }
  }
}
