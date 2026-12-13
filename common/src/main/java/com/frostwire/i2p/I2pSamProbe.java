/*
 *     Created by Angel Leon (@gubatron)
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

package com.frostwire.i2p;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Checks, without touching the engine, whether an I2P router answers on its SAM bridge: the one
 * door FrostWire uses to reach a router it did not start (and the engine's cheap liveness check of
 * any router, built-in or not). Shared by desktop and Android. It connects, says SAM's HELLO and
 * reads the answer, so it tells apart "nothing listens there", "something else answers there" and
 * "the router's SAM bridge is up". Blocking: call it off the UI thread.
 */
public final class I2pSamProbe {
  /** The Java I2P router's console port: it answers even while its SAM bridge is switched off. */
  static final int CONSOLE_PORT = 7657;

  /** What the probe found. */
  public enum Outcome {
    /** A SAM bridge answered the HELLO. */
    SAM_OK,
    /** Nothing listens on the address, but the router's console does: SAM is switched off. */
    SAM_OFF_CONSOLE_UP,
    /** Nothing listens on the address. */
    CLOSED,
    /** Something listens there but it does not speak SAM. */
    NOT_SAM,
    /** The address did not answer in time or could not be reached. */
    UNREACHABLE
  }

  /**
   * The result of one probe.
   *
   * @param outcome what was found
   * @param samVersion the SAM version the router answered with, only for {@link Outcome#SAM_OK}
   */
  public record Result(Outcome outcome, String samVersion) {
    /** Whether the router is ready for FrostWire. */
    public boolean ok() {
      return outcome == Outcome.SAM_OK;
    }
  }

  private I2pSamProbe() {}

  /**
   * Probes a SAM bridge.
   *
   * @param host the router's address
   * @param port the SAM port, 7656 on a stock router
   * @param timeoutMillis how long to wait for the connection and for the answer
   * @return what was found, never null
   */
  public static Result probe(String host, int port, int timeoutMillis) {
    return probe(host, port, CONSOLE_PORT, timeoutMillis);
  }

  /**
   * Probes a SAM bridge, looking for a router console on {@code consolePort} when nothing listens.
   *
   * @param host the router's address
   * @param port the SAM port
   * @param consolePort the port of the router's console, checked only on loopback addresses
   * @param timeoutMillis how long to wait for the connection and for the answer
   * @return what was found, never null
   */
  public static Result probe(String host, int port, int consolePort, int timeoutMillis) {
    try (Socket socket = new Socket()) {
      socket.connect(new InetSocketAddress(host, port), timeoutMillis);
      socket.setSoTimeout(timeoutMillis);
      OutputStream out = socket.getOutputStream();
      out.write("HELLO VERSION MIN=3.0 MAX=3.3\n".getBytes(StandardCharsets.US_ASCII));
      out.flush();
      BufferedReader in =
          new BufferedReader(
              new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
      String line = in.readLine();
      if (line != null && line.startsWith("HELLO REPLY") && line.contains("RESULT=OK")) {
        return new Result(Outcome.SAM_OK, field(line, "VERSION"));
      }
      return new Result(Outcome.NOT_SAM, "");
    } catch (java.net.ConnectException e) {
      return new Result(
          isLocal(host) && listens(host, consolePort, timeoutMillis)
              ? Outcome.SAM_OFF_CONSOLE_UP
              : Outcome.CLOSED,
          "");
    } catch (java.net.SocketTimeoutException e) {
      // It connected but never answered the HELLO: not a SAM bridge; a connect timeout is the same
      // exception type, and means the address is not reachable.
      return new Result(
          e.getMessage() != null && e.getMessage().contains("connect")
              ? Outcome.UNREACHABLE
              : Outcome.NOT_SAM,
          "");
    } catch (IOException e) {
      return new Result(Outcome.UNREACHABLE, "");
    }
  }

  private static String field(String line, String name) {
    for (String part : line.split(" ")) {
      if (part.startsWith(name + "=")) {
        return part.substring(name.length() + 1);
      }
    }
    return "";
  }

  private static boolean isLocal(String host) {
    try {
      return InetAddress.getByName(host).isLoopbackAddress();
    } catch (IOException e) {
      return false;
    }
  }

  private static boolean listens(String host, int port, int timeoutMillis) {
    try (Socket socket = new Socket()) {
      socket.connect(new InetSocketAddress(host, port), timeoutMillis);
      return true;
    } catch (IOException e) {
      return false;
    }
  }
}
