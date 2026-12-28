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

package com.frostwire.util;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import javax.net.ssl.*;

/**
 * Util class to provide SSL/TLS specific features.
 *
 * @author gubatron
 * @author aldenml
 */
public final class Ssl {
  private static final Logger LOG = Logger.getLogger(Ssl.class);
  private static final Pattern IPV4 = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}");
  private static final HostnameVerifier FW_HOSTNAME_VERIFIER = new FWHostnameVerifier();
  private static final X509TrustManager NULL_TRUST_MANAGER = new NullTrustManager();
  private static final SSLSocketFactory NULL_SOCKET_FACTORY = buildNullSSLSocketFactory();

  private Ssl() {}

  /**
   * Returns the hostname verifier of FrostWire's HTTP clients: the scraped search sites on its list
   * are accepted as they are, every other host must present a certificate that names it
   *
   * <p>The instance returned is always the same and it's thread safe.
   *
   * @return the hostname verifier.
   */
  public static HostnameVerifier fwHostnameVerifier() {
    return FW_HOSTNAME_VERIFIER;
  }

  /**
   * Returns a X509TrustManager instance that simply accepts all certificates as valid.
   *
   * <p>The instance returned is always the same and it's thread safe.
   *
   * @return the hostname verifier.
   */
  public static X509TrustManager nullTrustManager() {
    return NULL_TRUST_MANAGER;
  }

  /**
   * Returns a SSLSocketFactory instance that simply accepts all certificates as valid.
   *
   * <p>The instance returned is always the same and it's thread safe.
   *
   * @return the hostname verifier.
   */
  public static SSLSocketFactory nullSocketFactory() {
    return NULL_SOCKET_FACTORY;
  }

  private static SSLSocketFactory buildNullSSLSocketFactory() {
    try {
      SSLContext sc = SSLContext.getInstance("TLS");
      sc.init(null, new TrustManager[] {nullTrustManager()}, new SecureRandom());
      SSLSocketFactory d = sc.getSocketFactory();
      return new WrapSSLSocketFactory(d);
    } catch (Throwable e) {
      throw new RuntimeException(e);
    }
  }

  static final class FWHostnameVerifier implements HostnameVerifier {
    private static final String[] validDomains = {
      "api-v2.sndcdn.com",
      "api-v2.soundcloud.com",
      "api.frostclick.com",
      "apibay.org",
      "archive.org",
      "btdig.com",
      "bitsearch.eu",
      "blockstream.info",
      "cdninstagram.com",
      "clients1.google.com",
      "cloudflaressl.com",
      "dl.frostwire.com",
      "edgestatic.com",
      "fbcdn.net",
      "frostclick.com",
      "frostwire.com",
      "github.com",
      "objects.githubusercontent.com",
      "release-assets.githubusercontent.com",
      "google.com",
      "googleapis.com",
      "gstatic.com",
      "igcdn.com",
      "igsonar.com",
      "instagram.com",
      "i.ytimg.com",
      "knaben.org",
      "mempool.space",
      "nyaa.si",
      "pirate-bay.info",
      "piratebay.live",
      "pirateproxylive.org",
      "playback.media-streaming.soundcloud.cloud",
      "scontent.cdninstagram.com",
      "sndcdn.com",
      "sndcdn.com",
      "sni.cloudflaressl.com",
      "soundcloud.com",
      "static.frostclick.com",
      "static.frostwire.com",
      "thehiddenbay.com",
      "thepiratebay-unblocked.org",
      "thepiratebay.party",
      "thepiratebay.zone",
      "thepiratebay0.org",
      "thepiratebay10.org",
      "thepiratebay7.com",
      "torrent-paradise.ml",
      "torrents-csv.com",
      "torrentz2.nz",
      "tpb.party",
      "update.frostwire.com",
      "www.1377x.to",
      "www.frostwire.com",
      "www.pirate-bay.net",
      "youtu.be",
      "youtube.com",
      "yts-movie.cc",
      "yts.mx",
      "zoink.ch",
      "zooqle.com",
    };

    /** Fixed: a host added while running would lose its certificate checks. */
    private static final Set<String> validDomainsSet =
        Collections.unmodifiableSet(new HashSet<>(Arrays.asList(validDomains)));

    /**
     * The scraped search sites on the list are accepted as they are. Every other host, FrostWire's
     * own and the GitHub release hosts included, must present a certificate that names it (a
     * wildcard covers one label), as a browser requires; the trust manager has already checked its
     * chain against the platform trust store. Media links found by Telluride can be on any CDN, so
     * a host off the list is verified, not refused.
     */
    @Override
    public boolean verify(String s, SSLSession sslSession) {
      if (s == null || s.isEmpty()) {
        return false;
      }
      if (needsPlatformCheck(s)) {
        return certificateNamesHost(sslSession, s);
      }
      return true;
    }

    public static boolean hostnameIsValid(String hostname) {
      if (hostname == null || hostname.isEmpty()) {
        return false;
      }
      if (validDomainsSet.contains(hostname)) {
        return true;
      }
      // A subdomain ends with "." and the domain, so that "evil.com" does not match "com".
      for (String baseDomain : validDomainsSet) {
        if (hostname.endsWith("." + baseDomain)) {
          return true;
        }
      }
      return false;
    }
  }

  // SECURITY NOTE (C17): the lenient check below applies to the hosts on FWHostnameVerifier's fixed
  // list only: the scraped torrent search sites (TPB mirrors, Nyaa, etc.), which use self-signed or
  // expired certificates, and some media hosts. Every other host (see needsPlatformCheck) is
  // checked against the platform trust store and the host name in the certificate, like a browser
  // does: FrostWire's own hosts and the GitHub release hosts, so the update message and the
  // installer download cannot be tampered with in transit, and any CDN off the list that a video
  // comes from. Per-domain pinning for the scraped sites was considered and rejected because the
  // mirrors change too often.
  private static final class NullTrustManager extends X509ExtendedTrustManager {
    private final List<X509Certificate> acceptedCertificates = new CopyOnWriteArrayList<>();
    private final X509TrustManager platform = platformTrustManager();

    public X509Certificate[] getAcceptedIssuers() {
      return acceptedCertificates.toArray(new X509Certificate[0]);
    }

    public void checkClientTrusted(X509Certificate[] certs, String authType) {}

    public void checkClientTrusted(X509Certificate[] certs, String authType, Socket socket) {}

    public void checkClientTrusted(X509Certificate[] certs, String authType, SSLEngine engine) {}

    /** Without the peer's host name there is nothing to be lenient about: use the platform. */
    public void checkServerTrusted(X509Certificate[] certs, String authType)
        throws CertificateException {
      checkPlatform(certs, authType, null, null);
    }

    public void checkServerTrusted(X509Certificate[] certs, String authType, Socket socket)
        throws CertificateException {
      check(certs, authType, peerHost(socket), socket, null);
    }

    public void checkServerTrusted(X509Certificate[] certs, String authType, SSLEngine engine)
        throws CertificateException {
      check(certs, authType, engine == null ? null : peerHost(engine), null, engine);
    }

    private void check(
        X509Certificate[] certs, String authType, String host, Socket socket, SSLEngine engine)
        throws CertificateException {
      if (host == null || needsPlatformCheck(host)) {
        checkPlatform(certs, authType, socket, engine);
        return;
      }
      lenient(certs);
    }

    private void checkPlatform(
        X509Certificate[] certs, String authType, Socket socket, SSLEngine engine)
        throws CertificateException {
      if (platform == null || certs == null || certs.length == 0) {
        throw new CertificateException("no platform trust manager or no certificate");
      }
      if (platform instanceof X509ExtendedTrustManager ext) {
        if (socket != null) {
          ext.checkServerTrusted(certs, authType, socket);
          return;
        }
        if (engine != null) {
          ext.checkServerTrusted(certs, authType, engine);
          return;
        }
      }
      platform.checkServerTrusted(certs, authType);
    }

    private void lenient(X509Certificate[] certs) {
      if (certs != null && certs.length > 0) {
        X509Certificate cert = certs[0];
        String certHostName = cert.getSubjectX500Principal().getName();
        LOG.info("checkServerTrusted: Certificate issued to " + certHostName);

        if (FWHostnameVerifier.hostnameIsValid(certHostName)) {
          LOG.info("checkServerTrusted: Certificate matches valid domain " + certHostName);
          if (!acceptedCertificates.contains(cert)) {
            acceptedCertificates.add(cert);
          }
        }
      }
    }
  }

  private static String peerHost(Socket socket) {
    if (socket instanceof SSLSocket ssl) {
      SSLSession handshake = ssl.getHandshakeSession();
      if (handshake != null && handshake.getPeerHost() != null) {
        return handshake.getPeerHost();
      }
    }
    return null;
  }

  private static String peerHost(SSLEngine engine) {
    SSLSession handshake = engine.getHandshakeSession();
    if (handshake != null && handshake.getPeerHost() != null) {
      return handshake.getPeerHost();
    }
    return engine.getPeerHost();
  }

  private static X509TrustManager platformTrustManager() {
    try {
      TrustManagerFactory factory =
          TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
      factory.init((KeyStore) null);
      for (TrustManager tm : factory.getTrustManagers()) {
        if (tm instanceof X509TrustManager x509) {
          return x509;
        }
      }
    } catch (Throwable e) {
      LOG.warn("Could not load the platform trust store: " + e.getMessage());
    }
    return null;
  }

  /**
   * Whether a host gets the browser's checks (a chain trusted by the platform, a certificate that
   * names the host) instead of the lenient ones of the scraped search sites: FrostWire's own and
   * the GitHub release hosts, and every host that is not on the scraped-site list.
   *
   * @param host the host name, not null
   * @return true unless the host is a scraped search site
   */
  static boolean needsPlatformCheck(String host) {
    return isStrictHost(host) || !FWHostnameVerifier.hostnameIsValid(host);
  }

  /**
   * Whether the connection to this host is checked against the platform trust store and the host
   * name in the certificate, like any browser would: FrostWire's own hosts (updates, downloads, the
   * web sites and APIs) and the two GitHub hosts that serve release installers. Every other allowed
   * host is a scraped site, many of which use self-signed or expired certificates, and keeps the
   * lenient check.
   *
   * @param host the host name of the connection, may be null
   * @return true if the certificate must chain to a trusted root and name the host
   */
  static boolean isStrictHost(String host) {
    if (host == null) {
      return false;
    }
    String h = host.toLowerCase(Locale.ROOT);
    return h.equals("github.com")
        || h.equals("objects.githubusercontent.com")
        || h.equals("release-assets.githubusercontent.com")
        || h.equals("frostwire.com")
        || h.endsWith(".frostwire.com")
        || h.equals("frostclick.com")
        || h.endsWith(".frostclick.com");
  }

  private static boolean certificateNamesHost(SSLSession session, String host) {
    if (session == null) {
      return false;
    }
    try {
      java.security.cert.Certificate[] chain = session.getPeerCertificates();
      if (chain.length > 0 && chain[0] instanceof X509Certificate cert) {
        Collection<List<?>> names = cert.getSubjectAlternativeNames();
        return dnsNamesMatch(host, names) || ipAddressesMatch(host, names);
      }
    } catch (Exception e) {
      LOG.warn("certificateNamesHost: " + e.getMessage());
    }
    return false;
  }

  /**
   * Whether one of the DNS names of a certificate's subject alternative names covers the host, with
   * a wildcard standing for exactly the first label ({@code *.example.com} covers {@code
   * a.example.com}, not {@code example.com} or {@code a.b.example.com}).
   *
   * @param host the host name asked for
   * @param alternativeNames the result of {@code X509Certificate.getSubjectAlternativeNames()}, may
   *     be null
   * @return true if a DNS name matches
   */
  static boolean dnsNamesMatch(String host, Collection<List<?>> alternativeNames) {
    if (host == null || alternativeNames == null) {
      return false;
    }
    String h = host.toLowerCase(Locale.ROOT);
    for (List<?> entry : alternativeNames) {
      // type 2 is a dNSName
      if (entry.size() < 2 || !Integer.valueOf(2).equals(entry.get(0))) {
        continue;
      }
      String name = String.valueOf(entry.get(1)).toLowerCase(Locale.ROOT);
      if (name.equals(h)) {
        return true;
      }
      if (name.startsWith("*.") && name.length() > 3) {
        int dot = h.indexOf('.');
        if (dot > 0 && h.substring(dot).equals(name.substring(1))) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Whether the host is an IP address and one of the certificate's IP addresses. Never asks the
   * DNS: a host name is not looked up.
   *
   * @param host the host asked for, an IPv6 address with or without brackets
   * @param alternativeNames the result of {@code X509Certificate.getSubjectAlternativeNames()}, may
   *     be null
   * @return true if an IP address matches
   */
  static boolean ipAddressesMatch(String host, Collection<List<?>> alternativeNames) {
    if (host == null || alternativeNames == null) {
      return false;
    }
    boolean ipv6 = host.indexOf(':') >= 0;
    if (!ipv6 && !IPV4.matcher(host).matches()) {
      return false;
    }
    try {
      InetAddress address = InetAddress.getByName(host);
      for (List<?> entry : alternativeNames) {
        // type 7 is an iPAddress, always a literal
        if (entry.size() > 1
            && Integer.valueOf(7).equals(entry.get(0))
            && address.equals(InetAddress.getByName(String.valueOf(entry.get(1))))) {
          return true;
        }
      }
    } catch (IOException e) {
      LOG.warn("ipAddressesMatch: " + e.getMessage());
    }
    return false;
  }

  /**
   * This class is a trivial wrapper of a real SSLSocketFactory as a workaround to a bug in android
   */
  private static final class WrapSSLSocketFactory extends SSLSocketFactory {
    private final SSLSocketFactory d;

    WrapSSLSocketFactory(SSLSocketFactory d) {
      this.d = d;
    }

    @Override
    public Socket createSocket(String s, int i) throws IOException {
      return d.createSocket(s, i);
    }

    @Override
    public Socket createSocket(String s, int i, InetAddress inetAddress, int i1)
        throws IOException {
      return d.createSocket(s, i, inetAddress, i1);
    }

    @Override
    public Socket createSocket(InetAddress inetAddress, int i) throws IOException {
      return d.createSocket(inetAddress, i);
    }

    @Override
    public Socket createSocket(InetAddress inetAddress, int i, InetAddress inetAddress1, int i1)
        throws IOException {
      return d.createSocket(inetAddress, i, inetAddress1, i1);
    }

    @Override
    public String[] getDefaultCipherSuites() {
      return d.getDefaultCipherSuites();
    }

    @Override
    public String[] getSupportedCipherSuites() {
      return d.getSupportedCipherSuites();
    }

    @Override
    public Socket createSocket(Socket socket, String s, int i, boolean b) throws IOException {
      return d.createSocket(socket, s, i, b);
    }
  }
}
