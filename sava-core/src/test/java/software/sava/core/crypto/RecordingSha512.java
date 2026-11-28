package software.sava.core.crypto;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/// A SHA-512 `MessageDigest` that records the calls its engine receives, for tests of code that
/// must reset a digest it has fed secret bytes. A `reset()` after `digest(...)` changes nothing a
/// caller can read through `MessageDigest`'s own methods, so such a test needs to see the call.
public final class RecordingSha512 extends MessageDigest {

  private final MessageDigest delegate = Hash.sha512Digest();
  private final List<String> calls = new ArrayList<>();

  public RecordingSha512() {
    super("SHA-512");
  }

  /// The engine calls so far, in order: `update`, `digest` or `reset`.
  public List<String> calls() {
    return List.copyOf(calls);
  }

  @Override
  protected void engineUpdate(final byte input) {
    calls.add("update");
    delegate.update(input);
  }

  @Override
  protected void engineUpdate(final byte[] input, final int offset, final int len) {
    calls.add("update");
    delegate.update(input, offset, len);
  }

  @Override
  protected byte[] engineDigest() {
    calls.add("digest");
    return delegate.digest();
  }

  @Override
  protected void engineReset() {
    calls.add("reset");
    delegate.reset();
  }

  @Override
  protected int engineGetDigestLength() {
    return delegate.getDigestLength();
  }
}
