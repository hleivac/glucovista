package com.glucovista.app;

import android.content.Context;
import android.os.Build;
import android.security.KeyPairGeneratorSpec;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.math.BigInteger;
import java.security.Key;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.util.Calendar;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.security.auth.x500.X500Principal;

/**
 * Cifrado con claves del AndroidKeyStore (no exportables: nunca salen del equipo).
 * <ul>
 * <li><b>API 23+</b>: clave AES-256 en el AndroidKeyStore, AES/GCM/NoPadding. El IV lo genera
 *     el propio cifrador (aleatorio en cada cifrado). Formato: "g1:" + IV + ":" + cifrado (Base64).</li>
 * <li><b>API 21–22</b>: el AndroidKeyStore de esas versiones no guarda claves AES, solo RSA.
 *     Se usa un par RSA-2048 (KeyPairGeneratorSpec) que <i>envuelve</i> una clave AES-256 aleatoria
 *     por secreto (sobre digital); el dato se cifra con AES/GCM en software. Se eligió el sobre
 *     siempre (y no RSA directo para datos cortos) para tener un solo formato y no depender del
 *     largo del dato (los tokens de sesión superan lo que cabe en un bloque RSA).
 *     Formato: "r1:" + clave envuelta + ":" + IV + ":" + cifrado (Base64).</li>
 * </ul>
 * Si la clave desaparece o queda invalidada, decrypt lanza KeyLost (SecretKeyValue borra los datos
 * y la interfaz pide la contraseña de nuevo). Nunca registra secretos en el log.
 */
public final class KeystoreBox implements SecretBox {
    static final String ALIAS = "glucovista_secretos";
    static final String PROVEEDOR = "AndroidKeyStore";
    private final Context ctx;
    private final SecureRandom azar = new SecureRandom();

    public KeystoreBox(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    private KeyStore almacen() throws Exception {
        KeyStore ks = KeyStore.getInstance(PROVEEDOR);
        ks.load(null);
        return ks;
    }

    @Override
    public synchronized String encrypt(String plain) throws Unavailable {
        try {
            byte[] datos = plain.getBytes("UTF-8");
            if (Build.VERSION.SDK_INT >= 23) {
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.ENCRYPT_MODE, claveAes());
                byte[] ct = c.doFinal(datos);
                return "g1:" + b64(c.getIV()) + ":" + b64(ct);
            }
            PublicKey pub = parRsa().getCertificate(ALIAS).getPublicKey();
            byte[] aes = new byte[32];
            azar.nextBytes(aes);
            byte[] iv = new byte[12];
            azar.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aes, "AES"), new GCMParameterSpec(128, iv));
            byte[] ct = c.doFinal(datos);
            Cipher rsa = cifradorRsa();
            rsa.init(Cipher.ENCRYPT_MODE, pub);
            byte[] envuelta = rsa.doFinal(aes);
            return "r1:" + b64(envuelta) + ":" + b64(iv) + ":" + b64(ct);
        } catch (Exception e) {
            throw new Unavailable("El almacén de claves no está disponible");
        }
    }

    @Override
    public synchronized String decrypt(String blob) throws KeyLost {
        try {
            String[] p = blob.split(":");
            KeyStore ks = almacen();
            if (!ks.containsAlias(ALIAS)) throw new KeyLost("No existe la clave");
            if ("g1".equals(p[0]) && p.length == 3 && Build.VERSION.SDK_INT >= 23) {
                Key k = ks.getKey(ALIAS, null);
                if (k == null) throw new KeyLost("Clave ilegible");
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(128, d64(p[1])));
                return new String(c.doFinal(d64(p[2])), "UTF-8");
            }
            if ("r1".equals(p[0]) && p.length == 4) {
                PrivateKey priv = (PrivateKey) ks.getKey(ALIAS, null);
                if (priv == null) throw new KeyLost("Clave ilegible");
                Cipher rsa = cifradorRsa();
                rsa.init(Cipher.DECRYPT_MODE, priv);
                byte[] aes = rsa.doFinal(d64(p[1]));
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aes, "AES"), new GCMParameterSpec(128, d64(p[2])));
                return new String(c.doFinal(d64(p[3])), "UTF-8");
            }
            throw new KeyLost("Formato desconocido");
        } catch (KeyLost e) {
            throw e;
        } catch (Exception e) {
            // KeyPermanentlyInvalidatedException, UnrecoverableKeyException, AEADBadTagException,
            // BadPaddingException...: la clave ya no corresponde a los datos.
            throw new KeyLost("La clave del almacén ya no sirve");
        }
    }

    @Override
    public synchronized void reset() {
        try {
            KeyStore ks = almacen();
            if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS);
        } catch (Exception ignored) {
            // nada que hacer: se intentará crear una clave nueva al cifrar
        }
    }

    private SecretKey claveAes() throws Exception {
        KeyStore ks = almacen();
        if (ks.containsAlias(ALIAS)) {
            Key k = ks.getKey(ALIAS, null);
            if (k instanceof SecretKey) return (SecretKey) k;
            ks.deleteEntry(ALIAS);   // quedó un par RSA de antes de actualizar el sistema
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVEEDOR);
        kg.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build());
        return kg.generateKey();
    }

    @SuppressWarnings("deprecation")
    private KeyStore parRsa() throws Exception {
        KeyStore ks = almacen();
        if (!ks.containsAlias(ALIAS)) {
            Calendar ini = Calendar.getInstance(), fin = Calendar.getInstance();
            fin.add(Calendar.YEAR, 30);
            KeyPairGeneratorSpec spec = new KeyPairGeneratorSpec.Builder(ctx)
                    .setAlias(ALIAS)
                    .setSubject(new X500Principal("CN=GlucoVista"))
                    .setSerialNumber(BigInteger.ONE)
                    .setStartDate(ini.getTime())
                    .setEndDate(fin.getTime())
                    .setKeySize(2048)
                    .build();
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA", PROVEEDOR);
            kpg.initialize(spec);
            kpg.generateKeyPair();
            ks = almacen();
        }
        return ks;
    }

    /** En API 18–22 las claves privadas del AndroidKeyStore se usan con el proveedor AndroidOpenSSL. */
    private static Cipher cifradorRsa() throws Exception {
        try {
            return Cipher.getInstance("RSA/ECB/PKCS1Padding", "AndroidOpenSSL");
        } catch (Exception e) {
            return Cipher.getInstance("RSA/ECB/PKCS1Padding");
        }
    }

    private static String b64(byte[] b) { return Base64.encodeToString(b, Base64.NO_WRAP); }

    private static byte[] d64(String s) { return Base64.decode(s, Base64.NO_WRAP); }
}
