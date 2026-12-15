import com.example.streamnest.xc.XcPrims;
import java.math.BigInteger;
import java.security.*;
import java.security.interfaces.*;
import java.security.spec.*;
import javax.crypto.KeyAgreement;

/** JDK (Java 15+) X25519 / Ed25519 for the JVM tests. */
public final class XcJcaPrims implements XcPrims {
    private final SecureRandom rnd = new SecureRandom();
    public byte[] random(int n) { byte[] b = new byte[n]; rnd.nextBytes(b); return b; }
    public byte[] x25519Private() { return random(32); }

    static byte[] rev(byte[] b) { byte[] r = new byte[b.length]; for (int i = 0; i < b.length; i++) r[i] = b[b.length - 1 - i]; return r; }
    static byte[] le32(BigInteger v) {
        byte[] be = v.toByteArray(); byte[] out = new byte[32];
        for (int i = 0; i < 32 && i < be.length; i++) out[i] = be[be.length - 1 - i];
        return out;
    }

    public byte[] x25519Public(byte[] priv) {
        try { return x25519(priv, basePoint()); } catch (Exception e) { throw new RuntimeException(e); }
    }
    static byte[] basePoint() { byte[] b = new byte[32]; b[0] = 9; return b; }

    public byte[] x25519(byte[] priv, byte[] peerPub) throws Exception {
        KeyFactory kf = KeyFactory.getInstance("XDH");
        PrivateKey sk = kf.generatePrivate(new XECPrivateKeySpec(NamedParameterSpec.X25519, priv));
        byte[] u = peerPub.clone(); u[31] &= 0x7F;
        PublicKey pk = kf.generatePublic(new XECPublicKeySpec(NamedParameterSpec.X25519, new BigInteger(1, rev(u))));
        KeyAgreement ka = KeyAgreement.getInstance("XDH"); ka.init(sk); ka.doPhase(pk, true);
        byte[] s = ka.generateSecret();
        boolean zero = true; for (byte b : s) if (b != 0) zero = false;
        if (zero) throw new InvalidKeyException("low-order point");
        return s;
    }

    public byte[][] ed25519KeyPair() throws Exception {
        byte[] seed = random(32);
        return new byte[][]{seed, edPub(seed)};
    }
    static byte[] edPub(byte[] seed) throws Exception {
        // RFC 8032: the public key comes from the seed; the JDK does it when signing, so derive it via a signature's key.
        KeyPairGenerator g = KeyPairGenerator.getInstance("Ed25519");
        g.initialize(NamedParameterSpec.ED25519, new SecureRandom() {
            @Override public void nextBytes(byte[] b) { System.arraycopy(seed, 0, b, 0, Math.min(seed.length, b.length)); }
        });
        EdECPublicKey pub = (EdECPublicKey) g.generateKeyPair().getPublic();
        EdECPoint p = pub.getPoint();
        byte[] y = le32(p.getY());
        if (p.isXOdd()) y[31] |= (byte) 0x80;
        return y;
    }

    public byte[] ed25519Sign(byte[] priv, byte[] pub, byte[] msg) throws Exception {
        KeyFactory kf = KeyFactory.getInstance("Ed25519");
        PrivateKey sk = kf.generatePrivate(new EdECPrivateKeySpec(NamedParameterSpec.ED25519, priv));
        Signature s = Signature.getInstance("Ed25519"); s.initSign(sk); s.update(msg); return s.sign();
    }

    public boolean ed25519Verify(byte[] pub, byte[] msg, byte[] sig) {
        try {
            byte[] y = pub.clone(); boolean xOdd = (y[31] & 0x80) != 0; y[31] &= 0x7F;
            KeyFactory kf = KeyFactory.getInstance("Ed25519");
            PublicKey pk = kf.generatePublic(new EdECPublicKeySpec(NamedParameterSpec.ED25519, new EdECPoint(xOdd, new BigInteger(1, rev(y)))));
            Signature s = Signature.getInstance("Ed25519"); s.initVerify(pk); s.update(msg); return s.verify(sig);
        } catch (Exception e) { return false; }
    }
}
