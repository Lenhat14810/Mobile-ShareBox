package com.example.shareboxapp.data.supabase;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;

import com.example.shareboxapp.BuildConfig;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class SupabaseSessionStore {
    private static final String KEY_ALIAS = "sharebox.supabase.session.v1";
    private static final int IV_LENGTH = 12;
    private final AtomicFile file;

    SupabaseSessionStore(Context context) {
        this(context, "supabase-session-v1");
    }

    SupabaseSessionStore(Context context, String fileName) {
        file = new AtomicFile(new File(context.getNoBackupFilesDir(), fileName + BuildConfig.SUPABASE_SESSION_SUFFIX));
    }

    String read() throws IOException, GeneralSecurityException {
        if (!file.getBaseFile().exists()) return null;
        byte[] encrypted = file.readFully();
        if (encrypted.length <= IV_LENGTH) {
            clear();
            return null;
        }
        SecretKey key = key(false);
        if (key == null) {
            clear();
            return null;
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, encrypted, 0, IV_LENGTH));
        return new String(cipher.doFinal(encrypted, IV_LENGTH, encrypted.length - IV_LENGTH),
                StandardCharsets.UTF_8);
    }

    void write(String state) throws IOException, GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(true));
        byte[] iv = cipher.getIV();
        if (iv.length != IV_LENGTH) throw new GeneralSecurityException("Unexpected session IV length");
        byte[] encrypted = cipher.doFinal(state.getBytes(StandardCharsets.UTF_8));
        FileOutputStream output = file.startWrite();
        try {
            output.write(iv);
            output.write(encrypted);
            file.finishWrite(output);
        } catch (IOException e) {
            file.failWrite(output);
            throw e;
        } finally {
            Arrays.fill(encrypted, (byte) 0);
        }
    }

    void clear() {
        file.delete();
    }

    private SecretKey key(boolean create) throws GeneralSecurityException, IOException {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        SecretKey existing = (SecretKey) keyStore.getKey(KEY_ALIAS, null);
        if (existing != null || !create) return existing;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }
}
