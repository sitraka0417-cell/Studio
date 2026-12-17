package mg.studio;

/** Chaîne d'effets vonona ho an'ny hira, rap, poème, voix off... Apetraka amin'ny piste. */
public final class Presets {
    public static final String[] NAMES = {"🎤 Hira", "🎤 Hira + Auto-tune", "🎤 Rap", "📖 Poème", "🗣 Voix off",
            "🎧 Podcast", "📻 Radio / téléphone", "🧼 Nettoyage fotsiny"};
    public static final String[] DESC = {
            "Feo madio, mamirapiratra, reverb malefaka",
            "Toy ny Hira, miampy auto-tune",
            "Feo mivaingana, echo fohy",
            "Mafana, reverb lehibe malefaka",
            "Mazava sy matanjaka, tsy misy reverb",
            "Voadio ho an'ny resaka",
            "Feo radio na téléphone",
            "Noise réduction sy filtre fotsiny"};

    private static Fx f(int type, float... p) { return new Fx(type, p); }

    public static Fx[] chain(int i) {
        switch (i) {
            case 0: return new Fx[]{f(Fx.DENOISE, 60), f(Fx.HP, 90), f(Fx.EQ, 0, 1, 3), f(Fx.GATE, -50),
                    f(Fx.COMP, -18, 3, 2), f(Fx.REVERB, 20, 50)};
            case 1: return new Fx[]{f(Fx.DENOISE, 60), f(Fx.AUTOTUNE, -1, 1, 80), f(Fx.HP, 90), f(Fx.EQ, 0, 1, 3),
                    f(Fx.GATE, -50), f(Fx.COMP, -18, 3, 2), f(Fx.REVERB, 20, 50)};
            case 2: return new Fx[]{f(Fx.DENOISE, 60), f(Fx.HP, 100), f(Fx.EQ, -2, 2, 2), f(Fx.GATE, -48),
                    f(Fx.COMP, -20, 4, 3), f(Fx.ECHO, 160, 15, 12), f(Fx.REVERB, 6, 30)};
            case 3: return new Fx[]{f(Fx.DENOISE, 60), f(Fx.HP, 80), f(Fx.EQ, 2, 1, 1), f(Fx.GATE, -52),
                    f(Fx.COMP, -22, 3, 2), f(Fx.REVERB, 30, 70)};
            case 4: return new Fx[]{f(Fx.DENOISE, 80), f(Fx.HP, 85), f(Fx.EQ, 2, 1, 2), f(Fx.GATE, -48),
                    f(Fx.COMP, -18, 4, 3)};
            case 5: return new Fx[]{f(Fx.DENOISE, 80), f(Fx.HP, 80), f(Fx.EQ, 1, 0, 2), f(Fx.GATE, -45),
                    f(Fx.COMP, -20, 3, 3)};
            case 6: return new Fx[]{f(Fx.DENOISE, 40), f(Fx.HP, 400), f(Fx.EQ, -12, 4, -10), f(Fx.COMP, -20, 4, 3)};
            default: return new Fx[]{f(Fx.DENOISE, 70), f(Fx.HP, 80), f(Fx.GATE, -50)};
        }
    }
}
