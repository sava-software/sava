package software.sava.vanity;

/// Starts a search by the address a program derives from the key. It is a main class of its own
/// because a runtime built before this search existed ignores the program and its seeds and
/// searches by the key's own address; asked for this class, such a runtime fails to start.
public final class ProgramAddressEntrypoint {

  static void main() throws InterruptedException {
    Entrypoint.main(true);
  }
}
