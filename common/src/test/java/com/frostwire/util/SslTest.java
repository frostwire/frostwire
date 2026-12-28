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

package com.frostwire.util;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStream;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.HostnameVerifier;
import org.junit.jupiter.api.Test;

/**
 * Test class to verify that the SSL hostname verifier doesn't throw ConcurrentModificationException
 * when multiple threads access it concurrently.
 */
public class SslTest {

  @Test
  public void testHostnameVerifierNoConcurrentModificationException() throws InterruptedException {
    HostnameVerifier verifier = Ssl.fwHostnameVerifier();

    int numThreads = 10;
    int operationsPerThread = 100;
    ExecutorService executor = Executors.newFixedThreadPool(numThreads);
    CountDownLatch latch = new CountDownLatch(numThreads * operationsPerThread);
    AtomicInteger errorCount = new AtomicInteger(0);

    // Test concurrent access to verify method
    for (int i = 0; i < numThreads; i++) {
      final int threadId = i;
      executor.submit(
          () -> {
            for (int j = 0; j < operationsPerThread; j++) {
              try {
                // Test with subdomains of a site on the list
                String hostname = "subdomain" + threadId + "_" + j + ".apibay.org";
                verifier.verify(hostname, null);
              } catch (Exception e) {
                if (e.getMessage() != null && e.getMessage().contains("ConcurrentModification")) {
                  errorCount.incrementAndGet();
                }
                e.printStackTrace();
              } finally {
                latch.countDown();
              }
            }
          });
    }

    // Wait for all operations to complete
    assertTrue(latch.await(30, TimeUnit.SECONDS), "Operations timed out");
    executor.shutdown();
    executor.awaitTermination(10, TimeUnit.SECONDS);

    // Verify no ConcurrentModificationException occurred
    assertEquals(
        0,
        errorCount.get(),
        "ConcurrentModificationException occurred " + errorCount.get() + " times");
  }

  @Test
  public void testHostnameIsValidNoConcurrentModificationException() throws InterruptedException {
    int numThreads = 10;
    int operationsPerThread = 100;
    ExecutorService executor = Executors.newFixedThreadPool(numThreads);
    CountDownLatch latch = new CountDownLatch(numThreads * operationsPerThread);
    AtomicInteger errorCount = new AtomicInteger(0);

    // Test concurrent access to hostnameIsValid method
    for (int i = 0; i < numThreads; i++) {
      final int threadId = i;
      executor.submit(
          () -> {
            for (int j = 0; j < operationsPerThread; j++) {
              try {
                // Test with subdomains of a site on the list
                String hostname = "subdomain" + threadId + "_" + j + ".apibay.org";
                // Access through reflection or direct call if available
                Ssl.fwHostnameVerifier().verify(hostname, null);
              } catch (Exception e) {
                if (e.getMessage() != null && e.getMessage().contains("ConcurrentModification")) {
                  errorCount.incrementAndGet();
                }
                e.printStackTrace();
              } finally {
                latch.countDown();
              }
            }
          });
    }

    // Wait for all operations to complete
    assertTrue(latch.await(30, TimeUnit.SECONDS), "Operations timed out");
    executor.shutdown();
    executor.awaitTermination(10, TimeUnit.SECONDS);

    // Verify no ConcurrentModificationException occurred
    assertEquals(
        0,
        errorCount.get(),
        "ConcurrentModificationException occurred " + errorCount.get() + " times");
  }

  /** Only scraped search sites get the lenient check: these all have valid certificates. */
  @Test
  void mediaAndServiceHostsNeedAValidCertificate() {
    for (String host :
        new String[] {
          "playback.media-streaming.soundcloud.cloud",
          "api-v2.soundcloud.com",
          "cf-media.sndcdn.com",
          "ia800100.us.archive.org",
          "scontent.cdninstagram.com",
          "www.instagram.com",
          "video.xx.fbcdn.net",
          "i.ytimg.com",
          "www.youtube.com",
          "youtu.be",
          "storage.googleapis.com",
          "www.gstatic.com",
          "sni.cloudflaressl.com",
          "blockstream.info",
          "mempool.space"
        }) {
      assertTrue(Ssl.needsPlatformCheck(host), host);
      assertFalse(Ssl.fwHostnameVerifier().verify(host, null), host);
    }
    assertFalse(Ssl.needsPlatformCheck("apibay.org"));
  }

  @Test
  public void testBasicHostnameVerification() {
    HostnameVerifier verifier = Ssl.fwHostnameVerifier();

    // Test with a known valid domain (the verifier itself needs a session for FrostWire's own
    // hosts)
    assertTrue(Ssl.FWHostnameVerifier.hostnameIsValid("frostwire.com"));
    assertTrue(Ssl.FWHostnameVerifier.hostnameIsValid("www.frostwire.com"));

    // Test with an invalid domain (not in the list)
    assertFalse(verifier.verify("notinlist.example", null));
  }

