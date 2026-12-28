/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.ipfs;

import com.frostwire.util.UrlUtils;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * Adds files to an IPFS node through Kubo's RPC interface ({@code POST /api/v0/add}). The files are
 * streamed from the disk and pinned; a folder keeps its structure. Whatever is added this way is
 * published: anyone can get it from the node.
 */
public final class IpfsNode {
  private static final String ADD = "/api/v0/add?pin=true&progress=false";
  private static final int BUFFER_SIZE = 64 * 1024;

  /** The node hashes and stores what it gets before it answers: a slow disk needs a while. */
  private static final long STALL_MS = 10 * 60_000;

  /** How often an upload in course asks whether it is still allowed. */
  private static final long ALLOWED_CHECK_MS = 5_000;

  private final IpfsAddress address;
  private final long stallMs;
  private final long allowedCheckMs;

  /**
   * Creates a client of the node whose RPC interface is at the given address.
   *
   * @param address the address of the RPC interface
   */
  public IpfsNode(IpfsAddress address) {
    this(address, STALL_MS, ALLOWED_CHECK_MS);
  }

  IpfsNode(IpfsAddress address, long stallMs, long allowedCheckMs) {
    this.address = address;
    this.stallMs = stallMs;
    this.allowedCheckMs = allowedCheckMs;
  }

  /**
   * A file to add.
   *
   * @param path its path in IPFS, with {@code /} between folders, not escaped
   * @param file where it is on the disk: its real path ({@link java.nio.file.Path#toRealPath}), as
   *     a file reached through a link is not added
   * @param size the size it must have; a file of another size is not added
   */
  public record Source(String path, File file, long size) {}

  /**
   * Adds one file, or one folder with everything given for it. Blocks until the node has it all,
   * which can take hours: only on a thread of its own. The bytes the files have on the disk are
   * sent; only their sizes are checked.
   *
   * @param sources a single file without folders in its path, or files that share their top folder
   * @param allowed asked right before and after connecting, every few seconds, and before the end
   *     of the upload is sent; when it answers false the upload is cut short, and the node adds
   *     nothing
   * @return the CID of the file or of the top folder
   * @throws IOException if the node can't be reached, refuses, redirects, or fails; if a file is
   *     missing or has another size; or if {@code allowed} answered false
   * @throws IllegalArgumentException if the sources don't share one top folder
   */
  public String add(List<Source> sources, BooleanSupplier allowed) throws IOException {
    List<Entry> entries = entries(sources);
    String root = entries.get(0).names[0];
    for (Source source : sources) {
      checkSize(source, Files.size(source.file().toPath()));
    }
    Permission permission = new Permission(allowed);
    permission.check();
    String boundary = "frostwire-" + UUID.randomUUID();
    Result result = new Result(root);
    IpfsHttp.Answer answer =
        IpfsHttp.post(
            address,
            ADD,
            "multipart/form-data; boundary=" + boundary,
            permission::check,
            out -> writeParts(entries, boundary, permission, out),
            stallMs,
            maxAnswer(entries),
            result::line);
    return result.cid(answer);
  }

  /** A line of JSON for each file and folder at most, with room for the escapes in their names. */
  private static long maxAnswer(List<Entry> entries) {
    long max = 1024 * 1024;
    for (Entry entry : entries) {
      max += entry.names.length * (1024L + 6L * entry.source.path().length());
    }
    return max;
  }

  /** Whether the upload may go on, looked at every few seconds and not at every read. */
  private final class Permission {
    private final BooleanSupplier allowed;
    private long lastCheck;

    Permission(BooleanSupplier allowed) {
      this.allowed = allowed;
    }

    void check() throws IOException {
      if (!allowed.getAsBoolean()) {
        throw new IOException("no longer allowed");
      }
      lastCheck = System.nanoTime();
    }

    void checkSometimes() throws IOException {
      if (System.nanoTime() - lastCheck >= TimeUnit.MILLISECONDS.toNanos(allowedCheckMs)) {
        check();
      }
    }
  }

  private static void checkSize(Source source, long size) throws IOException {
    if (size != source.size()) {
      throw new IOException("a file has " + size + " bytes, not " + source.size());
    }
  }

  /** A source with its path split, ordered so that each folder's files are together. */
  private static final class Entry implements Comparable<Entry> {
    final String[] names;
    final Source source;

    Entry(Source source) {
      this.names = source.path().split("/");
      this.source = source;
    }

