package com.glucovista.app;

import android.content.Context;

import java.io.InputStream;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Enumeration;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/**
 * Android 5.0–7.0 no traen las raíces ISRG (Let's Encrypt), que usan muchos sitios Nightscout.
 * Se arma un almacén de confianza con las raíces del sistema MÁS las de assets/certs/.
 * La validación sigue siendo completa: solo se agregan autoridades raíz públicas.
 * Solo se copian las raíces "system:" (no las CA de usuario, que Android 7 ya no acepta por defecto).
 */
public final class ExtraRoots {
    private ExtraRoots() {}

    static final String[] FILES = {"certs/isrg-root-x1.pem", "certs/isrg-root-x2.pem"};

    public static SSLSocketFactory build(Context ctx) {
        try {
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            KeyStore sys = KeyStore.getInstance("AndroidCAStore");
            sys.load(null, null);
            int n = 0;
            Enumeration<String> al = sys.aliases();
            while (al.hasMoreElements()) {
                String a = al.nextElement();
                if (!RedSegura.aliasDeSistema(a)) continue;        // nunca las CA instaladas por el usuario
                Certificate c = sys.getCertificate(a);
                if (c != null) ks.setCertificateEntry("sys" + (n++), c);
            }
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            for (String f : FILES) {
                InputStream in = ctx.getAssets().open(f);
                try {
                    ks.setCertificateEntry(f, cf.generateCertificate(in));
                } finally {
                    in.close();
                }
            }
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, tmf.getTrustManagers(), null);
            return sc.getSocketFactory();
        } catch (Exception e) {
            return null;   // si algo falla se usa la configuración del sistema
        }
    }
}
