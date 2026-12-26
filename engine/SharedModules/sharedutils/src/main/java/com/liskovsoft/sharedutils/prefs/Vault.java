package com.liskovsoft.sharedutils.prefs;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * VIDORA: encrypts what the engine saves about the Google account. The data key is itself encrypted with a key
 * that never leaves the phone's key store, so a copy of the app's files is useless elsewhere.
 */
final class Vault {
    private static final String MARK = "v1:";
    private static final String ALIAS = "vidora_vault";
    private static SecretKey sKey;

    private Vault() {}

    static String seal(Context context, String text) {
        if (text == null) return null;
        try {
            return MARK + encrypt(key(context, true), text.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            // Never fall back to plain text: signing in again is better than a readable login.
            android.util.Log.e("Vault", "Not saved: " + e.getClass().getSimpleName());
            return null;
        }
    }

    static String open(Context context, String text) {
        if (text == null || !text.startsWith(MARK)) return null;
        try {
            SecretKey key = key(context, false);
            return key == null ? null : new String(decrypt(key, text.substring(MARK.length())), StandardCharsets.UTF_8);
        } catch (Exception e) {
            android.util.Log.e("Vault", "Not readable: " + e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * The key store of a phone is a separate program. It can be busy or restarting for a moment, above all right after
     * the phone or the app was updated. That must never cost the user the login: so ask again a few times, and make a
     * new key only for writing, and only if the old one is certainly gone.
     */
    private static synchronized SecretKey key(Context context, boolean make) throws Exception {
        if (sKey != null) return sKey;
        String wrapped = context.getSharedPreferences("vault", Context.MODE_PRIVATE).getString("key", null);
        if (wrapped != null) {
            boolean gone = false;
            Exception last = null;
            for (int pause : new int[]{0, 150, 400, 1000}) {
                if (pause > 0) Thread.sleep(pause);
                try {
                    KeyStore store = KeyStore.getInstance("AndroidKeyStore");
                    store.load(null);
                    SecretKey master = (SecretKey) store.getKey(ALIAS, null);
                    gone = master == null;
                    if (master != null) return sKey = new SecretKeySpec(decrypt(master, wrapped), "AES");
                } catch (Exception e) {
                    last = e;
                    gone = e instanceof javax.crypto.AEADBadTagException || e instanceof android.security.keystore.KeyPermanentlyInvalidatedException;
                }
            }
            if (!gone) throw last != null ? last : new java.security.KeyStoreException("busy");
            android.util.Log.e("Vault", "The old key is gone");
        }
        return make ? fresh(context) : null;
    }

    private static SecretKey fresh(Context context) throws Exception {
        SharedPreferences prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE);
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        SecretKey master = generator.generateKey();
        byte[] data = new byte[32];
        new SecureRandom().nextBytes(data);
        prefs.edit().putString("key", encrypt(master, data)).commit();
        return sKey = new SecretKeySpec(data, "AES");
    }

    private static String encrypt(SecretKey key, byte[] data) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] secret = cipher.doFinal(data), iv = cipher.getIV(), all = new byte[12 + secret.length];
        System.arraycopy(iv, 0, all, 0, 12);
        System.arraycopy(secret, 0, all, 12, secret.length);
        return Base64.encodeToString(all, Base64.NO_WRAP);
    }

    private static byte[] decrypt(SecretKey key, String text) throws Exception {
        byte[] all = Base64.decode(text, Base64.NO_WRAP);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, all, 0, 12));
        return cipher.doFinal(all, 12, all.length - 12);
    }
}
