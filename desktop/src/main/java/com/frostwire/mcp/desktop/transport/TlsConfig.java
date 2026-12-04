package com.frostwire.mcp.desktop.transport;

/**
 * Settings for the TLS of the MCP HTTP endpoint: whether it is on, and where its certificate comes
 * from. A keystore path wins over auto generation; with TLS on and neither, starting fails.
 */
public class TlsConfig {
  private boolean enabled;
  private String keystorePath;
  private String keystorePassword;
  private boolean autoGenerateCert;

  /** Creates a configuration with TLS off, no keystore, and auto generation of a certificate on. */
  public TlsConfig() {
    this.enabled = false;
    this.autoGenerateCert = true;
  }

  /**
   * Creates a configuration with every field given.
   *
   * @param enabled whether to serve HTTPS
   * @param keystorePath path of a JKS keystore holding the server key, or null
   * @param keystorePassword password of the keystore and of its key, or null for an empty one
   * @param autoGenerateCert whether to generate a self-signed certificate when no keystore path is
   *     set
   */
  public TlsConfig(
      boolean enabled, String keystorePath, String keystorePassword, boolean autoGenerateCert) {
    this.enabled = enabled;
    this.keystorePath = keystorePath;
    this.keystorePassword = keystorePassword;
    this.autoGenerateCert = autoGenerateCert;
  }

  /** Returns whether the endpoint serves HTTPS instead of HTTP. */
  public boolean isEnabled() {
    return enabled;
  }

  /**
   * Turns HTTPS on or off for the next start of the server.
   *
   * @param enabled true to serve HTTPS
   */
  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  /** Returns the path of the JKS keystore, or null when none is configured. */
  public String getKeystorePath() {
    return keystorePath;
  }

  /**
   * Sets the JKS keystore to load the server key from.
   *
   * @param keystorePath the file path, or null or empty to use auto generation
   */
  public void setKeystorePath(String keystorePath) {
    this.keystorePath = keystorePath;
  }

  /** Returns the password of the keystore, or null when none was set. */
  public String getKeystorePassword() {
    return keystorePassword;
  }

  /**
   * Sets the password of the keystore and of its key.
   *
   * @param keystorePassword the password, or null for an empty one
   */
  public void setKeystorePassword(String keystorePassword) {
    this.keystorePassword = keystorePassword;
  }

  /** Returns whether a self-signed certificate is generated when no keystore path is configured. */
  public boolean isAutoGenerateCert() {
    return autoGenerateCert;
  }

  /**
   * Sets whether to generate a self-signed certificate when no keystore path is configured.
   *
   * @param autoGenerateCert true to generate one
   */
  public void setAutoGenerateCert(boolean autoGenerateCert) {
    this.autoGenerateCert = autoGenerateCert;
  }
}
