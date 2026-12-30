/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.commons.io;

import java.io.*;
import java.net.*;
import java.nio.charset.Charset;
import org.apache.commons.io.output.StringBuilderWriter;

/** What FrostWire uses of the IOUtils of Apache Commons IO 2.4: closing, reading and copying. */
public class IOUtils {

  private static final int EOF = -1;

  /** The default buffer size ({@value}) to use for {@link #copyLarge(Reader, Writer)} */
  private static final int DEFAULT_BUFFER_SIZE = 1024 * 4;

  /** Instances should NOT be constructed in standard programming. */
  public IOUtils() {
    super();
  }

  /**
   * Unconditionally close an <code>Reader</code>.
   *
   * <p>Equivalent to {@link Reader#close()}, except any exceptions will be ignored. This is
   * typically used in finally blocks.
   *
   * <p>Example code:
   *
   * <pre>
   *   char[] data = new char[1024];
   *   Reader in = null;
   *   try {
   *       in = new FileReader("foo.txt");
   *       in.read(data);
   *       in.close(); //close errors are handled
   *   } catch (Exception e) {
   *       // error handling
   *   } finally {
   *       IOUtils.closeQuietly(in);
   *   }
   * </pre>
   *
   * @param input the Reader to close, may be null or already closed
   */
  public static void closeQuietly(Reader input) {
    closeQuietly((Closeable) input);
  }

  /**
   * Unconditionally close an <code>InputStream</code>.
   *
   * <p>Equivalent to {@link InputStream#close()}, except any exceptions will be ignored. This is
   * typically used in finally blocks.
   *
   * <p>Example code:
   *
   * <pre>
   *   byte[] data = new byte[1024];
   *   InputStream in = null;
   *   try {
   *       in = new FileInputStream("foo.txt");
   *       in.read(data);
   *       in.close(); //close errors are handled
   *   } catch (Exception e) {
   *       // error handling
   *   } finally {
   *       IOUtils.closeQuietly(in);
   *   }
   * </pre>
   *
   * @param input the InputStream to close, may be null or already closed
   */
  public static void closeQuietly(InputStream input) {
    closeQuietly((Closeable) input);
  }

  /**
   * Unconditionally close an <code>OutputStream</code>.
   *
   * <p>Equivalent to {@link OutputStream#close()}, except any exceptions will be ignored. This is
   * typically used in finally blocks.
   *
   * <p>Example code:
   *
   * <pre>
   * byte[] data = "Hello, World".getBytes();
   *
   * OutputStream out = null;
   * try {
   *     out = new FileOutputStream("foo.txt");
   *     out.write(data);
   *     out.close(); //close errors are handled
   * } catch (IOException e) {
   *     // error handling
   * } finally {
   *     IOUtils.closeQuietly(out);
   * }
   * </pre>
   *
   * @param output the OutputStream to close, may be null or already closed
   */
  public static void closeQuietly(OutputStream output) {
    closeQuietly((Closeable) output);
  }

  /**
   * Unconditionally close a <code>Closeable</code>.
   *
   * <p>Equivalent to {@link Closeable#close()}, except any exceptions will be ignored. This is
   * typically used in finally blocks.
   *
   * <p>Example code:
   *
   * <pre>
   *   Closeable closeable = null;
   *   try {
   *       closeable = new FileReader("foo.txt");
   *       // process closeable
   *       closeable.close();
   *   } catch (Exception e) {
   *       // error handling
   *   } finally {
   *       IOUtils.closeQuietly(closeable);
   *   }
   * </pre>
   *
   * @param closeable the object to close, may be null or already closed
   * @since 2.0
   */
  public static void closeQuietly(Closeable closeable) {
    try {
      if (closeable != null) {
        closeable.close();
      }
    } catch (IOException ioe) {
      // ignore
    }
  }

  /**
   * Unconditionally close a <code>Socket</code>.
   *
   * <p>Equivalent to {@link Socket#close()}, except any exceptions will be ignored. This is
   * typically used in finally blocks.
   *
   * <p>Example code:
   *
   * <pre>
   *   Socket socket = null;
   *   try {
   *       socket = new Socket("http://www.foo.com/", 80);
   *       // process socket
   *       socket.close();
   *   } catch (Exception e) {
   *       // error handling
   *   } finally {
   *       IOUtils.closeQuietly(socket);
   *   }
   * </pre>
   *
   * @param sock the Socket to close, may be null or already closed
   * @since 2.0
   */
  public static void closeQuietly(Socket sock) {
    if (sock != null) {
      try {
        sock.close();
      } catch (IOException ioe) {
        // ignored
      }
    }
  }

  /**
   * Get contents of an <code>InputStream</code> as a <code>byte[]</code>. Use this method instead
   * of <code>toByteArray(InputStream)</code> when <code>InputStream</code> size is known.
   * <b>NOTE:</b> the method checks that the length can safely be cast to an int without truncation
   * before using {@link IOUtils#toByteArray(java.io.InputStream, int)} to read into the byte array.
   * (Arrays can have no more than Integer.MAX_VALUE entries anyway)
   *
   * @param input the <code>InputStream</code> to read from
   * @param size the size of <code>InputStream</code>
   * @return the requested byte array
   * @throws IOException if an I/O error occurs or <code>InputStream</code> size differ from
   *     parameter size
   * @throws IllegalArgumentException if size is less than zero or size is greater than
   *     Integer.MAX_VALUE
   * @see IOUtils#toByteArray(java.io.InputStream, int)
   * @since 2.1
   */
  public static byte[] toByteArray(InputStream input, long size) throws IOException {
    if (size > Integer.MAX_VALUE) {
      throw new IllegalArgumentException("Size cannot be greater than Integer max value: " + size);
    }
    return toByteArray(input, (int) size);
  }

