package software.sava.core.accounts.vanity;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.HashMap;
import java.util.TreeMap;

/// Tells from an address's 32 bytes whether its Base58 form begins and ends as a search asks,
/// without encoding them. A derived address costs one SHA-256 to make and about thirty of them to
/// encode, so a search that encodes every candidate spends its time encoding.
///
/// An address is a number, and the addresses that begin with given characters are ranges of it,
/// one for each length the encoding can have. Base58 writes a leading zero byte as a `1` before
/// the number's digits, so the ranges are kept by the count of those bytes. The characters an
/// address ends with are its remainder by a power of 58.
final class AddressMatcher {

  private static final String ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
  private static final int ADDRESS_LENGTH = 32;
  private static final BigInteger MAX_ADDRESS = BigInteger.ONE.shiftLeft(Byte.SIZE * ADDRESS_LENGTH).subtract(BigInteger.ONE);
  private static final TreeMap<BigInteger, BigInteger> NO_RANGES = new TreeMap<>();
  private static final BigInteger[] SCALES = new BigInteger[45];

  static {
    SCALES[0] = BigInteger.ONE;
    for (int i = 1; i < SCALES.length; ++i) {
      SCALES[i] = SCALES[i - 1].multiply(BigInteger.valueOf(ALPHABET.length()));
    }
  }

  /// An all-`1` prefix matches any address with at least this many leading zero bytes.
  private final int zeroBytesThatBegin;
  /// By count of leading zero bytes, the ranges of addresses that begin with a variant, in order:
  /// the first address of each and the last.
  private final byte[][][] firsts;
  private final byte[][][] lasts;
  private final long modulus;
  /// 256 to the power of each byte's place, modulo [#modulus].
  private final long[] placeValues;
  /// The remainders that end with a variant, in order.
  private final long[] endings;

  private AddressMatcher(final int zeroBytesThatBegin,
                         final byte[][][] firsts,
                         final byte[][][] lasts,
                         final long modulus,
                         final long[] placeValues,
                         final long[] endings) {
    this.zeroBytesThatBegin = zeroBytesThatBegin;
    this.firsts = firsts;
    this.lasts = lasts;
    this.modulus = modulus;
    this.placeValues = placeValues;
    this.endings = endings;
  }

  /// @throws IllegalArgumentException if a subsequence is not one [Subsequence#create] made: the
  ///                                  variants of another cannot be read
  static AddressMatcher create(final Subsequence beginsWith, final Subsequence endsWith) {
    int zeroBytesThatBegin = Integer.MAX_VALUE;
    byte[][][] firsts = null;
    byte[][][] lasts = null;
    if (beginsWith != null) {
      final int length = beginsWith.length();
      final var ranges = new HashMap<Integer, TreeMap<BigInteger, BigInteger>>();
      for (final long mask : masks(beginsWith)) {
        final char[] variant = variant(mask, length);
        int ones = 0;
        while (ones < length && variant[ones] == ALPHABET.charAt(0)) {
          ++ones;
        }
        if (ones == length) {
          zeroBytesThatBegin = length;
        } else {
          final var digits = number(variant, ones);
          // The least address with this many leading zero bytes. No power of 58 is a power of
          // two, so 256 times it has as many characters as the greatest such address.
          final var least = BigInteger.ONE.shiftLeft(Byte.SIZE * (ADDRESS_LENGTH - 1 - ones));
          for (int characters = characters(least); characters <= characters(least.shiftLeft(Byte.SIZE)); ++characters) {
            final var scale = SCALES[characters - (length - ones)];
            final var first = digits.multiply(scale);
            if (first.bitLength() <= Byte.SIZE * ADDRESS_LENGTH) {
              ranges.computeIfAbsent(ones, _ -> new TreeMap<>())
                  .put(first, first.add(scale).subtract(BigInteger.ONE).min(MAX_ADDRESS));
            }
          }
        }
      }
      firsts = new byte[ADDRESS_LENGTH + 1][][];
      lasts = new byte[ADDRESS_LENGTH + 1][][];
      for (int zeroBytes = 0; zeroBytes < firsts.length; ++zeroBytes) {
        final var byFirst = ranges.getOrDefault(zeroBytes, NO_RANGES);
        firsts[zeroBytes] = byFirst.keySet().stream().map(AddressMatcher::address).toArray(byte[][]::new);
        lasts[zeroBytes] = byFirst.values().stream().map(AddressMatcher::address).toArray(byte[][]::new);
      }
    }

    long modulus = 0;
    long[] placeValues = null;
    long[] endings = null;
    if (endsWith != null) {
      final int length = endsWith.length();
      modulus = SCALES[length].longValueExact();
      placeValues = new long[ADDRESS_LENGTH];
      long placeValue = 1;
      for (int i = placeValues.length - 1; i >= 0; --i) {
        placeValues[i] = placeValue;
        placeValue = (placeValue << Byte.SIZE) % modulus;
      }
      // The masks are in order, and so are the numbers they write: Base58's digits are in the
      // order of their characters.
      final long[] masks = masks(endsWith);
      endings = new long[masks.length];
      for (int i = 0; i < masks.length; ++i) {
        endings[i] = number(variant(masks[i], length), 0).longValueExact();
      }
    }
    return new AddressMatcher(zeroBytesThatBegin, firsts, lasts, modulus, placeValues, endings);
  }

