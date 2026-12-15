import com.example.streamnest.xc.XcProtocol;
import com.example.streamnest.xc.XcProtocol.*;
import java.io.*;
import java.util.*;

public class XcTest {
    static int pass = 0, fail = 0;
    static void check(String name, boolean ok) { if (ok) pass++; else { fail++; System.out.println("FAIL " + name); } }
    static byte[] hex(String h) { h = h.replaceAll("\\s", ""); byte[] b = new byte[h.length() / 2]; for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16); return b; }
    static byte[] u(String s) { return s.getBytes(java.nio.charset.StandardCharsets.UTF_8); }
    static String str(byte[] b) { return new String(b, java.nio.charset.StandardCharsets.UTF_8); }

    public static void main(String[] a) throws Exception {
        XcJcaPrims p = new XcJcaPrims();

        // RFC 7748 §6.1 (X25519 Diffie-Hellman test vector)
        byte[] aPriv = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a");
        byte[] aPub = hex("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a");
        byte[] bPriv = hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb");
        byte[] bPub = hex("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f");
        byte[] shared = hex("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742");
        check("x25519 pubA", Arrays.equals(p.x25519Public(aPriv), aPub));
        check("x25519 pubB", Arrays.equals(p.x25519Public(bPriv), bPub));
        check("x25519 shared", Arrays.equals(p.x25519(aPriv, bPub), shared) && Arrays.equals(p.x25519(bPriv, aPub), shared));

        // RFC 8032 §7.1 test 1 (Ed25519)
        byte[] seed = hex("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60");
        byte[] edPub = hex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a");
        byte[] edSig = hex("e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b");
        check("ed25519 pub", Arrays.equals(XcJcaPrims.edPub(seed), edPub));
        check("ed25519 sig", Arrays.equals(p.ed25519Sign(seed, edPub, new byte[0]), edSig));
        check("ed25519 verify", p.ed25519Verify(edPub, new byte[0], edSig));
        check("ed25519 reject", !p.ed25519Verify(edPub, new byte[]{1}, edSig));

        // RFC 5869 A.1 (HKDF-SHA256)
        byte[] okm = XcProtocol.hkdf(hex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b"), hex("000102030405060708090a0b0c"), hex("f0f1f2f3f4f5f6f7f8f9"), 42);
        check("hkdf rfc5869", Arrays.equals(okm, hex("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865")));

        // X3DH + Double Ratchet
        Identity alice = Identity.create(p), bob = Identity.create(p);
        PreKey spk = PreKey.create(p, 1), opk = PreKey.create(p, 7);
        Bundle bundle = Bundle.of(p, bob, spk, opk);
        check("bundle verifies", bundle.verify(p));
        Start st = XcProtocol.x3dhStart(p, alice, bundle);
        byte[] skBob = XcProtocol.x3dhAnswer(p, bob, spk, opk, alice.dhPub, st.ephemeralPub);
        check("x3dh agree", Arrays.equals(st.sk, skBob));
        byte[] adBob = XcProtocol.concat(alice.publicBytes(), bob.signPub, bob.dhPub);
        check("x3dh ad", Arrays.equals(st.ad, adBob));
        // tampered bundle
        Bundle bad = new Bundle(bundle.identitySign, bundle.identityDh, bundle.identitySig, 1, PreKey.create(p, 9).pub, bundle.spkSig, -1, new byte[0]);
        boolean threw = false; try { XcProtocol.x3dhStart(p, alice, bad); } catch (SecurityException e) { threw = true; }
        check("x3dh rejects forged prekey", threw);

        Session A = Session.starter(p, st.sk, st.ad, bundle.spk);
        Session B = Session.answerer(skBob, adBob, spk);
        byte[] m1 = A.encrypt(p, u("hi bob"));
        check("first message", "hi bob".equals(str(B.decrypt(p, m1))));
        byte[] r1 = B.encrypt(p, u("hi alice"));
        check("reply", "hi alice".equals(str(A.decrypt(p, r1))));
        // out of order + skipped
        byte[] a2 = A.encrypt(p, u("two")), a3 = A.encrypt(p, u("three")), a4 = A.encrypt(p, u("four"));
        check("skip ahead", "four".equals(str(B.decrypt(p, a4))));
        check("late 2", "two".equals(str(B.decrypt(p, a2))));
        check("late 3", "three".equals(str(B.decrypt(p, a3))));
        threw = false; try { B.decrypt(p, a3); } catch (Exception e) { threw = true; }
        check("replay rejected", threw);
        // many turns
        boolean ok = true;
        for (int i = 0; i < 50; i++) {
            Session s = i % 2 == 0 ? A : B, r = i % 2 == 0 ? B : A;
            String t = "msg " + i;
            if (!t.equals(str(r.decrypt(p, s.encrypt(p, u(t)))))) ok = false;
        }
        check("50 turns", ok);
        // tampering
        byte[] m = A.encrypt(p, u("secret")); m[m.length - 1] ^= 1;
        threw = false; try { B.decrypt(p, m); } catch (Exception e) { threw = true; }
        check("tamper rejected", threw);
        byte[] good = A.encrypt(p, u("after tamper"));
        check("session survives tamper", "after tamper".equals(str(B.decrypt(p, good))));
        // save / load
        Session B2 = Session.load(B.save());
        check("save/load", "kept".equals(str(B2.decrypt(p, A.encrypt(p, u("kept"))))));

        // Sender keys
        byte[] gad = u("group:movie-night");
        SenderKey mine = SenderKey.create(p);
        SenderKey theirs = SenderKey.fromDistribution(mine.distribution());
        byte[] g1 = mine.encrypt(p, gad, u("g1")), g2 = mine.encrypt(p, gad, u("g2")), g3 = mine.encrypt(p, gad, u("g3"));
        check("group skip", "g3".equals(str(theirs.decrypt(p, gad, g3))));
        check("group late", "g1".equals(str(theirs.decrypt(p, gad, g1))) && "g2".equals(str(theirs.decrypt(p, gad, g2))));
        byte[] g4 = mine.encrypt(p, gad, u("g4")); g4[70] ^= 1;
        threw = false; try { theirs.decrypt(p, gad, g4); } catch (Exception e) { threw = true; }
        check("group forged rejected", threw);

        // Files
        for (int size : new int[]{0, 5, 65536, 65537, 300000}) {
            byte[] data = p.random(size);
            ByteArrayOutputStream enc = new ByteArrayOutputStream();
            byte[] key = XcProtocol.sealFile(p, new ByteArrayInputStream(data), enc);
            ByteArrayOutputStream dec = new ByteArrayOutputStream();
            XcProtocol.openFile(key, new ByteArrayInputStream(enc.toByteArray()), dec);
            check("file " + size, Arrays.equals(data, dec.toByteArray()));
            if (size > 70000) {
                byte[] cut = Arrays.copyOf(enc.toByteArray(), 65536 + 16);
                threw = false; try { XcProtocol.openFile(key, new ByteArrayInputStream(cut), new ByteArrayOutputStream()); } catch (Exception e) { threw = true; }
                check("file truncation rejected " + size, threw);
            }
        }

        // Safety numbers
        String s1 = XcProtocol.safetyNumber(alice.publicBytes(), "uidA", bob.publicBytes(), "uidB");
        String s2 = XcProtocol.safetyNumber(bob.publicBytes(), "uidB", alice.publicBytes(), "uidA");
        check("safety same both sides", s1.equals(s2) && s1.replaceAll("\\D", "").length() == 60);
        String s3 = XcProtocol.safetyNumber(Identity.create(p).publicBytes(), "uidA", bob.publicBytes(), "uidB");
        check("safety changes with key", !s1.equals(s3));
        System.out.println(s1);

        System.out.println("passed " + pass + ", failed " + fail);
        if (fail > 0) System.exit(1);
    }
}
