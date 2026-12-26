package com.example.streamnest.xc;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Xconnect end-to-end encryption (16 Dec 2026). Our own implementation of the published Signal designs:
 *  - X3DH key agreement (identity + signed prekey + optional one-time prekey),
 *  - the Double Ratchet (DH ratchet + symmetric chains, skipped-message keys, max 1000 skips),
 *  - Sender Keys for groups (a hash chain per sender, every message Ed25519-signed),
 *  - chunked AES-256-GCM for files (64 KiB chunks, counter nonces, last-chunk flag in the AD),
 *  - 60-digit safety numbers (iterated SHA-512, the same on both phones).
 * Primitives come from {@link XcPrims}. AES-GCM, HMAC-SHA256 and SHA-512 come from the platform (JCA).
 * The server only ever sees sealed bytes.
 */
public final class XcProtocol {
    private XcProtocol() {}

    public static final int MAX_SKIP = 1000;
    private static final byte[] X3DH_INFO = "Xconnect X3DH v1".getBytes(StandardCharsets.UTF_8);
    private static final byte[] RK_INFO = "Xconnect ratchet v1".getBytes(StandardCharsets.UTF_8);
    private static final byte[] MK_INFO = "Xconnect message keys v1".getBytes(StandardCharsets.UTF_8);
    private static final byte[] SK_INFO = "Xconnect sender key v1".getBytes(StandardCharsets.UTF_8);
    private static final byte[] FILE_INFO = "Xconnect file v1".getBytes(StandardCharsets.UTF_8);

    // ───────────────────────── basics ─────────────────────────

