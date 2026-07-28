package com.drtawfik.securebtchat;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * End-to-end encryption session for one Bluetooth link.
 *
 * Handshake: ephemeral ECDH (P-256) -> HKDF-SHA256 -> two directional
 * 256-bit root chain keys plus a shared safety-code fingerprint.
 *
 * Per message: a fresh AES-256 key is derived from the sending chain
 * (symmetric ratchet, forward secrecy), then AES-256-GCM with a random
 * 96-bit IV and the message sequence number as authenticated data
 * (replay / reorder protection). RFCOMM delivers in order, so the
 * receiver requires strictly increasing sequence numbers.
 */
public class CryptoSession {

    private static final byte[] INFO = "SecureBTChat v1".getBytes();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final KeyPair myKeyPair;
    private byte[] sendChain;
    private byte[] recvChain;
    private int sendSeq = 0;
    private int recvSeq = 0;
    private String safetyCode = "";
    private volatile boolean established = false;

    public CryptoSession() throws GeneralSecurityException {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(256);
        myKeyPair = kpg.generateKeyPair();
    }

    public byte[] getPublicKeyEncoded() {
        return myKeyPair.getPublic().getEncoded();
    }

    public boolean isEstablished() {
        return established;
    }

    /** Human-comparable code both parties must see identically (MITM check). */
    public String getSafetyCode() {
        return safetyCode;
    }

    public synchronized void establish(byte[] peerPublicKeyEncoded) throws GeneralSecurityException {
        KeyFactory kf = KeyFactory.getInstance("EC");
        PublicKey peerKey = kf.generatePublic(new X509EncodedKeySpec(peerPublicKeyEncoded));

        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(myKeyPair.getPrivate());
        ka.doPhase(peerKey, true);
        byte[] shared = ka.generateSecret();

        byte[] myPub = getPublicKeyEncoded();
        boolean iAmFirst = compareBytes(myPub, peerPublicKeyEncoded) < 0;
        byte[] first = iAmFirst ? myPub : peerPublicKeyEncoded;
        byte[] second = iAmFirst ? peerPublicKeyEncoded : myPub;

        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        sha.update(first);
        sha.update(second);
        byte[] salt = sha.digest();

        byte[] okm = hkdf(shared, salt, INFO, 96);
        byte[] keyFirst = Arrays.copyOfRange(okm, 0, 32);
        byte[] keySecond = Arrays.copyOfRange(okm, 32, 64);
        byte[] fingerprint = Arrays.copyOfRange(okm, 64, 96);

        sendChain = iAmFirst ? keyFirst : keySecond;
        recvChain = iAmFirst ? keySecond : keyFirst;

        long v = ByteBuffer.wrap(fingerprint, 0, 8).getLong() & 0x7fffffffffffffffL;
        long code = v % 1000000L;
        safetyCode = String.format("%03d-%03d", code / 1000, code % 1000);

        Arrays.fill(shared, (byte) 0);
        established = true;
    }

    /** Output: seq(4) || iv(12) || ciphertext+tag */
    public synchronized byte[] encrypt(byte[] plaintext) throws GeneralSecurityException {
        checkEstablished();
        sendSeq++;
        byte[] msgKey = hmac(sendChain, new byte[]{0x01});
        sendChain = hmac(sendChain, new byte[]{0x02});

        byte[] iv = new byte[12];
        RANDOM.nextBytes(iv);
        byte[] seqBytes = ByteBuffer.allocate(4).putInt(sendSeq).array();

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(msgKey, "AES"), new GCMParameterSpec(128, iv));
        cipher.updateAAD(seqBytes);
        byte[] ct = cipher.doFinal(plaintext);
        Arrays.fill(msgKey, (byte) 0);

        ByteBuffer out = ByteBuffer.allocate(4 + 12 + ct.length);
        out.put(seqBytes).put(iv).put(ct);
        return out.array();
    }

    public synchronized byte[] decrypt(byte[] payload) throws GeneralSecurityException {
        checkEstablished();
        if (payload.length < 4 + 12 + 16) {
            throw new GeneralSecurityException("payload too short");
        }
        ByteBuffer buf = ByteBuffer.wrap(payload);
        int seq = buf.getInt();
        if (seq != recvSeq + 1) {
            throw new GeneralSecurityException("bad sequence (replay or loss): " + seq);
        }
        byte[] iv = new byte[12];
        buf.get(iv);
        byte[] ct = new byte[buf.remaining()];
        buf.get(ct);

        byte[] msgKey = hmac(recvChain, new byte[]{0x01});
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(msgKey, "AES"), new GCMParameterSpec(128, iv));
        cipher.updateAAD(ByteBuffer.allocate(4).putInt(seq).array());
        byte[] pt = cipher.doFinal(ct); // throws AEADBadTagException on tampering

        // Only advance state after successful authentication.
        recvChain = hmac(recvChain, new byte[]{0x02});
        recvSeq = seq;
        Arrays.fill(msgKey, (byte) 0);
        return pt;
    }

    private void checkEstablished() throws GeneralSecurityException {
        if (!established) throw new GeneralSecurityException("session not established");
    }

    // ---- HKDF-SHA256 (RFC 5869) ----

    private static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int length) throws GeneralSecurityException {
        byte[] prk = hmac(salt, ikm);
        byte[] result = new byte[length];
        byte[] t = new byte[0];
        int offset = 0;
        for (byte i = 1; offset < length; i++) {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(prk, "HmacSHA256"));
            mac.update(t);
            mac.update(info);
            mac.update(i);
            t = mac.doFinal();
            int n = Math.min(t.length, length - offset);
            System.arraycopy(t, 0, result, offset, n);
            offset += n;
        }
        return result;
    }

    private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    private static int compareBytes(byte[] a, byte[] b) {
        for (int i = 0; i < Math.min(a.length, b.length); i++) {
            int d = (a[i] & 0xff) - (b[i] & 0xff);
            if (d != 0) return d;
        }
        return a.length - b.length;
    }
}
