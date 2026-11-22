package com.glucovista.app;

import android.content.Context;
import android.content.SharedPreferences;

/** KeyValue sobre SharedPreferences privadas. */
public final class Prefs implements KeyValue {
    private final SharedPreferences sp;

    public Prefs(Context ctx, String name) {
        sp = ctx.getApplicationContext().getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    @Override public String get(String key, String def) {
        try { return sp.getString(key, def); } catch (ClassCastException e) { return def; }
    }

    @Override public void put(String key, String value) {
        if (value == null) sp.edit().remove(key).apply(); else sp.edit().putString(key, value).apply();
    }

    @Override public void remove(String key) { sp.edit().remove(key).apply(); }

    public boolean getBool(String key, boolean def) {
        try { return sp.getBoolean(key, def); } catch (ClassCastException e) { return def; }
    }

    public void putBool(String key, boolean v) { sp.edit().putBoolean(key, v).apply(); }

    /** null si la clave no está guardada (para distinguir «nunca configurado» de «desactivado»). */
    public Boolean getBoolOrNull(String key) {
        if (!sp.contains(key)) return null;
        try { return sp.getBoolean(key, false); } catch (ClassCastException e) { return null; }
    }
}
