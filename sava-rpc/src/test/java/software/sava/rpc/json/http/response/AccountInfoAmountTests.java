package software.sava.rpc.json.http.response;

import org.junit.jupiter.api.Test;
import software.sava.core.accounts.PublicKey;

import java.math.BigDecimal;
import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class AccountInfoAmountTests {

  @Test
  void lamportsAreUnsignedForAmountAndDecimalConversion() {
    // Independent oracle: a negative signed value's u64 interpretation is value + 2^64.
    // The owner approved fixing the former signed AccountInfo.amount() override.
    final var modulus = BigInteger.ONE.shiftLeft(64);
    for (final long bits : new long[]{0, 1, 1_000_000_001L, Long.MAX_VALUE, Long.MIN_VALUE, -2, -1}) {
      final var signed = BigInteger.valueOf(bits);
      final var expected = bits < 0 ? signed.add(modulus) : signed;
      final var account = new AccountInfo<>(PublicKey.NONE, null, false, bits,
          PublicKey.NONE, BigInteger.ZERO, 0, new byte[0]);
      assertEquals(bits, account.lamports());
      assertEquals(bits, account.asLong());
      assertEquals(expected, account.amount());
      assertEquals(new BigDecimal(expected, 9).stripTrailingZeros(), account.toDecimal());
      assertEquals(new Lamports(null, bits).amount(), account.amount());
    }
  }
}
