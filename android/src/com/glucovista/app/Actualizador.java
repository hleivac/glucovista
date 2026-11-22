package com.glucovista.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Calendar;
import java.util.Map;

/**
 * Parte Android de las actualizaciones (la lógica de decisión está en Actualizacion, pura y probada):
 * consulta a GitHub sin credenciales, descarga con redirecciones verificadas host por host,
 * verificación completa de la APK y instalación con PackageInstaller. Sin trabajos en segundo
 * plano: solo se consulta al abrir o volver a la app (máx. 1 vez al día) o cuando el usuario lo pide.
 */
public final class Actualizador {
    private Actualizador() {}

    static final String K_MODO = "upd.modo", K_ULTIMA = "upd.ultima", K_ESPERA = "upd.espera", K_INFO = "upd.info";
    static final String CARPETA = "actualizacion";

    public interface Progreso {
        void avance(long bytes, long total);
        boolean cancelado();
    }

    static volatile boolean descargando;
    static volatile boolean cancelar;

    static boolean automatico(Context ctx) { return !"manual".equals(Gluco.state(ctx).get(K_MODO, "auto")); }

    static void setModo(Context ctx, String modo) { Gluco.state(ctx).put(K_MODO, "manual".equals(modo) ? "manual" : "auto"); }

    static String userAgent() { return "GlucoVista/" + Gluco.VERSION + " (Android " + Build.VERSION.SDK_INT + ")"; }

    // ------------------------------------------------------------------ HTTP con lista blanca
    static final class Respuesta { int codigo; String texto; }

