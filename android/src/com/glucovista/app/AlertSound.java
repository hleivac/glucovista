package com.glucovista.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

/**
 * Reproduce los sonidos de alerta por el flujo de ALARMA (USAGE_ALARM): suenan aunque el
 * teléfono esté en silencio, y respetan el volumen de alarma que el usuario elija en el equipo.
 * Sonidos sintetizados por la app (ToneSynth) o, si el usuario lo eligió, un sonido del sistema
 * (con respaldo al sintetizado si no está disponible).
 */
public final class AlertSound {
    private AlertSound() {}

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static AudioTrack pista;
    private static Ringtone tono;

    private static final Runnable PARAR = new Runnable() { @Override public void run() { stop(); } };

    static AudioAttributes atributos() {
        return new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
    }

    public static synchronized void play(Context ctx, String sonido, int volumen, String uriSistema) {
        stop();
        if (volumen <= 0) return;
        if ("sistema".equals(sonido) && reproducirSistema(ctx, uriSistema)) return;
        if ("sistema".equals(sonido)) sonido = "insistente";
        try {
            short[] pcm = ToneSynth.generar(sonido, volumen);
            AudioFormat fmt = new AudioFormat.Builder()
                    .setSampleRate(ToneSynth.TASA)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build();
            AudioTrack t = new AudioTrack(atributos(), fmt, pcm.length * 2, AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE);
            t.write(pcm, 0, pcm.length);
            t.play();
            pista = t;
            H.postDelayed(PARAR, ToneSynth.duracionMs(sonido) + 300);
        } catch (RuntimeException e) {
            pista = null;   // sin audio disponible: queda la notificación y el aviso en pantalla
        }
    }

    private static boolean reproducirSistema(Context ctx, String uriSistema) {
        try {
            Uri u = uriSistema != null && uriSistema.length() > 0 ? Uri.parse(uriSistema) : RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            if (u == null) return false;
            Ringtone r = RingtoneManager.getRingtone(ctx.getApplicationContext(), u);
            if (r == null) return false;
            r.setAudioAttributes(atributos());
            r.play();
            tono = r;
            H.postDelayed(PARAR, 6000);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static synchronized void stop() {
        H.removeCallbacks(PARAR);
        if (pista != null) {
            try { pista.stop(); } catch (RuntimeException ignored) {}
            pista.release();
            pista = null;
        }
        if (tono != null) {
            try { tono.stop(); } catch (RuntimeException ignored) {}
            tono = null;
        }
    }
}
