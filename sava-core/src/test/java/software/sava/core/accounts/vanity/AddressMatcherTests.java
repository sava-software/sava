package software.sava.core.accounts.vanity;

import org.junit.jupiter.api.Test;
import software.sava.core.encoding.Base58;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

/// Matching address bytes must agree with matching the characters of their Base58 encoding.
final class AddressMatcherTests {

  private static final String ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
  private static final BigInteger BASE = BigInteger.valueOf(58);

  private record Search(Subsequence beginsWith, Subsequence endsWith) {

    boolean matches(final byte[] address) {
      return matches(Base58.encode(address).toCharArray());
    }

    boolean matches(final char[] encoded) {
      return (beginsWith == null || beginsWith.contains(encoded, 0))
          && (endsWith == null || endsWith.contains(encoded, encoded.length - endsWith.length()));
    }

    AddressMatcher matcher() {
      return AddressMatcher.create(beginsWith, endsWith);
    }
  }

  private static Subsequence exact(final String subsequence) {
    return Subsequence.create(subsequence, true, false, false);
  }

  private static byte[] address(final BigInteger value) {
    final byte[] bytes = value.toByteArray();
    final byte[] address = new byte[32];
    final int length = Math.min(bytes.length, address.length);
    System.arraycopy(bytes, bytes.length - length, address, address.length - length, length);
    return address;
  }

  static Subsequence foreign(final Subsequence subsequence) {
    return new Subsequence() {
      @Override
      public boolean contains(final char[] encoded, final int from) {
        return subsequence.contains(encoded, from);
      }

      @Override
      public String subsequence() {
        return subsequence.subsequence();
      }

      @Override
      public int length() {
        return subsequence.length();
      }

      @Override
      public boolean caseSensitive() {
        return subsequence.caseSensitive();
      }

      @Override
      public boolean _1337Numbers() {
        return subsequence._1337Numbers();
      }

      @Override
      public boolean _1337Letters() {
        return subsequence._1337Letters();
      }

      @Override
      public int numCombinations() {
        return subsequence.numCombinations();
      }
    };
  }

  /// Each search matches some address, so none of the agreement is empty.
  @Test
  void theMatcherAndTheEncoderAgreeOverRandomAddresses() {
    final var searches = List.of(
        new Search(exact("A"), null),
        new Search(exact("J"), null),
        new Search(exact("s"), null),
        new Search(exact("H7"), null),
        new Search(Subsequence.create("a", false, false, false), null),
        new Search(Subsequence.create("Sa", false, true, true), null),
        new Search(Subsequence.create("z", false, false, true), null),
        new Search(exact("1"), null),
        new Search(Subsequence.create("L", true, false, true), null),
        new Search(null, exact("z")),
        new Search(null, exact("1")),
        new Search(null, Subsequence.create("9z", false, true, true)),
        new Search(exact("A"), Subsequence.create("z", false, false, false)),
        new Search(null, null)
    );
    final var matchers = searches.stream().map(Search::matcher).toList();
    final int[] matched = new int[searches.size()];
    final var random = new SplittableRandom(58);
    final byte[] address = new byte[32];
    for (int i = 0; i < 400_000; ++i) {
      random.nextBytes(address);
      final char[] encoded = Base58.encode(address).toCharArray();
      for (int s = 0; s < matched.length; ++s) {
        final boolean matches = searches.get(s).matches(encoded);
        assertEquals(matches, matchers.get(s).matches(address), () -> Base58.encode(address));
        if (matches) {
          ++matched[s];
        }
      }
    }
    for (final int matches : matched) {
      assertTrue(matches > 0);
    }
    assertEquals(400_000, matched[matched.length - 1]);
  }

  @Test
  void anAddressMatchesItsOwnBeginningAndEnding() {
    final var random = new SplittableRandom(8);
    final byte[] address = new byte[32];
    final byte[] other = new byte[32];
    for (int i = 0; i < 400; ++i) {
      random.nextBytes(address);
      Arrays.fill(address, 0, i % 4, (byte) 0);
      final var encoded = Base58.encode(address);
      for (int length = 1; length <= Subsequence.MAX_LENGTH; ++length) {
        final var beginning = encoded.substring(0, length);
        final var ending = encoded.substring(encoded.length() - length);
        for (final var search : List.of(
            new Search(exact(beginning), null),
            new Search(null, exact(ending)),
            new Search(exact(beginning), exact(ending)),
            new Search(Subsequence.create(beginning, false, true, true), Subsequence.create(ending, false, true, true))
        )) {
          final var matcher = search.matcher();
          assertTrue(matcher.matches(address), () -> beginning + ' ' + ending + ' ' + encoded);
          final var value = new BigInteger(1, address);
          for (int o = 0; o < 8; ++o) {
            // Near misses share leading bytes, differ only in the ending's first character,
            // or share the whole ending.
            random.nextBytes(other);
            System.arraycopy(address, 0, other, 0, o);
            assertEquals(search.matches(other), matcher.matches(other), () -> beginning + ' ' + ending + ' ' + Base58.encode(other));
            for (final var step : List.of(BASE.pow(length - 1), BASE.pow(length))) {
              final var near = value.add(step.multiply(BigInteger.valueOf(o + 1)));
              if (near.bitLength() <= 256) {
                final byte[] nearAddress = address(near);
                assertEquals(search.matches(nearAddress), matcher.matches(nearAddress), () -> beginning + ' ' + ending + ' ' + Base58.encode(nearAddress));
              }
            }
          }
        }
      }
    }
  }

  private record Beginning(Subsequence beginsWith, List<String> variants) {
  }

