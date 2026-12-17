package mg.studio;

import android.content.Context;
import android.content.SharedPreferences;

/** Safidy ao amin'ny téléphone (tsy miankina amin'ny projet). */
public final class Settings {
    public static int inputId = -1, outputId = -1, latencyMs = 150, gainPct = 100, countIn = 0;
    public static boolean monitor = true, metronome = false, snap = true;

    public static void load(Context c) {
        SharedPreferences p = c.getSharedPreferences("gasy", 0);
        inputId = p.getInt("in", -1);
        outputId = p.getInt("out", -1);
        latencyMs = p.getInt("lat", 150);
        gainPct = p.getInt("gain", 100);
        countIn = p.getInt("count", 0);
        monitor = p.getBoolean("mon", true);
        metronome = p.getBoolean("metro", false);
        snap = p.getBoolean("snap", true);
    }

    public static void save(Context c) {
        c.getSharedPreferences("gasy", 0).edit()
                .putInt("in", inputId).putInt("out", outputId).putInt("lat", latencyMs)
                .putInt("gain", gainPct).putInt("count", countIn)
                .putBoolean("mon", monitor).putBoolean("metro", metronome).putBoolean("snap", snap)
                .apply();
    }
}