  private static long[] masks(final Subsequence subsequence) {
    if (subsequence instanceof SubsequenceRecord record) {
      return record.masks();
    }
    throw new IllegalArgumentException("A search by program address takes the subsequences Subsequence.create makes.");
  }

  private static char[] variant(long mask, final int length) {
    final char[] variant = new char[length];
    for (int i = length - 1; i >= 0; --i) {
      variant[i] = (char) (mask & 0xFF);
      mask >>>= Byte.SIZE;
    }
    return variant;
  }

  private static BigInteger number(final char[] variant, final int from) {
    var number = BigInteger.ZERO;
    for (int i = from; i < variant.length; ++i) {
      number = number.multiply(SCALES[1]).add(BigInteger.valueOf(ALPHABET.indexOf(variant[i])));
    }
    return number;
  }

  /// The characters Base58 writes `value` in, which is no power of 58.
  private static int characters(final BigInteger value) {
    return -Arrays.binarySearch(SCALES, value) - 1;
  }

  private static byte[] address(final BigInteger value) {
    final byte[] bytes = value.toByteArray();
    final byte[] address = new byte[ADDRESS_LENGTH];
    final int length = Math.min(bytes.length, ADDRESS_LENGTH);
    System.arraycopy(bytes, bytes.length - length, address, ADDRESS_LENGTH - length, length);
    return address;
  }

  boolean matches(final byte[] address) {
    return (firsts == null || begins(address)) && (endings == null || ends(address));
  }

  private boolean begins(final byte[] address) {
    int zeroBytes = 0;
    while (zeroBytes < ADDRESS_LENGTH && address[zeroBytes] == 0) {
      ++zeroBytes;
    }
    if (zeroBytes >= zeroBytesThatBegin) {
      return true;
    }
    int range = Arrays.binarySearch(firsts[zeroBytes], address, Arrays::compareUnsigned);
    if (range < 0) {
      // not the first address of a range: the range that begins before it, if it reaches it
      range = -range - 2;
      return range >= 0 && Arrays.compareUnsigned(address, lasts[zeroBytes][range]) <= 0;
    }
    return true;
  }

  private boolean ends(final byte[] address) {
    // With 32 terms below 2^55 each, the sum fits in a long.
    long sum = 0;
    for (int i = 0; i < placeValues.length; ++i) {
      sum += (address[i] & 0xFF) * placeValues[i];
    }
    return Arrays.binarySearch(endings, sum % modulus) >= 0;
  }
}
