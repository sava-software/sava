package software.sava.core.borsh;

import org.junit.jupiter.api.Test;
import software.sava.core.encoding.ByteUtil;

import java.io.IOException;
import java.math.BigInteger;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/// [BorshFuzz] tolerates every `RuntimeException`, so its replay stays green when the reader a
/// seed is for begins to refuse it. These read the committed seeds and fail then.
final class BorshFuzzSeedTests {

  /// The vector a seed carries: [BorshFuzz] takes an input's first byte for itself.
  private static byte[] vector(final String seed) throws IOException {
    try (final var in = BorshFuzzSeedTests.class.getResourceAsStream("/fuzz/borsh/" + seed)) {
      assertNotNull(in, "seed " + seed + " is committed");
      final byte[] input = in.readAllBytes();
      return Arrays.copyOfRange(input, 1, input.length);
    }
  }

  @Test
  void eachSeedReadsAsTheVectorItIsNamedFor() throws IOException {
    assertArrayEquals(new byte[]{0, 127, -128, -1}, Borsh.readbyteVector(vector("byte_vector"), 0));
    assertArrayEquals(new String[]{"abc", ""}, Borsh.readStringVector(vector("string_vector"), 0));
    assertArrayEquals(new BigInteger[]{BigInteger.valueOf(-1)}, Borsh.read128Vector(vector("u128_vector"), 0));
    assertArrayEquals(new int[][]{{1, 2}, {3, 4}}, Borsh.readMultiDimensionintVector(vector("int_matrix"), 0));
    final byte[] empty = vector("empty_vector");
    assertEquals(Integer.BYTES, empty.length, "the zero count ends the buffer");
    assertEquals(0, Borsh.readbyteVector(empty, 0).length);

    // refused by the decoder, not by the length guard
    final byte[] invalidUtf8 = vector("string_invalid_utf8");
    final var refused = assertThrows(IllegalArgumentException.class, () -> Borsh.readStringVector(invalidUtf8, 0));
    assertEquals("Invalid UTF-8 Borsh string.", refused.getMessage());
  }

  /// The seed that reaches the length guard claims one element more than its payload holds,
  /// the smallest count no reader accepts. Under the mutant that removes the guard the replay
  /// allocates what the count claims: at 268,435,455 that mutant timed out.
  @Test
  void theOversizedLengthSeedClaimsOneElementMoreThanItHolds() throws IOException {
    final byte[] vector = vector("oversized_length_prefix");
    assertEquals(
        vector.length - Integer.BYTES + 1, ByteUtil.getInt32LE(vector, 0),
        "keep the count one above the payload: a larger one is allocated in full by the replay"
            + " under the mutant that removes the length guard, and made that mutant time out"
    );
    assertThrows(IllegalArgumentException.class, () -> Borsh.readbyteVector(vector, 0));
  }
}
