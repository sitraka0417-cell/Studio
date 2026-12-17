package mg.studio;

import android.media.AudioDeviceInfo;
import android.media.AudioManager;

import java.util.ArrayList;
import java.util.List;

/** Fisafidianana micro (entrée) sy casque / appareil (sortie). */
public final class Devices {
    static boolean isHeadset(int t) {
        return t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                || t == AudioDeviceInfo.TYPE_USB_HEADSET || t == AudioDeviceInfo.TYPE_USB_DEVICE
                || t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || t == 26;
    }

    private static boolean wanted(AudioDeviceInfo d) {
        int t = d.getType();
        return t == AudioDeviceInfo.TYPE_BUILTIN_MIC || t == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                || t == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE || isHeadset(t);
    }

    public static List<AudioDeviceInfo> list(AudioManager am, boolean input) {
        List<AudioDeviceInfo> l = new ArrayList<>();
        for (AudioDeviceInfo d : am.getDevices(input ? AudioManager.GET_DEVICES_INPUTS : AudioManager.GET_DEVICES_OUTPUTS))
            if (wanted(d)) l.add(d);
        return l;
    }

    public static AudioDeviceInfo find(AudioManager am, int id, boolean input) {
        if (id < 0) return null;
        for (AudioDeviceInfo d : am.getDevices(input ? AudioManager.GET_DEVICES_INPUTS : AudioManager.GET_DEVICES_OUTPUTS))
            if (d.getId() == id) return d;
        return null;
    }

    public static String label(AudioDeviceInfo d) {
        String name = d.getProductName() == null ? "" : d.getProductName().toString();
        String s;
        switch (d.getType()) {
            case AudioDeviceInfo.TYPE_BUILTIN_MIC: return "📱 Micro an'ny appareil";
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return "📱 Haut-parleur an'ny appareil";
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE: return "📱 Écouteur (antso) an'ny appareil";
            case AudioDeviceInfo.TYPE_WIRED_HEADSET: s = "🎧 Casque misy micro (fil)"; break;
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES: s = "🎧 Casque (fil)"; break;
            case AudioDeviceInfo.TYPE_USB_HEADSET: s = "🎧 Casque USB"; break;
            case AudioDeviceInfo.TYPE_USB_DEVICE: s = "🔌 USB"; break;
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: s = "🎧 Bluetooth"; break;
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: s = "🎧 Bluetooth (micro)"; break;
            default: s = "🎧 Fitaovana"; break;
        }
        return name.isEmpty() ? s : s + " – " + name;
    }

    public static boolean headphonesConnected(AudioManager am) {
        for (AudioDeviceInfo d : list(am, false)) if (isHeadset(d.getType())) return true;
        return false;
    }

    /** Azo antoka ny mandre ny feo ao amin'ny casque (tsy hisy fiverenana feo). */
    public static boolean monitorSafe(AudioManager am, int outputId) {
        if (outputId >= 0) {
            AudioDeviceInfo d = find(am, outputId, false);
            return d != null && isHeadset(d.getType());
        }
        return headphonesConnected(am);
    }

    /** Safidio ny casque (sortie sy micro). Mamerina false raha tsy hita ny casque. */
    public static boolean useHeadset(AudioManager am) {
        AudioDeviceInfo out = null, in = null, mic = null;
        for (AudioDeviceInfo d : list(am, false)) if (out == null && isHeadset(d.getType())) out = d;
        if (out == null) return false;
        for (AudioDeviceInfo d : list(am, true)) {
            int t = d.getType();
            if (in == null && (t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_USB_HEADSET
                    || t == AudioDeviceInfo.TYPE_USB_DEVICE || t == 26)) in = d;
            if (mic == null && t == AudioDeviceInfo.TYPE_BUILTIN_MIC) mic = d;
        }
        Settings.outputId = out.getId();
        Settings.inputId = in != null ? in.getId() : mic != null ? mic.getId() : -1;
        return true;
    }

    public static void useDevice(AudioManager am) {
        Settings.outputId = -1;
        Settings.inputId = -1;
        for (AudioDeviceInfo d : list(am, false)) if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) Settings.outputId = d.getId();
        for (AudioDeviceInfo d : list(am, true)) if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) Settings.inputId = d.getId();
    }
}
