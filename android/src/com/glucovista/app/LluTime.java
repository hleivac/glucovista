package com.glucovista.app;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fechas de LibreLinkUp: "M/d/yyyy h:mm:ss AM/PM".
 * FactoryTimestamp viene en UTC; Timestamp en la hora local del teléfono del paciente.
 * Si no se puede leer, se devuelve null (la lectura se considerará vieja).
 */
public final class LluTime {
    private LluTime() {}

    private static final Pattern P = Pattern.compile(
            "^\\s*(\\d{1,2})/(\\d{1,2})/(\\d{4})\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?\\s*(?:([AaPp])\\.?\\s*[Mm]\\.?)?\\s*$");

    public static Long parseUtc(String text) {
        return parse(text, TimeZone.getTimeZone("UTC"));
    }

    /** Devuelve epoch en segundos o null si el texto no es una fecha válida. */
    public static Long parse(String text, TimeZone tz) {
        if (text == null) return null;
        Matcher m = P.matcher(text);
        if (!m.matches()) return null;
        int month = Integer.parseInt(m.group(1));
        int day = Integer.parseInt(m.group(2));
        int year = Integer.parseInt(m.group(3));
        int hour = Integer.parseInt(m.group(4));
        int min = Integer.parseInt(m.group(5));
        int sec = m.group(6) == null ? 0 : Integer.parseInt(m.group(6));
        String ampm = m.group(7);
        if (month < 1 || month > 12 || day < 1 || day > 31 || min > 59 || sec > 59 || year < 2000 || year > 2100) return null;
        if (ampm != null) {
            if (hour < 1 || hour > 12) return null;
            boolean pm = ampm.equalsIgnoreCase("p");
            if (hour == 12) hour = pm ? 12 : 0;
            else if (pm) hour += 12;
        } else if (hour > 23) {
            return null;
        }
        GregorianCalendar c = new GregorianCalendar(tz == null ? TimeZone.getTimeZone("UTC") : tz);
        c.setLenient(false);
        c.clear();
        c.set(year, month - 1, day, hour, min, sec);
        try {
            return c.getTimeInMillis() / 1000L;
        } catch (IllegalArgumentException e) {
            return null; // p. ej. 31 de febrero
        }
    }

    /** Utilidad para pruebas: formatea epoch (s) en UTC como lo hace LibreLinkUp. */
    public static String formatUtc(long epochSec) {
        GregorianCalendar c = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(epochSec * 1000L);
        int h = c.get(Calendar.HOUR_OF_DAY);
        int h12 = h % 12 == 0 ? 12 : h % 12;
        return (c.get(Calendar.MONTH) + 1) + "/" + c.get(Calendar.DAY_OF_MONTH) + "/" + c.get(Calendar.YEAR) + " "
                + h12 + ":" + two(c.get(Calendar.MINUTE)) + ":" + two(c.get(Calendar.SECOND)) + (h < 12 ? " AM" : " PM");
    }

    private static String two(int v) { return v < 10 ? "0" + v : String.valueOf(v); }
}