    public static byte[] hmac(byte[] key, byte[] data) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(key, "HmacSHA256"));
        return m.doFinal(data);
    }

    /** HKDF-SHA256 (RFC 5869). */
    public static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int len) throws Exception {
        byte[] prk = hmac(salt == null || salt.length == 0 ? new byte[32] : salt, ikm);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] t = new byte[0];
        for (int i = 1; out.size() < len; i++) {
            byte[] in = concat(t, info, new byte[]{(byte) i});
            t = hmac(prk, in);
            out.write(t, 0, t.length);
        }
        return Arrays.copyOf(out.toByteArray(), len);
    }

    static byte[] gcm(boolean enc, byte[] key, byte[] nonce, byte[] ad, byte[] data) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(enc ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        if (ad != null) c.updateAAD(ad);
        return c.doFinal(data);
    }

    public static byte[] concat(byte[]... parts) {
        int n = 0; for (byte[] p : parts) n += p.length;
        byte[] out = new byte[n]; int o = 0;
        for (byte[] p : parts) { System.arraycopy(p, 0, out, o, p.length); o += p.length; }
        return out;
    }

    // ───────────────────────── identity & prekeys ─────────────────────────

    /** Long-term identity: an Ed25519 key that signs, and an X25519 key for X3DH. */
    public static final class Identity {
        public final byte[] signPriv, signPub, dhPriv, dhPub;
        public Identity(byte[] signPriv, byte[] signPub, byte[] dhPriv, byte[] dhPub) { this.signPriv = signPriv; this.signPub = signPub; this.dhPriv = dhPriv; this.dhPub = dhPub; }
        public static Identity create(XcPrims p) throws Exception {
            byte[][] ed = p.ed25519KeyPair(); byte[] dh = p.x25519Private();
            return new Identity(ed[0], ed[1], dh, p.x25519Public(dh));
        }
        /** What others see: the signing key and the X3DH key, bound together by a signature. */
        public byte[] publicBytes() { return concat(signPub, dhPub); }
    }

    public static final class PreKey {
        public final int id; public final byte[] priv, pub;
        public PreKey(int id, byte[] priv, byte[] pub) { this.id = id; this.priv = priv; this.pub = pub; }
        public static PreKey create(XcPrims p, int id) { byte[] k = p.x25519Private(); return new PreKey(id, k, p.x25519Public(k)); }
    }

    /** The bundle a phone uploads so others can start a chat while it is offline. */
    public static final class Bundle {
        public final byte[] identitySign, identityDh, identitySig;   // identitySig: signPub's signature over identityDh
        public final int spkId; public final byte[] spk, spkSig;      // signed prekey + signature by identity
        public final int opkId; public final byte[] opk;              // one-time prekey, or opkId = -1
        public Bundle(byte[] identitySign, byte[] identityDh, byte[] identitySig, int spkId, byte[] spk, byte[] spkSig, int opkId, byte[] opk) {
            this.identitySign = identitySign; this.identityDh = identityDh; this.identitySig = identitySig;
            this.spkId = spkId; this.spk = spk; this.spkSig = spkSig; this.opkId = opkId; this.opk = opk;
        }
        public static Bundle of(XcPrims p, Identity id, PreKey spk, PreKey opk) throws Exception {
            return new Bundle(id.signPub, id.dhPub, p.ed25519Sign(id.signPriv, id.signPub, concat("idk".getBytes(StandardCharsets.UTF_8), id.dhPub)),
                spk.id, spk.pub, p.ed25519Sign(id.signPriv, id.signPub, concat("spk".getBytes(StandardCharsets.UTF_8), spk.pub)),
                opk == null ? -1 : opk.id, opk == null ? new byte[0] : opk.pub);
        }
        public boolean verify(XcPrims p) {
            return p.ed25519Verify(identitySign, concat("idk".getBytes(StandardCharsets.UTF_8), identityDh), identitySig)
                && p.ed25519Verify(identitySign, concat("spk".getBytes(StandardCharsets.UTF_8), spk), spkSig);
        }
    }

    // ───────────────────────── X3DH ─────────────────────────

    /** Result of X3DH for the starter: the shared secret, the associated data and what to put in the first message. */
    public static final class Start {
        public final byte[] sk, ad, ephemeralPub; public final int spkId, opkId;
        Start(byte[] sk, byte[] ad, byte[] ephemeralPub, int spkId, int opkId) { this.sk = sk; this.ad = ad; this.ephemeralPub = ephemeralPub; this.spkId = spkId; this.opkId = opkId; }
    }

    public static Start x3dhStart(XcPrims p, Identity me, Bundle them) throws Exception {
        if (!them.verify(p)) throw new SecurityException("prekey bundle signature is wrong");
        byte[] ek = p.x25519Private();
        byte[] dh1 = p.x25519(me.dhPriv, them.spk);
        byte[] dh2 = p.x25519(ek, them.identityDh);
        byte[] dh3 = p.x25519(ek, them.spk);
        byte[] dh4 = them.opkId >= 0 ? p.x25519(ek, them.opk) : new byte[0];
        byte[] f = new byte[32]; Arrays.fill(f, (byte) 0xFF);
        byte[] sk = hkdf(concat(f, dh1, dh2, dh3, dh4), new byte[32], X3DH_INFO, 32);
        byte[] ad = concat(me.publicBytes(), them.identitySign, them.identityDh);
        return new Start(sk, ad, p.x25519Public(ek), them.spkId, them.opkId);
    }

    /** The receiver's side of X3DH (from the first message's header). */
    public static byte[] x3dhAnswer(XcPrims p, Identity me, PreKey spk, PreKey opkOrNull, byte[] theirIdentityDh, byte[] theirEphemeral) throws Exception {
        byte[] dh1 = p.x25519(spk.priv, theirIdentityDh);
        byte[] dh2 = p.x25519(me.dhPriv, theirEphemeral);
        byte[] dh3 = p.x25519(spk.priv, theirEphemeral);
        byte[] dh4 = opkOrNull != null ? p.x25519(opkOrNull.priv, theirEphemeral) : new byte[0];
        byte[] f = new byte[32]; Arrays.fill(f, (byte) 0xFF);
        return hkdf(concat(f, dh1, dh2, dh3, dh4), new byte[32], X3DH_INFO, 32);
    }

    // ───────────────────────── Double Ratchet ─────────────────────────

    public static final class Session {
        byte[] dhsPriv, dhsPub, dhr, rk, cks, ckr; int ns, nr, pn;
        byte[] ad;
        final Map<String, byte[]> skipped = new LinkedHashMap<>();

        /** The starter (Alice) after X3DH: the receiver's signed prekey is the first ratchet key. */
        public static Session starter(XcPrims p, byte[] sk, byte[] ad, byte[] theirSpk) throws Exception {
            Session s = new Session(); s.ad = ad;
            s.dhsPriv = p.x25519Private(); s.dhsPub = p.x25519Public(s.dhsPriv); s.dhr = theirSpk;
            byte[][] kr = kdfRk(sk, p.x25519(s.dhsPriv, s.dhr)); s.rk = kr[0]; s.cks = kr[1];
            return s;
        }

        /** The receiver (Bob): its signed prekey is its first ratchet key. */
        public static Session answerer(byte[] sk, byte[] ad, PreKey spk) {
            Session s = new Session(); s.ad = ad;
            s.dhsPriv = spk.priv; s.dhsPub = spk.pub; s.rk = sk;
            return s;
        }

        /** Header: ratchet key (32) | previous chain length | message number. */
        public byte[] encrypt(XcPrims p, byte[] plain) throws Exception {
            byte[][] ck = kdfCk(cks); cks = ck[0];
            byte[] header = header(dhsPub, pn, ns); ns++;
            byte[] body = seal(ck[1], concat(ad, header), plain);
            return concat(header, body);
        }

        public byte[] decrypt(XcPrims p, byte[] msg) throws Exception {
            if (msg.length < 40 + 16) throw new SecurityException("message too short");
            byte[] header = Arrays.copyOf(msg, 40);
            byte[] body = Arrays.copyOfRange(msg, 40, msg.length);
            byte[] dh = Arrays.copyOf(header, 32);
            int hpn = readInt(header, 32), hn = readInt(header, 36);
            String key = b64(dh) + ":" + hn;
            byte[] mk = skipped.remove(key);
            if (mk != null) return open(mk, concat(ad, header), body);
            // Work on a copy: a forged message must not change the session.
            Session t = copy();
            if (t.dhr == null || !Arrays.equals(dh, t.dhr)) {
                t.skip(hpn);
                t.pn = t.ns; t.ns = 0; t.nr = 0; t.dhr = dh;
                byte[][] kr = kdfRk(t.rk, p.x25519(t.dhsPriv, t.dhr)); t.rk = kr[0]; t.ckr = kr[1];
                t.dhsPriv = p.x25519Private(); t.dhsPub = p.x25519Public(t.dhsPriv);
                kr = kdfRk(t.rk, p.x25519(t.dhsPriv, t.dhr)); t.rk = kr[0]; t.cks = kr[1];
            }
            t.skip(hn);
            byte[][] ck = kdfCk(t.ckr); t.ckr = ck[0]; t.nr++;
            byte[] plain = open(ck[1], concat(ad, header), body);
            t.copyInto(this);
            return plain;
        }

        private void skip(int until) throws Exception {
            if (ckr == null) return;
            if (nr + MAX_SKIP < until) throw new SecurityException("too many skipped messages");
            while (nr < until) {
                byte[][] ck = kdfCk(ckr); ckr = ck[0];
                skipped.put(b64(dhr) + ":" + nr, ck[1]); nr++;
                if (skipped.size() > MAX_SKIP) skipped.remove(skipped.keySet().iterator().next());
            }
        }

        Session copy() {
            Session s = new Session();
            s.dhsPriv = dhsPriv; s.dhsPub = dhsPub; s.dhr = dhr; s.rk = rk; s.cks = cks; s.ckr = ckr; s.ns = ns; s.nr = nr; s.pn = pn; s.ad = ad;
            s.skipped.putAll(skipped); return s;
        }
        void copyInto(Session s) {
            s.dhsPriv = dhsPriv; s.dhsPub = dhsPub; s.dhr = dhr; s.rk = rk; s.cks = cks; s.ckr = ckr; s.ns = ns; s.nr = nr; s.pn = pn; s.ad = ad;
            s.skipped.clear(); s.skipped.putAll(skipped);
        }

        /** Saved form (kept on the phone, wrapped by an Android Keystore key). */
        public byte[] save() throws IOException {
            ByteArrayOutputStream b = new ByteArrayOutputStream(); DataOutputStream o = new DataOutputStream(b);
            o.writeByte(1);
            for (byte[] x : new byte[][]{dhsPriv, dhsPub, dhr, rk, cks, ckr, ad}) writeBytes(o, x);
            o.writeInt(ns); o.writeInt(nr); o.writeInt(pn);
            o.writeInt(skipped.size());
            for (Map.Entry<String, byte[]> e : skipped.entrySet()) { o.writeUTF(e.getKey()); writeBytes(o, e.getValue()); }
            o.flush(); return b.toByteArray();
        }
        public static Session load(byte[] data) throws IOException {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
            if (in.readByte() != 1) throw new IOException("unknown session version");
            Session s = new Session();
            s.dhsPriv = readBytes(in); s.dhsPub = readBytes(in); s.dhr = readBytes(in); s.rk = readBytes(in); s.cks = readBytes(in); s.ckr = readBytes(in); s.ad = readBytes(in);
            s.ns = in.readInt(); s.nr = in.readInt(); s.pn = in.readInt();
            int n = in.readInt();
            for (int i = 0; i < n; i++) s.skipped.put(in.readUTF(), readBytes(in));
            return s;
        }
    }

    static byte[][] kdfRk(byte[] rk, byte[] dhOut) throws Exception {
        byte[] o = hkdf(dhOut, rk, RK_INFO, 64);
        return new byte[][]{Arrays.copyOf(o, 32), Arrays.copyOfRange(o, 32, 64)};
    }
    static byte[][] kdfCk(byte[] ck) throws Exception {
        if (ck == null) throw new SecurityException("no chain yet");
        return new byte[][]{hmac(ck, new byte[]{2}), hmac(ck, new byte[]{1})};   // [next chain key, message key]
    }
    /** A message key becomes an AES-256 key and a 96-bit nonce (each message key is used once). */
    static byte[] seal(byte[] mk, byte[] ad, byte[] plain) throws Exception {
        byte[] k = hkdf(mk, new byte[32], MK_INFO, 44);
        return gcm(true, Arrays.copyOf(k, 32), Arrays.copyOfRange(k, 32, 44), ad, plain);
    }
    static byte[] open(byte[] mk, byte[] ad, byte[] sealed) throws Exception {
        byte[] k = hkdf(mk, new byte[32], MK_INFO, 44);
        return gcm(false, Arrays.copyOf(k, 32), Arrays.copyOfRange(k, 32, 44), ad, sealed);
    }
    static byte[] header(byte[] dh, int pn, int n) { return concat(dh, intBytes(pn), intBytes(n)); }

    // ───────────────────────── Sender Keys (groups) ─────────────────────────

    /** One sender's key in one group: a hash chain plus a signing key. Sent to each member over 1:1 sessions. */
    public static final class SenderKey {
        public int iteration; public byte[] chain, signPub, signPriv;   // signPriv only on the sender's own phone
        final Map<Integer, byte[]> skipped = new LinkedHashMap<>();
        public static SenderKey create(XcPrims p) throws Exception {
            SenderKey k = new SenderKey(); byte[][] ed = p.ed25519KeyPair();
            k.chain = p.random(32); k.signPriv = ed[0]; k.signPub = ed[1]; return k;
        }
        /** What members receive (no signing secret). */
        public byte[] distribution() { return concat(intBytes(iteration), chain, signPub); }
        public static SenderKey fromDistribution(byte[] d) {
            SenderKey k = new SenderKey(); k.iteration = readInt(d, 0);
            k.chain = Arrays.copyOfRange(d, 4, 36); k.signPub = Arrays.copyOfRange(d, 36, 68); return k;
        }
        public byte[] encrypt(XcPrims p, byte[] groupAd, byte[] plain) throws Exception {
            byte[] mk = hmac(chain, new byte[]{1}); int it = iteration;
            chain = hmac(chain, new byte[]{2}); iteration++;
            byte[] head = intBytes(it);
            byte[] body = sealWith(mk, SK_INFO, concat(groupAd, head), plain);
            byte[] sig = p.ed25519Sign(signPriv, signPub, concat(groupAd, head, body));
            return concat(head, sig, body);
        }
        public byte[] decrypt(XcPrims p, byte[] groupAd, byte[] msg) throws Exception {
            int it = readInt(msg, 0);
            byte[] head = Arrays.copyOf(msg, 4), sig = Arrays.copyOfRange(msg, 4, 68), body = Arrays.copyOfRange(msg, 68, msg.length);
            if (!p.ed25519Verify(signPub, concat(groupAd, head, body), sig)) throw new SecurityException("group message signature is wrong");
            byte[] mk = skipped.remove(it);
            if (mk == null) {
                if (it < iteration) throw new SecurityException("old or repeated group message");
                if (it - iteration > MAX_SKIP) throw new SecurityException("too many skipped group messages");
                while (iteration < it) { skipped.put(iteration, hmac(chain, new byte[]{1})); chain = hmac(chain, new byte[]{2}); iteration++;
                    if (skipped.size() > MAX_SKIP) skipped.remove(skipped.keySet().iterator().next()); }
                mk = hmac(chain, new byte[]{1}); chain = hmac(chain, new byte[]{2}); iteration++;
            }
            return openWith(mk, SK_INFO, concat(groupAd, head), body);
        }
    }

    static byte[] sealWith(byte[] mk, byte[] info, byte[] ad, byte[] plain) throws Exception {
        byte[] k = hkdf(mk, new byte[32], info, 44);
        return gcm(true, Arrays.copyOf(k, 32), Arrays.copyOfRange(k, 32, 44), ad, plain);
    }
    static byte[] openWith(byte[] mk, byte[] info, byte[] ad, byte[] sealed) throws Exception {
        byte[] k = hkdf(mk, new byte[32], info, 44);
        return gcm(false, Arrays.copyOf(k, 32), Arrays.copyOfRange(k, 32, 44), ad, sealed);
    }

    // ───────────────────────── files ─────────────────────────

    public static final int CHUNK = 64 * 1024;

    /**
     * A file: a random 32-byte key (sent inside the encrypted chat message), 64 KiB chunks, each AES-256-GCM with
     * nonce = 8-byte base ‖ 4-byte counter and AD = counter ‖ last-chunk flag, so chunks can't be reordered, dropped
     * or cut short. Returns the key (32) ‖ base nonce (8).
     */
    public static byte[] sealFile(XcPrims p, InputStream in, OutputStream out) throws Exception {
        byte[] key = p.random(32), base = p.random(8);
        byte[] fk = hkdf(key, new byte[32], FILE_INFO, 32);
        byte[] buf = readChunk(in), next;
        int i = 0;
        while (true) {
            next = buf.length == CHUNK ? readChunk(in) : new byte[0];
            boolean last = next.length == 0;
            byte[] ad = concat(intBytes(i), new byte[]{(byte) (last ? 1 : 0)});
            byte[] c = gcm(true, fk, concat(base, intBytes(i)), ad, buf);
            out.write(c);
            if (last) break;
            buf = next; i++;
        }
        return concat(key, base);
    }

    public static void openFile(byte[] keyAndBase, InputStream in, OutputStream out) throws Exception {
        byte[] fk = hkdf(Arrays.copyOf(keyAndBase, 32), new byte[32], FILE_INFO, 32), base = Arrays.copyOfRange(keyAndBase, 32, 40);
        byte[] buf = readN(in, CHUNK + 16), next;
        int i = 0;
        while (true) {
            next = buf.length == CHUNK + 16 ? readN(in, CHUNK + 16) : new byte[0];
            boolean last = next.length == 0;
            byte[] ad = concat(intBytes(i), new byte[]{(byte) (last ? 1 : 0)});
            out.write(gcm(false, fk, concat(base, intBytes(i)), ad, buf));
            if (last) break;
            buf = next; i++;
        }
    }

    // ───────────────────────── safety numbers ─────────────────────────

    /** 60 digits, the same on both phones: 30 from each side (iterated SHA-512 of identity key + user id), lower first. */
    public static String safetyNumber(byte[] myIdentity, String myUid, byte[] theirIdentity, String theirUid) throws Exception {
        String a = half(myIdentity, myUid), b = half(theirIdentity, theirUid);
        String s = a.compareTo(b) <= 0 ? a + b : b + a;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < 60; i += 5) { if (i > 0) out.append(i % 15 == 0 ? "\n" : " "); out.append(s, i, i + 5); }
        return out.toString();
    }
    private static String half(byte[] identity, String uid) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-512");
        byte[] h = concat(new byte[]{0, 0}, identity, uid.getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < 5200; i++) { d.reset(); d.update(h); d.update(identity); h = d.digest(); }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            long v = 0; for (int j = 0; j < 5; j++) v = (v << 8) | (h[i * 5 + j] & 0xFF);
            sb.append(String.format("%05d", v % 100000));
        }
        return sb.toString();
    }

    // ───────────────────────── small helpers ─────────────────────────

    static byte[] intBytes(int v) { return new byte[]{(byte) (v >>> 24), (byte) (v >>> 16), (byte) (v >>> 8), (byte) v}; }
    static int readInt(byte[] b, int o) { return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF); }
    /** Name of a skipped message key (DH public key + counter). Hex, not java.util.Base64: that class needs Android 8
     *  (API 26) and minSdk is 24, so Android 7 crashed when messages came out of order. */
    static String b64(byte[] b) {
        char[] hex = "0123456789abcdef".toCharArray();
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) { sb.append(hex[(x >> 4) & 15]).append(hex[x & 15]); }
        return sb.toString();
    }
    static void writeBytes(DataOutputStream o, byte[] b) throws IOException { if (b == null) { o.writeInt(-1); return; } o.writeInt(b.length); o.write(b); }
    static byte[] readBytes(DataInputStream in) throws IOException { int n = in.readInt(); if (n < 0) return null; byte[] b = new byte[n]; in.readFully(b); return b; }
    static byte[] readChunk(InputStream in) throws IOException { return readN(in, CHUNK); }
    static byte[] readN(InputStream in, int n) throws IOException {
        byte[] b = new byte[n]; int got = 0;
        while (got < n) { int r = in.read(b, got, n - got); if (r < 0) break; got += r; }
        return got == n ? b : Arrays.copyOf(b, got);
    }
}
