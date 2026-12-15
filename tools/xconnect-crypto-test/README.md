# Xconnect crypto tests (JVM, no Android needed)

Run from the repo root (Java 17+):

    mkdir -p /tmp/xct && javac -d /tmp/xct app/src/main/java/com/example/streamnest/xc/XcPrims.java app/src/main/java/com/example/streamnest/xc/XcProtocol.java tools/xconnect-crypto-test/*.java && java -cp /tmp/xct XcTest

They check X25519 (RFC 7748), Ed25519 (RFC 8032) and HKDF (RFC 5869) against the official vectors, then X3DH agreement,
the Double Ratchet (out of order, skipped, replay, tamper, save/load), sender keys, chunked files (truncation) and safety numbers.
Last run (16 Dec 2026): passed 33, failed 0.
