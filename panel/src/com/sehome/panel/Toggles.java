package com.sehome.panel;

import android.app.NotificationManager;
import android.bluetooth.BluetoothAdapter;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.location.LocationManager;
import android.media.AudioManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.nfc.NfcAdapter;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

/**
 * Quick toggles. Where Android 10 lets a normal app change a setting it is
 * toggled directly; otherwise the tap opens the matching system page.
 */
final class Toggles {
    static final int WIFI = 0, SOUND = 1, BLUETOOTH = 2, ROTATE = 3, FLASH = 4,
            AIRPLANE = 5, DATA = 6, LOCATION = 7, DND = 8, POWER = 9,
            HOTSPOT = 10, NFC = 11, SYNC = 12, BLUELIGHT = 13, CAST = 14;
    static final int COUNT = 15;
    /** Shown in the collapsed row (Samsung Experience order). */
    static final int[] FIRST_ROW = {WIFI, SOUND, BLUETOOTH, ROTATE, FLASH, AIRPLANE};
    /** Expanded grid order, 4 columns x 3 rows per page, as on Samsung Experience 9. */
    static final int[] GRID = {WIFI, SOUND, BLUETOOTH, ROTATE, FLASH, AIRPLANE, POWER, DATA,
            LOCATION, DND, BLUELIGHT, HOTSPOT, NFC, SYNC, CAST};

    private final Context ctx;
    private boolean torchOn;
    private String torchId;

    Toggles(Context ctx) {
        this.ctx = ctx;
        try {
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            for (String id : cm.getCameraIdList()) {
                Boolean f = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (f != null && f) { torchId = id; break; }
            }
            cm.registerTorchCallback(new CameraManager.TorchCallback() {
                @Override public void onTorchModeChanged(String cameraId, boolean enabled) {
                    if (cameraId.equals(torchId)) torchOn = enabled;
                }
            }, null);
        } catch (Exception ignored) {
        }
    }

    static String label(int t) {
        switch (t) {
            case WIFI: return "Wi-Fi";
            case SOUND: return "Sound";
            case BLUETOOTH: return "Bluetooth";
            case ROTATE: return "Auto-rotate";
            case FLASH: return "Torch";
            case AIRPLANE: return "Flight mode";
            case DATA: return "Mobile data";
            case LOCATION: return "Location";
            case DND: return "Do not disturb";
            case HOTSPOT: return "Mobile Hotspot";
            case NFC: return "NFC";
            case SYNC: return "Sync";
            case BLUELIGHT: return "Blue light filter";
            case CAST: return "Smart View";
            default: return "Power saving";
        }
    }

    int glyph(int t) {
        switch (t) {
            case WIFI: return Glyph.WIFI;
            case SOUND:
                int m = audio().getRingerMode();
                return m == AudioManager.RINGER_MODE_VIBRATE ? Glyph.VIBRATE
                        : m == AudioManager.RINGER_MODE_SILENT ? Glyph.MUTE : Glyph.SOUND;
            case BLUETOOTH: return Glyph.BLUETOOTH;
            case ROTATE: return Glyph.ROTATE;
            case FLASH: return Glyph.FLASH;
            case AIRPLANE: return Glyph.AIRPLANE;
            case DATA: return Glyph.DATA;
            case LOCATION: return Glyph.LOCATION;
            case DND: return Glyph.DND;
            case HOTSPOT: return Glyph.HOTSPOT;
            case NFC: return Glyph.NFC;
            case SYNC: return Glyph.SYNC;
            case BLUELIGHT: return Glyph.BLUELIGHT;
            case CAST: return Glyph.CAST;
            default: return Glyph.POWER;
        }
    }

    String stateLabel(int t) {
        if (t == SOUND) {
            int m = audio().getRingerMode();
            return m == AudioManager.RINGER_MODE_VIBRATE ? "Vibrate"
                    : m == AudioManager.RINGER_MODE_SILENT ? "Mute" : "Sound";
        }
        return label(t);
    }