  @Test
  public void testSubdomainRecognition() {
    HostnameVerifier verifier = Ssl.fwHostnameVerifier();

    assertTrue(verifier.verify("apibay.org", null));
    assertTrue(verifier.verify("sub.apibay.org", null));
    assertTrue(verifier.verify("sub.apibay.org", null));
    assertFalse(verifier.verify("notapibay.org", null));
  }

  @Test
  public void strictHostsAreOurOwnAndTheGithubReleaseHosts() {
    for (String h :
        new String[] {
          "update.frostwire.com",
          "dl.frostwire.com",
          "www.frostwire.com",
          "frostwire.com",
          "api.frostclick.com",
          "GitHub.com",
          "objects.githubusercontent.com",
          "release-assets.githubusercontent.com"
        }) {
      assertTrue(Ssl.isStrictHost(h), h);
    }
    for (String h :
        new String[] {
          null,
          "apibay.org",
          "evil.github.io",
          "raw.githubusercontent.com",
          "frostwire.com.evil.org",
          "notfrostwire.com",
          "gist.github.com"
        }) {
      assertFalse(Ssl.isStrictHost(h), String.valueOf(h));
    }
  }

  @Test
  public void githubPagesAndUserContentAreNoLongerAllowed() {
    assertTrue(Ssl.FWHostnameVerifier.hostnameIsValid("github.com"));
    assertTrue(Ssl.FWHostnameVerifier.hostnameIsValid("release-assets.githubusercontent.com"));
    assertFalse(Ssl.FWHostnameVerifier.hostnameIsValid("evil.github.io"));
    assertFalse(Ssl.FWHostnameVerifier.hostnameIsValid("raw.githubusercontent.com"));
  }

  @Test
  public void dnsNamesMatchHonorsTheSingleLabelWildcard() {
    List<List<?>> names = List.of(List.of(2, "*.example.com"), List.of(2, "example.org"));
    assertTrue(Ssl.dnsNamesMatch("a.example.com", names));
    assertTrue(Ssl.dnsNamesMatch("EXAMPLE.org", names));
    assertFalse(Ssl.dnsNamesMatch("example.com", names));
    assertFalse(Ssl.dnsNamesMatch("a.b.example.com", names));
    assertFalse(Ssl.dnsNamesMatch("evil.com", names));
    // an IP address entry (type 7) is not a DNS name
    assertFalse(Ssl.dnsNamesMatch("1.2.3.4", List.of(List.of(7, "1.2.3.4"))));
    assertFalse(Ssl.dnsNamesMatch("a.example.com", null));
  }

  @Test
  public void anIpAddressMatchesOnlyTheAddressesOfTheCertificate() {
    List<List<?>> names =
        List.of(List.of(2, "203.0.113.9"), List.of(7, "203.0.113.5"), List.of(7, "2001:db8::1"));
    assertTrue(Ssl.ipAddressesMatch("203.0.113.5", names));
    assertTrue(Ssl.ipAddressesMatch("2001:db8:0:0:0:0:0:1", names));
    assertTrue(Ssl.ipAddressesMatch("[2001:db8::1]", names));
    assertFalse(Ssl.ipAddressesMatch("203.0.113.9", names), "named as a DNS name only");
    assertFalse(Ssl.ipAddressesMatch("203.0.113.6", names));
    assertFalse(Ssl.ipAddressesMatch("localhost", List.of(List.of(7, "127.0.0.1"))));
    assertFalse(Ssl.ipAddressesMatch("999.0.113.5", names));
    assertFalse(Ssl.ipAddressesMatch("203.0.113.5", null));
    assertFalse(Ssl.ipAddressesMatch(null, names));
  }

  /** A video served from an address, whose certificate has it as an IP address. */
  @Test
  public void theVerifierAcceptsACertificateForAnIpAddress() throws Exception {
    X509Certificate cert = certificate("/ip-address-test.crt");
    HostnameVerifier verifier = Ssl.fwHostnameVerifier();
    assertTrue(verifier.verify("203.0.113.5", sessionWith(cert)));
    assertTrue(verifier.verify("2001:db8::1", sessionWith(cert)));
    assertFalse(verifier.verify("203.0.113.6", sessionWith(cert)));
  }

  @Test
  public void aStrictHostWithoutASessionIsRejectedByTheVerifier() {
    assertFalse(Ssl.fwHostnameVerifier().verify("update.frostwire.com", null));
  }