  /**
   * Get the contents of an <code>InputStream</code> as a <code>byte[]</code>. Use this method
   * instead of <code>toByteArray(InputStream)</code> when <code>InputStream</code> size is known
   *
   * @param input the <code>InputStream</code> to read from
   * @param size the size of <code>InputStream</code>
   * @return the requested byte array
   * @throws IOException if an I/O error occurs or <code>InputStream</code> size differ from
   *     parameter size
   * @throws IllegalArgumentException if size is less than zero
   * @since 2.1
   */
  public static byte[] toByteArray(InputStream input, int size) throws IOException {
    if (size < 0) {
      throw new IllegalArgumentException("Size must be equal or greater than zero: " + size);
    }
    if (size == 0) {
      return new byte[0];
    }
    byte[] data = new byte[size];
    int offset = 0;
    int readed;
    while (offset < size && (readed = input.read(data, offset, size - offset)) != EOF) {
      offset += readed;
    }
    if (offset != size) {
      throw new IOException("Unexpected readed size. current: " + offset + ", excepted: " + size);
    }
    return data;
  }

  /**
   * Get the contents of an <code>InputStream</code> as a String using the specified character
   * encoding.
   *
   * <p>This method buffers the input internally, so there is no need to use a <code>
   * BufferedInputStream</code>.
   *
   * @param input the <code>InputStream</code> to read from
   * @param encoding the encoding to use, null means platform default
   * @return the requested String
   * @throws NullPointerException if the input is null
   * @throws IOException if an I/O error occurs
   * @since 2.3
   */
  public static String toString(InputStream input, Charset encoding) throws IOException {
    StringBuilderWriter sw = new StringBuilderWriter();
    copy(input, sw, encoding);
    return sw.toString();
  }

  /**
   * Copy bytes from an <code>InputStream</code> to chars on a <code>Writer</code> using the
   * specified character encoding.
   *
   * <p>This method buffers the input internally, so there is no need to use a <code>
   * BufferedInputStream</code>.
   *
   * <p>This method uses {@link InputStreamReader}.
   *
   * @param input the <code>InputStream</code> to read from
   * @param output the <code>Writer</code> to write to
   * @param encoding the encoding to use, null means platform default
   * @throws NullPointerException if the input or output is null
   * @throws IOException if an I/O error occurs
   * @since 2.3
   */
  public static void copy(InputStream input, Writer output, Charset encoding) throws IOException {
    InputStreamReader in = new InputStreamReader(input, Charsets.toCharset(encoding));
    copy(in, output);
  }

  // copy from Reader
  // -----------------------------------------------------------------------

  /**
   * Copy chars from a <code>Reader</code> to a <code>Writer</code>.
   *
   * <p>This method buffers the input internally, so there is no need to use a <code>BufferedReader
   * </code>.
   *
   * <p>Large streams (over 2GB) will return a chars copied value of <code>-1</code> after the copy
   * has completed since the correct number of chars cannot be returned as an int. For large streams
   * use the <code>copyLarge(Reader, Writer)</code> method.
   *
   * @param input the <code>Reader</code> to read from
   * @param output the <code>Writer</code> to write to
   * @return the number of characters copied, or -1 if &gt; Integer.MAX_VALUE
   * @throws NullPointerException if the input or output is null
   * @throws IOException if an I/O error occurs
   * @since 1.1
   */
  public static int copy(Reader input, Writer output) throws IOException {
    long count = copyLarge(input, output);
    if (count > Integer.MAX_VALUE) {
      return -1;
    }
    return (int) count;
  }

  /**
   * Copy chars from a large (over 2GB) <code>Reader</code> to a <code>Writer</code>.
   *
   * <p>This method buffers the input internally, so there is no need to use a <code>BufferedReader
   * </code>.
   *
   * <p>The buffer size is given by {@link #DEFAULT_BUFFER_SIZE}.
   *
   * @param input the <code>Reader</code> to read from
   * @param output the <code>Writer</code> to write to
   * @return the number of characters copied
   * @throws NullPointerException if the input or output is null
   * @throws IOException if an I/O error occurs
   * @since 1.3
   */
  public static long copyLarge(Reader input, Writer output) throws IOException {
    return copyLarge(input, output, new char[DEFAULT_BUFFER_SIZE]);
  }

  /**
   * Copy chars from a large (over 2GB) <code>Reader</code> to a <code>Writer</code>.
   *
   * <p>This method uses the provided buffer, so there is no need to use a <code>BufferedReader
   * </code>.
   *
   * @param input the <code>Reader</code> to read from
   * @param output the <code>Writer</code> to write to
   * @param buffer the buffer to be used for the copy
   * @return the number of characters copied
   * @throws NullPointerException if the input or output is null
   * @throws IOException if an I/O error occurs
   * @since 2.2
   */
  public static long copyLarge(Reader input, Writer output, char[] buffer) throws IOException {
    long count = 0;
    int n = 0;
    while (EOF != (n = input.read(buffer))) {
      output.write(buffer, 0, n);
      count += n;
    }
    return count;
  }
}
