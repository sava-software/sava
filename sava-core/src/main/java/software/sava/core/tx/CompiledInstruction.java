package software.sava.core.tx;

/// Program and account indexes refer to the transaction's accounts. Offsets refer to the
/// transaction's byte array, with one byte per account index.
public record CompiledInstruction(int programIndex,
                                  int accountsOffset,
                                  int numAccounts,
                                  int dataOffset,
                                  int dataLength) {
}
