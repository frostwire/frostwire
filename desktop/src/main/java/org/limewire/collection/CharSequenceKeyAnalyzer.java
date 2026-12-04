package org.limewire.collection;

import org.limewire.collection.PatriciaTrie.KeyAnalyzer;

/**
 * Analyzes <code>CharSequence</code> keys with case sensitivity. With <code>CharSequenceKeyAnalyzer
 * </code> you can compare, check prefix, and determine the index of a bit.
 *
 * <p>A typical use case for a <code>CharSequenceKeyAnalyzer</code> is with a {@link PatriciaTrie}.
 *
 * <pre>
 * PatriciaTrie&lt;String, String&gt; trie = new PatriciaTrie&lt;String, String&gt;(new CharSequenceKeyAnalyzer());
 *
 * trie.put("Lime", "Lime");
 * trie.put("LimeWire", "LimeWire");
 * trie.put("LimeRadio", "LimeRadio");
 * trie.put("Lax", "Lax");
 * trie.put("Lake", "Lake");
 * trie.put("Lovely", "Lovely");
 *
 * System.out.println(trie.select("Lo"));
 * System.out.println(trie.select("Lime"));
 *
 * System.out.println(trie.getPrefixedBy("La").toString());
 *
 * Output:
 * Lovely
 * Lime
 * {Lake=Lake, Lax=Lax}
 *
 * </pre>
 */
public class CharSequenceKeyAnalyzer implements KeyAnalyzer<CharSequence> {
  private static final int[] BITS = createIntBitMask(16);

  private static int[] createIntBitMask(int bitCount) {
    int[] bits = new int[bitCount];
    for (int i = 0; i < bitCount; i++) {
      bits[i] = 1 << (bitCount - i - 1);
    }
    return bits;
  }

  /** Returns the length of the key in bits: 16 per {@code char}, 0 for a null key. */
  public int length(CharSequence key) {
    return (key != null ? key.length() * 16 : 0);
  }

  /**
   * Returns the index of the first bit, counted from the start of {@code key}'s compared range,
   * where the two ranges differ; characters beyond a range's end count as zero. Offsets and lengths
   * are in bits and must be multiples of 16.
   *
   * @param key the key being inserted or searched @param keyOff bit offset in {@code key} where the
   *     comparison starts @param keyLength number of bits of {@code key} to compare @param found
   *     the key found in the trie, may be null (treated as all zero) @param foundOff bit offset in
   *     {@code found} where the comparison starts @param foundKeyLength number of bits of {@code
   *     found} to compare @return the differing bit index, {@link KeyAnalyzer#NULL_BIT_KEY} if
   *     every compared bit of both is zero, or {@link KeyAnalyzer#EQUAL_BIT_KEY} if the ranges are
   *     identical @throws IllegalArgumentException if an offset or length is not a multiple of 16
   */
  public int bitIndex(
      CharSequence key,
      int keyOff,
      int keyLength,
      CharSequence found,
      int foundOff,
      int foundKeyLength) {
    boolean allNull = true;
    if (keyOff % 16 != 0 || foundOff % 16 != 0 || keyLength % 16 != 0 || foundKeyLength % 16 != 0)
      throw new IllegalArgumentException("offsets & lengths must be at character boundaries");
    int off1 = keyOff / 16;
    int off2 = foundOff / 16;
    int len1 = keyLength / 16 + off1;
    int len2 = foundKeyLength / 16 + off2;
    int length = Math.max(len1, len2);
    // Look at each character, and if they're different
    // then figure out which bit makes the difference
    // and return it.
    char k = 0, f = 0;
    for (int i = 0; i < length; i++) {
      int kOff = i + off1;
      int fOff = i + off2;
      if (kOff >= len1) k = 0;
      else k = key.charAt(kOff);
      if (found == null || fOff >= len2) f = 0;
      else f = found.charAt(fOff);
      if (k != f) {
        int x = k ^ f;
        return i * 16 + (Integer.numberOfLeadingZeros(x) - 16);
      }
      if (k != 0) allNull = false;
    }
    if (allNull) {
      return KeyAnalyzer.NULL_BIT_KEY;
    }
    return KeyAnalyzer.EQUAL_BIT_KEY;
  }

  /**
   * Returns whether the bit at {@code bitIndex} is set, most significant bit of each char first;
   * false for a null key or an index at or beyond {@code keyLength}.
   *
   * @param key the key to inspect, may be null @param keyLength the key's length in bits @param
   *     bitIndex the 0-based bit index
   */
  public boolean isBitSet(CharSequence key, int keyLength, int bitIndex) {
    if (key == null || bitIndex >= keyLength) {
      return false;
    }
    int index = bitIndex / BITS.length;
    int bit = bitIndex - index * BITS.length;
    return (key.charAt(index) & BITS[bit]) != 0;
  }

  /**
   * Compares the two sequences case-sensitively, by {@code String.compareTo} of their string forms.
   */
  public int compare(CharSequence o1, CharSequence o2) {
    return o1.toString().compareTo(o2.toString());
  }

  /** Returns 16, the number of bits of a {@code char}. */
  public int bitsPerElement() {
    return 16;
  }

  /**
   * Returns whether the characters {@code prefix[offset/16, length/16)} are a prefix of {@code
   * key}.
   *
   * @param prefix the sequence holding the prefix characters @param offset bit offset of the prefix
   *     start, a multiple of 16 @param length bit position of the prefix end in {@code prefix} (not
   *     a count), a multiple of 16 @param key the key to test @throws IllegalArgumentException if
   *     offset or length is not a multiple of 16
   */
  public boolean isPrefix(CharSequence prefix, int offset, int length, CharSequence key) {
    if (offset % 16 != 0 || length % 16 != 0)
      throw new IllegalArgumentException("Cannot determine prefix outside of character boundaries");
    String s1 = prefix.subSequence(offset / 16, length / 16).toString();
    String s2 = key.toString();
    return s2.startsWith(s1);
  }
}