    @Override
    public int compareTo(Entry other) {
      int common = sharedFolders(other);
      return common < names.length && common < other.names.length
          ? names[common].compareTo(other.names[common])
          : names.length - other.names.length;
    }

    int sharedFolders(Entry other) {
      int shared = 0;
      while (shared < names.length
          && shared < other.names.length
          && names[shared].equals(other.names[shared])) {
        shared++;
      }
      return shared;
    }
  }

  private static List<Entry> entries(List<Source> sources) {
    List<Entry> entries = new ArrayList<>(sources.size());
    for (Source source : sources) {
      Entry entry = new Entry(source);
      if (!entries.isEmpty()
          && (entry.names.length < 2 || !entry.names[0].equals(entries.get(0).names[0]))) {
        throw new IllegalArgumentException("not in the same folder: " + source.path());
      }
      entries.add(entry);
    }
    if (entries.isEmpty()) {
      throw new IllegalArgumentException("nothing to add");
    }
    // A node refuses a folder that shows up twice, and torrents can list files in any order
    entries.sort(null);
    return entries;
  }

  private static void writeParts(
      List<Entry> entries, String boundary, Permission permission, OutputStream out)
      throws IOException {
    byte[] buffer = new byte[BUFFER_SIZE];
    Entry previous = null;
    for (Entry entry : entries) {
      int folders = entry.names.length - 1;
      for (int i = previous == null ? 0 : entry.sharedFolders(previous); i < folders; i++) {
        partHead(entry.names, i + 1, "application/x-directory", boundary, out);
        ascii("\r\n", out);
      }
      partHead(entry.names, entry.names.length, "application/octet-stream", boundary, out);
      copy(entry.source, permission, buffer, out);
      ascii("\r\n", out);
      previous = entry;
    }
    permission.check();
    ascii("--" + boundary + "--\r\n", out);
  }

  private static void partHead(
      String[] names, int depth, String type, String boundary, OutputStream out)
      throws IOException {
    StringBuilder path = new StringBuilder();
    for (int i = 0; i < depth; i++) {
      path.append(i == 0 ? "" : "%2F").append(UrlUtils.encode(names[i]));
    }
    ascii(
        "--"
            + boundary
            + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
            + path
            + "\"\r\nContent-Type: "
            + type
            + "\r\n\r\n",
        out);
  }

  /** Sends exactly the bytes the source must have, or fails. */
  private static void copy(Source source, Permission permission, byte[] buffer, OutputStream out)
      throws IOException {
    Path path = source.file().toPath();
    if (!path.toRealPath().equals(path)) {
      throw new IOException("a file is reached through a link");
    }
    try (FileChannel file =
        FileChannel.open(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
      checkSize(source, file.size());
      InputStream in = Channels.newInputStream(file);
      long left = source.size();
      while (left > 0) {
        int read = in.read(buffer, 0, (int) Math.min(buffer.length, left));
        if (read < 0) {
          throw new IOException("a file became shorter");
        }
        permission.checkSometimes();
        out.write(buffer, 0, read);
        left -= read;
      }
    }
  }

  private static void ascii(String text, OutputStream out) throws IOException {
    out.write(text.getBytes(StandardCharsets.US_ASCII));
  }

  /** Follows the node's answer: a JSON line for each file and folder, the top one last. */
  private static final class Result {
    private final String root;
    private String cid;
    private boolean failed;

    Result(String root) {
      this.root = root;
    }

    void line(String line) {
      if (line.isEmpty()) {
        return;
      }
      JsonObject json = parse(line);
      String hash = json == null ? null : text(json.get("Hash"));
      failed |= hash == null; // a line with the reason, instead of a file's
      cid = json != null && root.equals(text(json.get("Name"))) ? hash : null;
    }

    private static JsonObject parse(String line) {
      try {
        JsonElement element = JsonParser.parseString(line);
        return element.isJsonObject() ? element.getAsJsonObject() : null;
      } catch (JsonParseException e) {
        return null;
      }
    }

    private static String text(JsonElement value) {
      return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
    }

    String cid(IpfsHttp.Answer answer) throws IOException {
      if (answer.status() != 200) {
        throw new IOException("the IPFS node answered " + answer.status());
      }
      if (failed || answer.header("x-stream-error") != null) {
        throw new IOException("the IPFS node failed to add the files");
      }
      if (!IpfsCid.isValid(cid)) {
        throw new IOException("the IPFS node didn't say the CID");
      }
      return cid;
    }
  }
}
