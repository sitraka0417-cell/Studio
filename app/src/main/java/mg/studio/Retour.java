package mg.studio;

/** Retour direct micro -> casque (AAudio low-latency, natif). Raha tsy mandeha dia miverina amin'ny fomba Java. */
public final class Retour {
    private static boolean loaded;
    private static boolean active;
    public static volatile int lastLatencyMs;
    public static volatile boolean lastLowLatency;

    static {
        try {
            System.loadLibrary("gasyrt");
            loaded = true;
        } catch (Throwable t) {
            loaded = false;
        }
    }

    private static native int nStart(int inId, int outId, int source);
    private static native void nStop();
    private static native void nSet(boolean on, float gain);

    private Retour() { }

    public static boolean available() { return loaded; }

    public static synchronized boolean start(int inId, int outId, int source) {
        if (!loaded) return false;
        stop();
        try {
            int r = nStart(inId, outId, source);
            if (r < 0) return false;
            lastLowLatency = (r & 3) == 3;
            lastLatencyMs = r >> 2;
            active = true;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static synchronized void stop() {
        if (!active) return;
        active = false;
        try {
            nStop();
        } catch (Throwable ignored) {
        }
    }

    public static void set(boolean on, float gain) {
        if (!active) return;
        try {
            nSet(on, gain);
        } catch (Throwable ignored) {
        }
    }
}
