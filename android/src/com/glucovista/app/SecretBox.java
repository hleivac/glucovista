package com.glucovista.app;

/**
 * Cifrado de secretos, intercambiable: en Android, KeystoreBox (claves no exportables del
 * AndroidKeyStore); en las pruebas del host, una implementación simulada.
 */
public interface SecretBox {
    /** La clave ya no sirve (restauración, cambio de bloqueo de pantalla, almacén reiniciado...). */
    final class KeyLost extends Exception {
        public KeyLost(String m) { super(m); }
    }

    /** El almacén de claves no está disponible en este equipo. */
    final class Unavailable extends Exception {
        public Unavailable(String m) { super(m); }
    }

    String encrypt(String plain) throws Unavailable;

    String decrypt(String blob) throws KeyLost;

    /** Borra la clave (para regenerarla en el próximo cifrado). */
    void reset();
}
