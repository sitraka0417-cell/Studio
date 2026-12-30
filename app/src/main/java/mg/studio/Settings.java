package mg.studio;

import android.content.Context;
import android.content.SharedPreferences;

/** Safidy ao amin'ny téléphone (tsy miankina amin'ny projet). */
public final class Settings {
    public static int inputId = -1, outputId = -1, latencyMs = 150, gainPct = 100, countIn = 0, monitorPct = 60;
    public static boolean monitor = false, metronome = false, snap = true;
    /** 0 = retour direct (haingana, tsy misy effet); 1 = miaraka amin'ny effet an'ny piste (tara kokoa). */
    public static int monitorMode = 0;

    public static void load(Context c) {
        SharedPreferences p = c.getSharedPreferences("gasy", 0);
        inputId = p.getInt("in", -1);
        outputId = p.getInt("out", -1);
        latencyMs = p.getInt("lat", 150);
        gainPct = p.getInt("gain", 100);
        countIn = p.getInt("count", 0);
        monitor = p.getBoolean("mon2", false);
        monitorPct = p.getInt("monvol", 60);
        monitorMode = p.getInt("monmode", 0);
        metronome = p.getBoolean("metro", false);
        snap = p.getBoolean("snap", true);
    }

    public static void save(Context c) {
        c.getSharedPreferences("gasy", 0).edit()
                .putInt("in", inputId).putInt("out", outputId).putInt("lat", latencyMs)
                .putInt("gain", gainPct).putInt("count", countIn)
                .putInt("monmode", monitorMode).putBoolean("mon2", monitor).putInt("monvol", monitorPct).putBoolean("metro", metronome).putBoolean("snap", snap)
                .apply();
    }
}
