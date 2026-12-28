package com.example.streamnest.xc;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 0.9.54: end-to-end encryption of the friends' chats that live in the cloud. Every phone has its own X25519 key that never
 * leaves it. A chat has a random 256-bit key, given to each member's phone in a wrap only that phone can open; messages,
 * photos and voice notes are AES-256-GCM under it. The parts are standard (X25519 from Tink, HKDF-SHA256, AES-GCM); this file
 * only puts them together. Checked on the JVM.
 */
public final class XcChatKeys {
    private XcChatKeys() {}
    private static final byte[] MAGIC = {(byte) 0xE1, 'X', 'C', 1};

    static byte[] utf(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    static byte[] join(byte[]... l) { ByteArrayOutputStream o = new ByteArrayOutputStream(); for (byte[] b : l) o.write(b, 0, b.length); return o.toByteArray(); }

    static byte[] hkdf(byte[] salt, byte[] in, byte[] info) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(salt, "HmacSHA256")); byte[] prk = m.doFinal(in);
        m.init(new SecretKeySpec(prk, "HmacSHA256")); m.update(info); m.update((byte) 1); return m.doFinal();
    }
    static byte[] gcm(int mode, byte[] key, byte[] iv, byte[] aad, byte[] in) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv)); c.updateAAD(aad); return c.doFinal(in);
    }
    /** Fields with their lengths in front, so two different lists never look the same. */
    static byte[] bind(String... f) { ByteArrayOutputStream o = new ByteArrayOutputStream(); for (String s : f) { byte[] b = utf(s); o.write(b.length >>> 8); o.write(b.length); o.write(b, 0, b.length); } return o.toByteArray(); }

    private static byte[] shared(XcPrims p, byte[] a, byte[] aPub, byte[] b, byte[] bPub) throws Exception {
        byte[] s = p.x25519(a, bPub); byte or = 0; for (byte x : s) or |= x; if (or == 0) throw new SecurityException("weak key"); return s;
    }

    /** The chat key [key] for one phone. The sender's own key is part of it, so only that phone can have made the wrap. */
    public static byte[] wrap(XcPrims p, byte[] key, byte[] myPriv, byte[] toPub, String chat, String epoch, String from, String to) throws Exception {
        byte[] e = p.x25519Private(), ePub = p.x25519Public(e), myPub = p.x25519Public(myPriv);
        byte[] k = hkdf(join(ePub, myPub, toPub), join(shared(p, e, ePub, null, toPub), shared(p, myPriv, myPub, null, toPub)), join(utf("xc wrap 1"), bind(chat, epoch, from, to)));
        return join(ePub, gcm(Cipher.ENCRYPT_MODE, k, new byte[12], bind(chat, epoch, from, to), key));   // k is used once: a fixed nonce is fine
    }
    public static byte[] unwrap(XcPrims p, byte[] wrap, byte[] myPriv, byte[] fromPub, String chat, String epoch, String from, String to) throws Exception {
        if (wrap.length != 32 + 32 + 16) throw new SecurityException("bad wrap");
        byte[] ePub = Arrays.copyOf(wrap, 32), myPub = p.x25519Public(myPriv);
        byte[] k = hkdf(join(ePub, fromPub, myPub), join(shared(p, myPriv, myPub, null, ePub), shared(p, myPriv, myPub, null, fromPub)), join(utf("xc wrap 1"), bind(chat, epoch, from, to)));
        return gcm(Cipher.DECRYPT_MODE, k, new byte[12], bind(chat, epoch, from, to), Arrays.copyOfRange(wrap, 32, wrap.length));
    }

    /** magic(4) · epoch(8 letters) · nonce(12) · AES-GCM. [what] says what it is (text, photo, …) and who sent it, so nothing can be passed off as something else. */
    public static byte[] seal(XcPrims p, byte[] key, String chat, String epoch, String from, String what, byte[] plain) throws Exception {
        if (epoch.length() != 8) throw new IllegalArgumentException("epoch");
        byte[] iv = p.random(12);
        return join(MAGIC, utf(epoch), iv, gcm(Cipher.ENCRYPT_MODE, key, iv, bind("xc body 1", chat, epoch, from, what), plain));
    }
    public static byte[] open(byte[] key, String chat, String from, String what, byte[] sealed) throws Exception {
        String epoch = epochOf(sealed); if (epoch == null) throw new SecurityException("not sealed");
        return gcm(Cipher.DECRYPT_MODE, key, Arrays.copyOfRange(sealed, 12, 24), bind("xc body 1", chat, epoch, from, what), Arrays.copyOfRange(sealed, 24, sealed.length));
    }
    /** Which chat key a sealed thing needs; null = it isn't sealed. */
    public static String epochOf(byte[] b) {
        if (b == null || b.length < 40) return null;
        for (int i = 0; i < 4; i++) if (b[i] != MAGIC[i]) return null;
        return new String(b, 4, 8, StandardCharsets.UTF_8);
    }

    /** 60 digits, the same on every phone of the chat while everybody's keys are what they should be. */
    public static String safety(String chat, List<String> phones) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-512");
        byte[] h = bind(new TreeSet<>(phones).toArray(new String[0])); byte[] c = bind("xc safety 1", chat);
        for (int i = 0; i < 5200; i++) { d.update(c); h = d.digest(h); }
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 12; i++) { long v = 0; for (int j = 0; j < 5; j++) v = (v << 8) | (h[i * 5 + j] & 0xFF); s.append(String.format(java.util.Locale.US, "%05d", v % 100000)); }
        return s.toString();
    }
}
