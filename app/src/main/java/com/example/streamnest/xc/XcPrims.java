package com.example.streamnest.xc;

/**
 * Xconnect: the few primitives the protocol needs. Android uses Google Tink (XcTinkPrims, Apache-2.0);
 * the JVM tests use the JDK (XcJcaPrims). Nothing here is home-made crypto: only the Signal-style protocol on top is ours.
 */
public interface XcPrims {
    /** X25519: 32-byte private key. */
    byte[] x25519Private();
    byte[] x25519Public(byte[] priv);
    byte[] x25519(byte[] priv, byte[] peerPub) throws Exception;
    /** Ed25519 key pair: [0] = 32-byte private seed, [1] = 32-byte public key. */
    byte[][] ed25519KeyPair() throws Exception;
    byte[] ed25519Sign(byte[] priv, byte[] pub, byte[] msg) throws Exception;
    boolean ed25519Verify(byte[] pub, byte[] msg, byte[] sig);
    byte[] random(int n);
}
