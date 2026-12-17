package mg.studio;

/** Effet iray ao amin'ny piste. Ny effet dia azo ovaina, tsy alefa na esorina foana. */
public final class Fx {
    public static final int DENOISE = 0, AUTOTUNE = 1, HP = 2, EQ = 3, GATE = 4, COMP = 5, GAIN = 6, ECHO = 7, REVERB = 8, COUNT = 9;
    public static final String[] NAMES = {"Noise réduction", "Auto-tune", "Filtre grave (HP)", "EQ 3 bandes",
            "Noise gate", "Compresseur", "Gain", "Echo", "Reverb"};
    public static final String[] ICONS = {"🧹", "🎯", "📉", "🎛", "🚪", "🗜", "🔊", "🔁", "🏛"};
    public static final String[][] LABELS = {
            {"Herin'ny réduction"},
            {"Tonalité (-1 = hita ho azy)", "Gamme (0 chromatique, 1 majeur, 2 mineur)", "Herin'ny auto-tune"},
            {"Fréquence"},
            {"Grave", "Médium", "Aigu"},
            {"Seuil"},
            {"Seuil", "Ratio", "Makeup"},
            {"Gain"},
            {"Délai", "Feedback", "Mélange"},
            {"Quantité", "Haben'ny efitra"}};
    public static final String[][] UNITS = {
            {" %"}, {"", "", " %"}, {" Hz"}, {" dB", " dB", " dB"}, {" dB"}, {" dB", " :1", " dB"}, {" dB"},
            {" ms", " %", " %"}, {" %", " %"}};
    public static final int[][][] RANGE = {
            {{0, 100}},
            {{-1, 11}, {0, 2}, {0, 100}},
            {{20, 400}},
            {{-12, 12}, {-12, 12}, {-12, 12}},
            {{-80, -20}},
            {{-40, 0}, {1, 10}, {0, 12}},
            {{-24, 24}},
            {{50, 1000}, {0, 90}, {0, 100}},
            {{0, 100}, {0, 100}}};
    private static final float[][] DEF = {
            {60}, {-1, 1, 80}, {90}, {0, 0, 0}, {-48}, {-18, 3, 2}, {0}, {300, 30, 25}, {25, 50}};
    private static final String[] KEYS = {"Do", "Do#", "Ré", "Ré#", "Mi", "Fa", "Fa#", "Sol", "Sol#", "La", "La#", "Si"};

    public final int type;
    public boolean on = true;
    public final float[] p;

    public Fx(int type, float... params) {
        this.type = type;
        this.p = params.length > 0 ? params.clone() : DEF[type].clone();
    }

    public Fx copy() {
        Fx f = new Fx(type, p);
        f.on = on;
        return f;
    }

    /** Effet mavesatra: voaisa eo ambadika (cache), tsy mivantana. */
    public boolean offline() { return type <= AUTOTUNE; }

    public String summary() {
        switch (type) {
            case DENOISE: return Math.round(p[0]) + "%";
            case AUTOTUNE: {
                int k = Math.round(p[0]), s = Math.round(p[1]);
                return (k < 0 ? "auto" : KEYS[k % 12]) + (s == 1 ? " majeur" : s == 2 ? " mineur" : " chromatique") + " • " + Math.round(p[2]) + "%";
            }
            case HP: return Math.round(p[0]) + " Hz";
            case EQ: return "G " + Math.round(p[0]) + "  M " + Math.round(p[1]) + "  A " + Math.round(p[2]);
            case GATE: return Math.round(p[0]) + " dB";
            case COMP: return Math.round(p[0]) + " dB • " + Math.round(p[1]) + ":1";
            case GAIN: return Math.round(p[0]) + " dB";
            case ECHO: return Math.round(p[0]) + " ms • " + Math.round(p[2]) + "%";
            default: return Math.round(p[0]) + "%";
        }
    }
}
