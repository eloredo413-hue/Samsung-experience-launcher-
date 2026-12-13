package com.sehome.classic;

/** The Android releases the app can boot, and where their Google system images come from. */
final class Versions {
    /** Phone drawn around the screen. */
    static final int PHONE_SDK = 0;    // 2007 SDK emulator: candy bar with d-pad and keyboard
    static final int PHONE_DREAM = 1;  // 2008 slider: Call/Home/Menu/Back/End and a trackball
    static final int PHONE_MAGIC = 2;  // 2009 touch phone: Home/Menu/Back/Search, Call/End

    static final class Source {
        final String label, url;
        /** Folders in the archive that hold this version's images, best first (path suffixes). */
        final String[] dirs;
        Source(String label, String url, String... dirs) { this.label = label; this.url = url; this.dirs = dirs; }
    }

    static final class Version {
        final String id, name, codename, date, kernel, about;
        final int phone, ramMb;
        final boolean tested;
        final Source[] sources;
        Version(String id, String name, String codename, String date, String kernel, int phone,
                int ramMb, boolean tested, String about, Source... sources) {
            this.id = id; this.name = name; this.codename = codename; this.date = date;
            this.kernel = kernel; this.phone = phone; this.ramMb = ramMb; this.tested = tested;
            this.about = about; this.sources = sources;
        }
        String phoneName() {
            return phone == PHONE_SDK ? "2007 SDK phone" : phone == PHONE_DREAM ? "Slider phone" : "Touch phone";
        }
    }

    private static final String G = "https://dl.google.com/android/archives/";
    /** A community build that carries Google's m3 and 1.1 images (iOS app package, read as a zip). */
    private static final String CLASSIC_IPA =
            "https://github.com/sys-rom/AndroidClassic/releases/download/1.1/AndroidClassic.ipa";

    static final Version[] ALL = {
        new Version("m3", "m3", "Milestone 3 beta", "Nov 2007", "Linux 2.6.23", PHONE_SDK, 96, true,
                "The first public SDK build, m3-rc20a. Shown in the phone of the 2007 SDK emulator.",
                new Source("Android Classic package (m3 and 1.1, 194 MB)", CLASSIC_IPA, "Android m3.app/images"),
                new Source("Google SDK m3-rc20a", G + "android_sdk_linux_m3-rc20a.zip", "tools/lib/images", "lib/images")),
        new Version("m5", "m5", "Milestone 5 beta", "Feb 2008", "Linux 2.6.23", PHONE_SDK, 96, false,
                "The m5-rc15 SDK build, the last one before the new 0.9 look. Not tested yet. Google lists "
                        + "this SDK as no longer available, so the download may fail: import the SDK zip if you have it.",
                new Source("Google SDK m5-rc15", G + "android-sdk_m5-rc15_linux-x86.zip", "tools/lib/images", "lib/images"),
                new Source("Google SDK m5-rc14", G + "android-sdk_m5-rc14_linux-x86.zip", "tools/lib/images", "lib/images")),
        new Version("1.0", "1.0", "Base", "Sep 2008", "Linux 2.6.25", PHONE_DREAM, 96, false,
                "The release the first Android phone shipped with (SDK 1.0_r2).",
                new Source("Google SDK 1.0_r2", G + "android-sdk-linux_x86-1.0_r2.zip", "tools/lib/images", "lib/images"),
                new Source("Google SDK 1.0_r1", G + "android-sdk-linux_x86-1.0_r1.zip", "tools/lib/images", "lib/images")),
        new Version("1.1", "1.1", "Petit Four", "Feb 2009", "Linux 2.6.25", PHONE_DREAM, 96, true,
                "API 2 (SDK 1.1_r1).",
                new Source("Android Classic package (m3 and 1.1, 194 MB)", CLASSIC_IPA, "Android m3.app/images-1.1"),
                new Source("Google SDK 1.1_r1", G + "android-sdk-linux_x86-1.1_r1.zip", "tools/lib/images", "lib/images")),
        new Version("1.5", "1.5", "Cupcake", "Apr 2009", "Linux 2.6.27", PHONE_MAGIC, 96, false,
                "API 3 (SDK 1.5_r3). On-screen keyboard, widgets, video camera.",
                new Source("Google SDK 1.5_r3", G + "android-sdk-linux_x86-1.5_r3.zip",
                        "platforms/android-1.5/images", "android-1.5/images"),
                new Source("Google SDK 1.5_r2", G + "android-sdk-linux_x86-1.5_r2.zip",
                        "platforms/android-1.5/images", "android-1.5/images")),
    };

    static Version byId(String id) {
        for (Version v : ALL) if (v.id.equals(id)) return v;
        return null;
    }

    private Versions() {}
}
