package com.minimalos.shell;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.Key;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * AES-256-GCM. La chiave maestra vive nell'Android Keystore (hardware-backed
 * quando disponibile) e non e' mai esportabile.
 */
public final class Crypto {

    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String ALIAS = "minimalos_master_key";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int TAG_BITS = 128;
    private static final byte[] MAGIC = {'M', 'O', 'S', '1'};

    private Crypto() {
    }

    public static SecretKey masterKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
        keyStore.load(null);
        if (keyStore.containsAlias(ALIAS)) {
            Key key = keyStore.getKey(ALIAS, null);
            if (key instanceof SecretKey) {
                return (SecretKey) key;
            }
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
        generator.init(new KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }

    public static byte[] encrypt(byte[] plain) throws Exception {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, masterKey());
        byte[] iv = cipher.getIV();
        byte[] cipherText = cipher.doFinal(plain);
        byte[] out = new byte[MAGIC.length + 1 + iv.length + cipherText.length];
        System.arraycopy(MAGIC, 0, out, 0, MAGIC.length);
        out[MAGIC.length] = (byte) iv.length;
        System.arraycopy(iv, 0, out, MAGIC.length + 1, iv.length);
        System.arraycopy(cipherText, 0, out, MAGIC.length + 1 + iv.length, cipherText.length);
        return out;
    }

    public static byte[] decrypt(byte[] data) throws Exception {
        int header = MAGIC.length + 1;
        if (data == null || data.length < header) {
            throw new IOException("Formato cifrato non valido");
        }
        for (int i = 0; i < MAGIC.length; i++) {
            if (data[i] != MAGIC[i]) {
                throw new IOException("Formato cifrato non valido");
            }
        }
        int ivLength = data[MAGIC.length] & 0xFF;
        if (ivLength <= 0 || data.length < header + ivLength) {
            throw new IOException("Formato cifrato non valido");
        }
        byte[] iv = new byte[ivLength];
        System.arraycopy(data, header, iv, 0, ivLength);
        byte[] cipherText = new byte[data.length - header - ivLength];
        System.arraycopy(data, header + ivLength, cipherText, 0, cipherText.length);
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, masterKey(), new GCMParameterSpec(TAG_BITS, iv));
        return cipher.doFinal(cipherText);
    }

    /** Cifra in streaming: nessun file viene caricato per intero in memoria. */
    public static void encryptFile(File input, File output) throws Exception {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, masterKey());
        byte[] iv = cipher.getIV();
        try (FileOutputStream stream = new FileOutputStream(output)) {
            stream.write(MAGIC);
            stream.write(iv.length);
            stream.write(iv);
            try (OutputStream out = new CipherOutputStream(stream, cipher);
                 InputStream in = new FileInputStream(input)) {
                copy(in, out);
            }
        }
    }

    /**
     * Decifra in streaming su un file temporaneo: se il tag GCM non e' valido il
     * file di destinazione non viene mai creato.
     */
    public static void decryptFile(File input, File output) throws Exception {
        File temp = new File(output.getAbsolutePath() + ".tmp");
        try (InputStream in = new FileInputStream(input)) {
            byte[] magic = new byte[MAGIC.length];
            if (readFully(in, magic) != magic.length) {
                throw new IOException("Formato cifrato non valido");
            }
            for (int i = 0; i < MAGIC.length; i++) {
                if (magic[i] != MAGIC[i]) {
                    throw new IOException("Formato cifrato non valido");
                }
            }
            int ivLength = in.read();
            if (ivLength <= 0) {
                throw new IOException("Formato cifrato non valido");
            }
            byte[] iv = new byte[ivLength];
            if (readFully(in, iv) != ivLength) {
                throw new IOException("Formato cifrato non valido");
            }
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, masterKey(), new GCMParameterSpec(TAG_BITS, iv));
            try (OutputStream out = new FileOutputStream(temp);
                 InputStream clear = new CipherInputStream(in, cipher)) {
                copy(clear, out);
            }
        } catch (Exception e) {
            temp.delete();
            throw e;
        }
        if (!temp.renameTo(output)) {
            temp.delete();
            throw new IOException("Impossibile scrivere " + output.getName());
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        out.flush();
    }

    private static int readFully(InputStream in, byte[] target) throws IOException {
        int done = 0;
        while (done < target.length) {
            int read = in.read(target, done, target.length - done);
            if (read < 0) {
                break;
            }
            done += read;
        }
        return done;
    }

    public static byte[] readAll(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.max(32, file.length()))) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    public static void writeAll(File file, byte[] data) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Impossibile creare la cartella di destinazione");
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(data);
            out.flush();
            out.getFD().sync();
        }
    }

}