  /// The least address without a leading zero begins with `4`. The last 43-character range,
  /// `z`, meets the first 44-character range, `2`. The greatest address cuts `J` short.
  /// A leading zero byte gives `1`.
  @Test
  void theEndsOfEachRangeOfABeginningAreExact() {
    for (final var beginning : List.of(
        new Beginning(exact("A"), List.of("A")),
        new Beginning(exact("J"), List.of("J")),
        new Beginning(exact("s"), List.of("s")),
        new Beginning(exact("4"), List.of("4")),
        new Beginning(exact("sava"), List.of("sava")),
        new Beginning(exact("Zz9"), List.of("Zz9")),
        new Beginning(exact("1A"), List.of("1A")),
        new Beginning(exact("11z"), List.of("11z")),
        new Beginning(exact("1111111z"), List.of("1111111z")),
        new Beginning(Subsequence.create("z", false, false, true), List.of("z", "Z", "2")),
        new Beginning(Subsequence.create("Li", true, false, true), List.of("Li", "L1", "1i", "11")),
        new Beginning(Subsequence.create("Sa", false, true, true), List.of("Sa", "SA", "S4", "sa", "sA", "s4", "5a", "5A", "54"))
    )) {
      final var search = new Search(beginning.beginsWith, null);
      final var matcher = search.matcher();
      assertEquals(beginning.variants.size(), beginning.beginsWith.numCombinations());
      int ends = 0;
      for (final var variant : beginning.variants) {
        final var digits = variant.replaceFirst("^1+", "");
        if (digits.isEmpty()) {
          continue;
        }
        var number = BigInteger.ZERO;
        for (final char character : digits.toCharArray()) {
          number = number.multiply(BASE).add(BigInteger.valueOf(ALPHABET.indexOf(character)));
        }
        for (int power = 0; power <= 44; ++power) {
          final var scale = BASE.pow(power);
          final var first = number.multiply(scale);
          final var last = first.add(scale).subtract(BigInteger.ONE);
          for (final var value : List.of(
              first.subtract(BigInteger.ONE), first, last, last.add(BigInteger.ONE),
              BigInteger.ONE.shiftLeft(248), BigInteger.ONE.shiftLeft(256).subtract(BigInteger.ONE)
          )) {
            if (value.bitLength() <= 256) {
              final byte[] address = address(value);
              final boolean matches = search.matches(address);
              assertEquals(matches, matcher.matches(address), () -> variant + ' ' + Base58.encode(address));
              if (matches && (value.equals(first) || value.equals(last))) {
                ++ends;
              }
            }
          }
        }
      }
      assertTrue(ends >= 2, beginning.beginsWith.subsequence() + ' ' + ends);
    }
  }

  @Test
  void leadingZeroBytesAreLeadingOnes() {
    final var searches = List.of(
        new Search(exact("1"), null),
        new Search(exact("11"), null),
        new Search(exact("11111111"), null),
        new Search(exact("1A"), null),
        new Search(exact("11A"), null),
        new Search(Subsequence.create("Li", true, false, true), null),
        new Search(exact("A"), null),
        new Search(exact("1"), exact("1")),
        new Search(exact("12"), exact("2"))
    );
    final var matchers = searches.stream().map(Search::matcher).toList();
    final int[] matched = new int[searches.size()];
    final var random = new SplittableRandom(1);
    final byte[] address = new byte[32];
    for (int zeroBytes = 0; zeroBytes <= address.length; ++zeroBytes) {
      for (int i = 0; i < 3_000; ++i) {
        random.nextBytes(address);
        Arrays.fill(address, 0, zeroBytes, (byte) 0);
        if (zeroBytes < address.length && address[zeroBytes] == 0) {
          address[zeroBytes] = 1;
        }
        final char[] encoded = Base58.encode(address).toCharArray();
        for (int s = 0; s < matched.length; ++s) {
          final boolean matches = searches.get(s).matches(encoded);
          assertEquals(matches, matchers.get(s).matches(address), () -> Base58.encode(address));
          if (matches) {
            ++matched[s];
          }
        }
      }
    }
    for (final int matches : matched) {
      assertTrue(matches > 0);
    }
  }

  /// An ending is the address's remainder, whatever its leading zero bytes.
  @Test
  void anEndingIsExactOverAddressesWithLeadingZeroBytes() {
    final var searches = List.of(
        new Search(null, exact("1")),
        new Search(null, exact("11")),
        new Search(null, exact("z")),
        new Search(null, exact("1z")),
        new Search(null, exact("2")),
        new Search(null, exact("5Q")),
        new Search(null, Subsequence.create("sa", false, true, true))
    );
    final var matchers = searches.stream().map(Search::matcher).toList();
    final var random = new SplittableRandom(7);
    final byte[] address = new byte[32];
    final int[] matched = new int[searches.size()];
    for (int zeroBytes = 0; zeroBytes <= address.length; ++zeroBytes) {
      for (int i = 0; i < 4_000; ++i) {
        random.nextBytes(address);
        Arrays.fill(address, 0, zeroBytes, (byte) 0);
        final char[] encoded = Base58.encode(address).toCharArray();
        for (int s = 0; s < matched.length; ++s) {
          final boolean matches = searches.get(s).matches(encoded);
          assertEquals(matches, matchers.get(s).matches(address), () -> Base58.encode(address));
          if (matches) {
            ++matched[s];
          }
        }
      }
    }
    for (final int matches : matched) {
      assertTrue(matches > 0);
    }
  }

  /// Only subsequences from [Subsequence#create] expose the variants the matcher needs.
  @Test
  void aSubsequenceOfAnotherMakingIsRefused() {
    final var subsequence = exact("A");
    assertThrows(IllegalArgumentException.class, () -> AddressMatcher.create(foreign(subsequence), null));
    assertThrows(IllegalArgumentException.class, () -> AddressMatcher.create(null, foreign(subsequence)));
  }
}