    /**
     * GET con redirecciones manuales: cada destino debe ser https y de un host permitido.
     * destino == null: el cuerpo se devuelve como texto (máx. maxBytes). Con plazo total.
     */
    static Respuesta get(String url, String accept, long maxBytes, OutputStream destino, Progreso p, int plazoMs) throws IOException {
        if (!Actualizacion.urlPermitida(url)) throw new IOException("Dirección no permitida");
        final long fin = System.currentTimeMillis() + plazoMs;
        String actual = url;
        for (int salto = 0; salto <= Actualizacion.MAX_REDIRECCIONES; salto++) {
            final HttpURLConnection c = (HttpURLConnection) new URL(actual).openConnection();
            java.util.TimerTask vigia = new java.util.TimerTask() {
                @Override public void run() { try { c.disconnect(); } catch (Throwable ignored) {} }
            };
            long resta = fin - System.currentTimeMillis();
            if (resta <= 0) throw new java.net.SocketTimeoutException("Plazo agotado");
            VIGIA.schedule(vigia, resta);
            try {
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15000);
                c.setReadTimeout(15000);
                c.setUseCaches(false);
                c.setRequestProperty("Accept", accept);
                c.setRequestProperty("User-Agent", userAgent());
                c.setRequestProperty("Connection", "close");
                int code = c.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String siguiente = Actualizacion.redireccion(actual, c.getHeaderField("Location"));
                    if (siguiente == null) throw new IOException("Redirección a un servidor no permitido");
                    actual = siguiente;
                    continue;
                }
                Respuesta r = new Respuesta();
                r.codigo = code;
                if (code != 200) return r;
                long declarado = c.getContentLength();
                if (declarado > maxBytes) throw new IOException("Archivo demasiado grande");
                InputStream in = c.getInputStream();
                OutputStream out = destino != null ? destino : new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                long total = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > maxBytes) throw new IOException("Archivo demasiado grande");
                    if (System.currentTimeMillis() > fin) throw new java.net.SocketTimeoutException("Plazo agotado");
                    if (p != null && p.cancelado()) throw new java.io.InterruptedIOException("Cancelado");
                    out.write(buf, 0, n);
                    if (p != null) p.avance(total, declarado);
                }
                in.close();
                if (destino == null) r.texto = ((ByteArrayOutputStream) out).toString("UTF-8");
                return r;
            } finally {
                vigia.cancel();
                c.disconnect();
            }
        }
        throw new IOException("Demasiadas redirecciones");
    }

    private static final java.util.Timer VIGIA = new java.util.Timer("gv-act-plazo", true);

    // ------------------------------------------------------------------ búsqueda
    static int versionInstalada(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    static int minutoDelDia() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    /** Resultado para la interfaz: {estado, mensaje, info?}. */
    static Map<String, Object> resultado(String estado, Actualizacion.Info info) {
        Map<String, Object> m = Json.map();
        m.put("estado", estado);
        m.put("mensaje", Actualizacion.mensaje(estado, info));
        if (info != null && Actualizacion.NUEVA.equals(estado)) m.put("info", info.aMapa());
        return m;
    }

    /** Versión nueva ya encontrada (guardada), si sigue siendo más nueva que la instalada. */
    static Actualizacion.Info guardada(Context ctx) {
        Map<String, Object> m = Json.obj(Json.tryParse(Gluco.state(ctx).get(K_INFO, "")));
        if (m == null) return null;
        Actualizacion.Info i = new Actualizacion.Info();
        Double vc = Json.num(m, "versionCode"), sz = Json.num(m, "size"), ms = Json.num(m, "minSdk");
        if (vc == null || sz == null || ms == null) return null;
        i.versionCode = vc.intValue(); i.size = sz.longValue(); i.minSdk = ms.intValue();
        i.versionName = Json.str(m, "versionName"); i.apk = Json.str(m, "apk");
        i.sha256 = Actualizacion.hex64(Json.str(m, "sha256")); i.certSha256 = Actualizacion.hex64(Json.str(m, "certSha256"));
        i.notas = Json.str(m, "notas"); i.urlApk = Json.str(m, "urlApk");
        if (i.sha256 == null || i.certSha256 == null || !Actualizacion.urlPermitida(i.urlApk) || i.apk == null) return null;
        if (!Actualizacion.NUEVA.equals(Actualizacion.comparar(i, versionInstalada(ctx), Build.VERSION.SDK_INT))) return null;
        return i;
    }

    private static void guardar(Context ctx, Actualizacion.Info i) {
        if (i == null) { Gluco.state(ctx).remove(K_INFO); return; }
        Map<String, Object> m = i.aMapa();
        m.put("apk", i.apk); m.put("sha256", i.sha256); m.put("certSha256", i.certSha256); m.put("urlApk", i.urlApk);
        Gluco.state(ctx).put(K_INFO, Json.write(m));
    }

    private static long largo(Context ctx, String k) {
        try { return Long.parseLong(Gluco.state(ctx).get(k, "0")); } catch (NumberFormatException e) { return 0; }
    }

    /**
     * manual=false: búsqueda automática (máx. 1 vez al día, solo con el ajuste en Automático; si no
     * toca, devuelve la versión nueva ya conocida o «omitida»). Nunca lanza excepciones.
     */
    static synchronized Map<String, Object> buscar(Context ctx, boolean manual) {
        try {
            long ahora = System.currentTimeMillis() / 1000L;
            long espera = largo(ctx, K_ESPERA), ultima = largo(ctx, K_ULTIMA);
            if (manual ? !Actualizacion.manualPermitida(espera, ahora) : !Actualizacion.tocaBuscar(automatico(ctx), ultima, espera, ahora)) {
                Actualizacion.Info g = guardada(ctx);
                if (g != null) return resultado(Actualizacion.NUEVA, g);
                return resultado(manual ? Actualizacion.LIMITE : Actualizacion.OMITIDA, null);
            }
            Respuesta r;
            try {
                r = get(Actualizacion.ENDPOINT, "application/vnd.github+json", 512 * 1024, null, null, Actualizacion.PLAZO_CONSULTA_MS);
            } catch (IOException e) {
                return resultado(Actualizacion.SIN_RED, null);
            }
            Gluco.state(ctx).put(K_ULTIMA, String.valueOf(ahora));
            String e = Actualizacion.estadoHttp(r.codigo);
            if (Actualizacion.esperarTrasHttp(r.codigo)) Gluco.state(ctx).put(K_ESPERA, String.valueOf(Actualizacion.manana(ahora, minutoDelDia())));
            if (e != null) { guardar(ctx, null); return resultado(e, null); }
            Actualizacion.Release rel = Actualizacion.leerRelease(r.texto);
            if (rel == null) return resultado(Actualizacion.NO_PUBLICADO, null);     // release sin el formato de GlucoVista
            Respuesta rj;
            try {
                rj = get(rel.urlJson, "application/octet-stream", Actualizacion.MAX_JSON, null, null, Actualizacion.PLAZO_CONSULTA_MS);
            } catch (IOException ex) {
                return resultado(Actualizacion.SIN_RED, null);
            }
            if (rj.codigo != 200) return resultado(Actualizacion.ERROR, null);
            Actualizacion.Info info = Actualizacion.leerInfo(rj.texto, rel);
            String estado = Actualizacion.comparar(info, versionInstalada(ctx), Build.VERSION.SDK_INT);
            guardar(ctx, Actualizacion.NUEVA.equals(estado) ? info : null);
            return resultado(estado, info);
        } catch (Throwable t) {
            return resultado(Actualizacion.ERROR, null);
        }
    }

    // ------------------------------------------------------------------ descarga y verificación
    static File carpeta(Context ctx) {
        File d = new File(ctx.getCacheDir(), CARPETA);
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    /** Borra descargas anteriores (no mientras se descarga). */
    static void limpiar(Context ctx) {
        if (descargando) return;
        File[] fs = carpeta(ctx).listFiles();
        if (fs != null) for (File f : fs) f.delete();
    }

    static String hex(byte[] d) { return Hash.hex(d); }

    static String sha256(File f) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            InputStream in = new FileInputStream(f);
            try {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            } finally {
                in.close();
            }
            return hex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    @SuppressWarnings("deprecation")
    static String certSha256(PackageInfo pi) {
        if (pi == null) return null;
        Signature[] s = null;
        if (Build.VERSION.SDK_INT >= 28 && pi.signingInfo != null) s = pi.signingInfo.getApkContentsSigners();   // firmantes actuales
        if (s == null || s.length == 0) s = pi.signatures;
        if (s == null || s.length != 1) return null;     // GlucoVista tiene un solo firmante
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(s[0].toByteArray()));
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    static int flagsFirma() {
        return Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
    }

    /** Verifica la APK descargada. null = válida; si no, el motivo. */
    @SuppressWarnings("deprecation")
    static String verificarArchivo(Context ctx, File f, Actualizacion.Info info) {
        try {
            PackageManager pm = ctx.getPackageManager();
            PackageInfo nuevo = pm.getPackageArchiveInfo(f.getAbsolutePath(), flagsFirma());
            PackageInfo app = pm.getPackageInfo(ctx.getPackageName(), flagsFirma());
            if (nuevo == null) return "El archivo descargado no es una APK válida.";
            int minSdk = (Build.VERSION.SDK_INT >= 24 && nuevo.applicationInfo != null) ? nuevo.applicationInfo.minSdkVersion : 0;
            return Actualizacion.verificar(sha256(f), info, f.length(), nuevo.packageName, nuevo.versionCode, app.versionCode,
                    certSha256(nuevo), certSha256(app), minSdk, Build.VERSION.SDK_INT);
        } catch (Exception e) {
            return "No se pudo verificar el archivo descargado.";
        }
    }

    /** Descarga y verifica. Devuelve el archivo listo para instalar o lanza IOException con el motivo. */
    static File descargar(Context ctx, final Progreso p) throws IOException {
        Actualizacion.Info info = guardada(ctx);
        if (info == null) throw new IOException("No hay una versión nueva para descargar.");
        if (descargando) throw new IOException("Ya hay una descarga en curso.");
        limpiar(ctx);
        descargando = true;
        cancelar = false;
        File parte = new File(carpeta(ctx), info.apk + ".parte");
        File apk = new File(carpeta(ctx), info.apk);
        try {
            OutputStream out = new FileOutputStream(parte);
            Respuesta r;
            try {
                r = get(info.urlApk, "application/octet-stream", Math.min(info.size, Actualizacion.MAX_APK), out, p, Actualizacion.PLAZO_DESCARGA_MS);
            } finally {
                out.close();
            }
            if (r.codigo != 200) throw new IOException("GitHub respondió con un error (HTTP " + r.codigo + ").");
            if (!parte.renameTo(apk)) throw new IOException("No se pudo guardar la descarga.");
            String motivo = verificarArchivo(ctx, apk, info);
            if (motivo != null) {
                apk.delete();
                throw new IOException(motivo);
            }
            return apk;
        } catch (java.io.InterruptedIOException e) {
            parte.delete();
            throw new IOException(cancelar ? "Descarga cancelada." : "La descarga tardó demasiado.");
        } catch (IOException e) {
            parte.delete();
            String m = e.getMessage();
            if (m == null || m.startsWith("Unable") || e instanceof java.net.UnknownHostException) m = "Sin conexión: no se pudo descargar.";
            throw new IOException(m);
        } finally {
            descargando = false;
        }
    }

    /** APK ya descargada y verificada (si existe). */
    static File descargada(Context ctx) {
        Actualizacion.Info info = guardada(ctx);
        if (info == null) return null;
        File f = new File(carpeta(ctx), info.apk);
        return f.isFile() ? f : null;
    }

    // ------------------------------------------------------------------ instalación
    /** ¿Puede esta app pedir instalaciones? (Android 8+: «Instalar apps desconocidas»). */
    static boolean puedeInstalar(Context ctx) {
        return Build.VERSION.SDK_INT < 26 || ctx.getPackageManager().canRequestPackageInstalls();
    }

    /**
     * Instala con PackageInstaller (todas las versiones). Vuelve a verificar el archivo justo antes.
     * Devuelve "permiso" (falta autorizar la instalación), "iniciada" o lanza IOException.
     */
    static String instalar(Context ctx, File apk) throws IOException {
        Actualizacion.Info info = guardada(ctx);
        String motivo = info == null ? "No hay una versión nueva para instalar." : verificarArchivo(ctx, apk, info);
        if (motivo != null) { apk.delete(); throw new IOException(motivo); }
        if (!puedeInstalar(ctx)) return "permiso";
        PackageInstaller pi = ctx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(ctx.getPackageName());
        sp.setSize(apk.length());
        if (Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(sp);
        PackageInstaller.Session s = pi.openSession(id);
        try {
            OutputStream out = s.openWrite("glucovista.apk", 0, apk.length());
            InputStream in = new FileInputStream(apk);
            try {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                s.fsync(out);
            } finally {
                in.close();
                out.close();
            }
            Intent i = new Intent(ctx, InstallStatusReceiver.class).setAction(InstallStatusReceiver.ACCION);
            // PackageInstaller completa el intent con el estado: en Android 12+ debe ser MUTABLE (es explícito).
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent pendiente = PendingIntent.getBroadcast(ctx, id, i, flags);
            s.commit(pendiente.getIntentSender());
            return "iniciada";
        } catch (IOException | RuntimeException e) {
            s.abandon();
            throw new IOException("No se pudo iniciar la instalación.");
        } finally {
            s.close();
        }
    }
}