    boolean isOn(int t) {
        try {
            switch (t) {
                case WIFI: return wifi().isWifiEnabled();
                case SOUND: return audio().getRingerMode() == AudioManager.RINGER_MODE_NORMAL;
                case BLUETOOTH:
                    BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
                    return a != null && a.isEnabled();
                case ROTATE:
                    return Settings.System.getInt(ctx.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0) == 1;
                case FLASH: return torchOn;
                case AIRPLANE:
                    return Settings.Global.getInt(ctx.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) == 1;
                case DATA:
                    return Settings.Global.getInt(ctx.getContentResolver(), "mobile_data", 0) == 1;
                case LOCATION:
                    LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
                    return Build.VERSION.SDK_INT >= 28 && lm.isLocationEnabled();
                case DND:
                    return nm().getCurrentInterruptionFilter() > NotificationManager.INTERRUPTION_FILTER_ALL;
                case HOTSPOT:
                    return Settings.Global.getInt(ctx.getContentResolver(), "mobile_hotspot_on", 0) == 1;
                case NFC:
                    NfcAdapter na = NfcAdapter.getDefaultAdapter(ctx);
                    return na != null && na.isEnabled();
                case SYNC:
                    return ContentResolver.getMasterSyncAutomatically();
                case BLUELIGHT:
                    return Settings.System.getInt(ctx.getContentResolver(), "blue_light_filter", 0) == 1;
                case CAST:
                    return false;
                default:
                    return ((PowerManager) ctx.getSystemService(Context.POWER_SERVICE)).isPowerSaveMode();
            }
        } catch (Exception e) {
            return false;
        }
    }

    /** Toggles {@code t}. Returns an intent to open when it can't be changed directly. */
    Intent toggle(int t) {
        try {
            switch (t) {
                case WIFI:
                    WifiManager w = wifi();
                    if (w.setWifiEnabled(!w.isWifiEnabled())) return null;
                    return settingsIntent(t);
                case SOUND:
                    AudioManager am = audio();
                    int m = am.getRingerMode();
                    int next = m == AudioManager.RINGER_MODE_NORMAL ? AudioManager.RINGER_MODE_VIBRATE
                            : m == AudioManager.RINGER_MODE_VIBRATE ? AudioManager.RINGER_MODE_SILENT
                            : AudioManager.RINGER_MODE_NORMAL;
                    if (next == AudioManager.RINGER_MODE_SILENT && !nm().isNotificationPolicyAccessGranted()) {
                        next = AudioManager.RINGER_MODE_NORMAL;
                    }
                    am.setRingerMode(next);
                    return null;
                case BLUETOOTH:
                    BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
                    if (a == null) return settingsIntent(t);
                    if (a.isEnabled()) a.disable(); else a.enable();
                    return null;
                case ROTATE:
                    if (!Settings.System.canWrite(ctx)) return writeSettingsIntent();
                    Settings.System.putInt(ctx.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION,
                            isOn(ROTATE) ? 0 : 1);
                    return null;
                case FLASH:
                    if (torchId == null) return null;
                    CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
                    cm.setTorchMode(torchId, !torchOn);
                    torchOn = !torchOn;
                    return null;
                case DND:
                    NotificationManager n = nm();
                    if (!n.isNotificationPolicyAccessGranted()) {
                        return new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
                    }
                    n.setInterruptionFilter(isOn(DND) ? NotificationManager.INTERRUPTION_FILTER_ALL
                            : NotificationManager.INTERRUPTION_FILTER_PRIORITY);
                    return null;
                case SYNC:
                    ContentResolver.setMasterSyncAutomatically(!ContentResolver.getMasterSyncAutomatically());
                    return null;
                default:
                    return settingsIntent(t);
            }
        } catch (SecurityException | CameraAccessException | IllegalArgumentException e) {
            return settingsIntent(t);
        }
    }

    Intent settingsIntent(int t) {
        switch (t) {
            case WIFI: return new Intent(Settings.ACTION_WIFI_SETTINGS);
            case SOUND: return new Intent(Settings.ACTION_SOUND_SETTINGS);
            case BLUETOOTH: return new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            case ROTATE: return new Intent(Settings.ACTION_DISPLAY_SETTINGS);
            case FLASH: return new Intent(Settings.ACTION_SETTINGS);
            case AIRPLANE: return new Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS);
            case DATA:
                return Build.VERSION.SDK_INT >= 29
                        ? new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                        : new Intent(Settings.ACTION_DATA_ROAMING_SETTINGS);
            case LOCATION: return new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
            case DND: return new Intent("android.settings.ZEN_MODE_SETTINGS");
            case HOTSPOT:
                return new Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings");
            case NFC:
                return Build.VERSION.SDK_INT >= 29 ? new Intent(Settings.Panel.ACTION_NFC)
                        : new Intent(Settings.ACTION_NFC_SETTINGS);
            case SYNC: return new Intent(Settings.ACTION_SYNC_SETTINGS);
            case BLUELIGHT: return new Intent(Settings.ACTION_DISPLAY_SETTINGS);
            case CAST: return new Intent(Settings.ACTION_CAST_SETTINGS);
            default: return new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS);
        }
    }

    Intent writeSettingsIntent() {
        return new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.getPackageName()));
    }

    private WifiManager wifi() {
        return (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
    }

    private AudioManager audio() {
        return (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
    }

    private NotificationManager nm() {
        return (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
    }
}
