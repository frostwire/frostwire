/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.control;

import com.frostwire.search.relay.icebridge.IceBridgeConfig;
import com.frostwire.search.relay.icebridge.IceBridgeMetrics;
import com.frostwire.search.relay.icebridge.IceBridgeTokens;
import com.frostwire.search.relay.icebridge.peer.PeerRegistry;
import com.frostwire.search.relay.icebridge.udp.RudpSessionManager;
import com.frostwire.util.Logger;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.util.concurrent.DefaultThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * Local HTTP control server for an IceBridge servent.
 *
 * <p>Binds to {@link IceBridgeConfig#controlHttpPort()} on localhost only so only co-located
 * FrostWire processes can manage it.
 */
@SuppressWarnings("deprecation")
public final class ControlServer implements AutoCloseable {

  private static final Logger LOG = Logger.getLogger(ControlServer.class);
  private static final int MAX_CONTENT_LENGTH = 64 * 1024;

  private final PeerRegistry registry;
  private final IceBridgeMetrics metrics;
  private final IceBridgeConfig config;
  private final RudpSessionManager rudpSessionManager;
  private final InboundMessageQueue inboundQueue;
  private final IceBridgeTokens authTokens;
  private volatile CatalogFetcher catalogFetcher;
  private volatile TorrentFetcher torrentFetcher;
  private EventLoopGroup bossGroup;
  private EventLoopGroup workerGroup;
  private Channel channel;

  /**
   * Creates a server; nothing is bound until {@link #start()}.
   *
   * @param registry peer registry served by the API
   * @param metrics counters served by the API
   * @param config supplies the control port
   * @param rudpSessionManager used to send and probe over rUDP
   * @param inboundQueue holds payloads waiting for {@code /poll}
   * @param authTokens bearer tokens; null means load the config's token file
   */
  public ControlServer(
      PeerRegistry registry,
      IceBridgeMetrics metrics,
      IceBridgeConfig config,
      RudpSessionManager rudpSessionManager,
      InboundMessageQueue inboundQueue,
      IceBridgeTokens authTokens) {
    this.registry = registry;
    this.metrics = metrics;
    this.config = config;
    this.rudpSessionManager = rudpSessionManager;
    this.inboundQueue = inboundQueue;
    this.authTokens =
        (authTokens != null) ? authTokens : new IceBridgeTokens(config.authTokensFile());
  }

  /**
   * For compatibility. With file-based tokens this may return null. Prefer using the tokens object
   * for validation.
   */
  public String authToken() {
    return null;
  }

  /** Returns the token store that guards every endpoint except {@code /health}. */
  public IceBridgeTokens authTokens() {
    return authTokens;
  }

  /**
   * Install the catalog fetch hook used by {@code GET /catalog}. May be called after {@link
   * #start()}: each new connection reads the current value when its {@link ControlHandler} is
   * created.
   */
  public void setCatalogFetcher(CatalogFetcher catalogFetcher) {
    this.catalogFetcher = catalogFetcher;
  }

  /**
   * Install the torrent fetch hook used by {@code GET /torrent}. May be called after {@link
   * #start()}: each new connection reads the current value when its {@link ControlHandler} is
   * created.
   */
  public void setTorrentFetcher(TorrentFetcher torrentFetcher) {
    this.torrentFetcher = torrentFetcher;
  }

  /**
   * Binds the HTTP server to {@code 127.0.0.1} on the configured control port (0 picks a free one)
   * and starts accepting connections; request bodies are capped at 64 KiB.
   *
   * @throws InterruptedException if interrupted while binding
   */
  public void start() throws InterruptedException {
    // 0 binds a free port; port() reports it.
    int port = config.controlHttpPort();
    bossGroup = new NioEventLoopGroup(1, new DefaultThreadFactory("icebridge-control-boss"));
    workerGroup = new NioEventLoopGroup(0, new DefaultThreadFactory("icebridge-control-worker"));

    ServerBootstrap bootstrap = new ServerBootstrap();
    bootstrap
        .group(bossGroup, workerGroup)
        .channel(NioServerSocketChannel.class)
        .childOption(ChannelOption.SO_REUSEADDR, true)
        .childHandler(
            new ChannelInitializer<SocketChannel>() {
              @Override
              public void initChannel(SocketChannel ch) {
                ch.pipeline()
                    .addLast(new HttpServerCodec())
                    .addLast(new HttpObjectAggregator(MAX_CONTENT_LENGTH))
                    .addLast(
                        new ControlHandler(
                            registry,
                            metrics,
                            config,
                            rudpSessionManager,
                            inboundQueue,
                            authTokens,
                            catalogFetcher,
                            torrentFetcher));
              }
            });

    channel = bootstrap.bind("127.0.0.1", port).sync().channel();
    LOG.info("IceBridge control server listening on http://127.0.0.1:" + port());
  }

  /** Return the actual bound port (useful when {@code port} was 0). */
  public int port() {
    if (channel == null) {
      return config.controlHttpPort();
    }
    return ((java.net.InetSocketAddress) channel.localAddress()).getPort();
  }

  @Override
  public void close() {
    if (channel != null) {
      try {
        channel.close().awaitUninterruptibly(5, TimeUnit.SECONDS);
      } catch (Throwable ignored) {
      }
    }
    if (bossGroup != null) {
      bossGroup.shutdownGracefully(0, 500, TimeUnit.MILLISECONDS);
    }
    if (workerGroup != null) {
      workerGroup.shutdownGracefully(0, 500, TimeUnit.MILLISECONDS);
    }
    LOG.info("IceBridge control server stopped");
  }
}