  /** A self-signed certificate is refused for a strict host and tolerated for a scraped site. */
  @Test
  public void selfSignedCertificatesAreOnlyAcceptedForScrapedSites() throws Exception {
    X509Certificate selfSigned;
    try (InputStream in = SslTest.class.getResourceAsStream("/self-signed-test.crt")) {
      assertNotNull(in, "test certificate resource");
      selfSigned =
          (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
    }
    javax.net.ssl.X509ExtendedTrustManager tm =
        (javax.net.ssl.X509ExtendedTrustManager) Ssl.nullTrustManager();
    X509Certificate[] chain = {selfSigned};
    for (String strict : Arrays.asList("update.frostwire.com", "github.com")) {
      javax.net.ssl.SSLEngine engine = engineFor(strict);
      assertThrows(
          java.security.cert.CertificateException.class,
          () -> tm.checkServerTrusted(chain, "RSA", engine),
          strict);
    }
    tm.checkServerTrusted(chain, "RSA", engineFor("apibay.org"));
    // no host name known: the platform decides
    assertThrows(
        java.security.cert.CertificateException.class, () -> tm.checkServerTrusted(chain, "RSA"));
  }

  /**
   * A video's direct link can be on any CDN (Telluride finds them on many sites), so a host that is
   * not on the scraped-site list is checked like a browser does instead of being refused: its
   * certificate must name it (wildcards for one label) and, in the trust manager, chain to the
   * platform's trusted roots. Before, such hosts were refused even with a valid certificate
   * ("Hostname ip396432298.ahcdn.com not verified" for a certificate of *.ahcdn.com).
   */
  @Test
  public void aHostOffTheListIsVerifiedLikeABrowserInsteadOfRefused() throws Exception {
    X509Certificate wildcard = certificate("/wildcard-cdn-test.crt");
    HostnameVerifier verifier = Ssl.fwHostnameVerifier();
    assertFalse(Ssl.FWHostnameVerifier.hostnameIsValid("ip396432298.cdn.example.test"));

    assertTrue(verifier.verify("ip396432298.cdn.example.test", sessionWith(wildcard)));
    assertTrue(verifier.verify("cdn.example.test", sessionWith(wildcard)));
    // the certificate must name the host: one label for the wildcard, nothing else
    assertFalse(verifier.verify("a.b.cdn.example.test", sessionWith(wildcard)));
    assertFalse(verifier.verify("cdn.example.org", sessionWith(wildcard)));
    // no certificate, no trust
    assertFalse(verifier.verify("ip396432298.cdn.example.test", null));
    // and checking it does not put the host on the scraped-site list
    assertFalse(Ssl.FWHostnameVerifier.hostnameIsValid("ip396432298.cdn.example.test"));
  }

  /** Off the list, the certificate chain must be trusted by the platform: no self-signed ones. */
  @Test
  public void aHostOffTheListGetsNoLenientCertificateCheck() throws Exception {
    javax.net.ssl.X509ExtendedTrustManager tm =
        (javax.net.ssl.X509ExtendedTrustManager) Ssl.nullTrustManager();
    X509Certificate[] chain = {certificate("/wildcard-cdn-test.crt")};
    javax.net.ssl.SSLEngine engine = engineFor("ip396432298.cdn.example.test");
    assertThrows(
        java.security.cert.CertificateException.class,
        () -> tm.checkServerTrusted(chain, "RSA", engine));
    // the scraped sites keep their lenient check
    tm.checkServerTrusted(chain, "RSA", engineFor("apibay.org"));
  }

  private static X509Certificate certificate(String resource) throws Exception {
    try (InputStream in = SslTest.class.getResourceAsStream(resource)) {
      assertNotNull(in, resource);
      return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
    }
  }

  /** An SSLSession whose only answer is the peer's certificate chain. */
  private static javax.net.ssl.SSLSession sessionWith(X509Certificate cert) {
    return (javax.net.ssl.SSLSession)
        java.lang.reflect.Proxy.newProxyInstance(
            SslTest.class.getClassLoader(),
            new Class<?>[] {javax.net.ssl.SSLSession.class},
            (proxy, method, args) -> {
              if (method.getName().equals("getPeerCertificates")) {
                return new java.security.cert.Certificate[] {cert};
              }
              throw new UnsupportedOperationException(method.getName());
            });
  }

  private static javax.net.ssl.SSLEngine engineFor(String host) throws Exception {
    javax.net.ssl.SSLContext ctx = javax.net.ssl.SSLContext.getInstance("TLS");
    ctx.init(null, null, null);
    return ctx.createSSLEngine(host, 443);
  }
}
