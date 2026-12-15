package com.example.streamnest.xc;

import com.google.crypto.tink.subtle.Ed25519Sign;
import com.google.crypto.tink.subtle.Ed25519Verify;
import com.google.crypto.tink.subtle.Random;
import com.google.crypto.tink.subtle.X25519;

/** Xconnect on the phone: X25519 and Ed25519 from Google Tink (Apache-2.0). */
public final class XcTinkPrims implements XcPrims {
    public static final XcTinkPrims INSTANCE = new XcTinkPrims();
    @Override public byte[] random(int n) { return Random.randBytes(n); }
    @Override public byte[] x25519Private() { return X25519.generatePrivateKey(); }
    @Override public byte[] x25519Public(byte[] priv) {
        try { return X25519.publicFromPrivate(priv); } catch (java.security.InvalidKeyException e) { throw new IllegalArgumentException(e); }
    }
    @Override public byte[] x25519(byte[] priv, byte[] peerPub) throws Exception {
        byte[] s = X25519.computeSharedSecret(priv, peerPub);
        boolean zero = true; for (byte b : s) if (b != 0) { zero = false; break; }
        if (zero) throw new java.security.InvalidKeyException("low-order point");
        return s;
    }
    @Override public byte[][] ed25519KeyPair() throws Exception {
        Ed25519Sign.KeyPair kp = Ed25519Sign.KeyPair.newKeyPair();
        return new byte[][]{kp.getPrivateKey(), kp.getPublicKey()};
    }
    @Override public byte[] ed25519Sign(byte[] priv, byte[] pub, byte[] msg) throws Exception { return new Ed25519Sign(priv).sign(msg); }
    @Override public boolean ed25519Verify(byte[] pub, byte[] msg, byte[] sig) {
        try { new Ed25519Verify(pub).verify(sig, msg); return true; } catch (Exception e) { return false; }
    }
}
