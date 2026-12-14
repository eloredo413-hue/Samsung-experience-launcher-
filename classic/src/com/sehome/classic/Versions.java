package com.sehome.classic;

/** The Android releases the app can boot, and where their Google system images come from. */
final class Versions {
    /** Phone drawn around the screen. */
    static final int PHONE_SDK = 0;    // 2007 SDK emulator: candy bar with d-pad and keyboard
    static final int PHONE_DREAM = 1;  // 2008 slider: Call/Home/Menu/Back/End and a trackball
    static final int PHONE_MAGIC = 2;  // 2009 touch phone: Home/Menu/Back/Search, Call/End
    static final int PHONE_TABLET = 3; // 2011 Honeycomb tablet: 1280 x 800, landscape, on-screen buttons
    static final int PHONE_NEXUS = 4;  // late 2011 Android 4 phone, Nexus S style: 480 x 800, Back/Home/Menu/Search keys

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
        int lcdW = 320, lcdH = 480;     // screen size
        boolean armv7;                  // needs an ARMv7 (Cortex-A8) CPU: Android 4
        Version screen(int w, int h) { lcdW = w; lcdH = h; return this; }
        Version armv7() { armv7 = true; return this; }
        /** The 2011 releases: big screens, touch only, no period camera or keyboard. */
        boolean modern() { return phone >= PHONE_TABLET; }
        final Source[] sources;
        Version(String id, String name, String codename, String date, String kernel, int phone,
                int ramMb, boolean tested, String about, Source... sources) {
            this.id = id; this.name = name; this.codename = codename; this.date = date;
            this.kernel = kernel; this.phone = phone; this.ramMb = ramMb; this.tested = tested;
            this.about = about; this.sources = sources;
        }
        String phoneName() {
            return phone == PHONE_SDK ? "2007 SDK phone" : phone == PHONE_DREAM ? "Slider phone"
                    : phone == PHONE_TABLET ? "Tablet" : phone == PHONE_NEXUS ? "Nexus S style phone" : "Touch phone";
        }
    }

    private static final String G = "https://dl.google.com/android/archives/";
    /** Google's SDK package repository (still serves the 2011 platform and system images). */
    private static final String R = "https://dl.google.com/android/repository/";
    /** A community build that carries Google's m3 and 1.1 images (iOS app package, read as a zip). */
    private static final String CLASSIC_IPA =
            "https://github.com/sys-rom/AndroidClassic/releases/download/1.1/AndroidClassic.ipa";

    /** Copies of the 0.9 beta SDK (Windows and Mac; the system images are the same in each). */
    private static final String SDK09 = "https://github.com/johnhasani11236-hash/Android-0.9-beta/releases/download/v0.9/";
    /** Internet Archive copies of files Google removed: looked up in its capture index (ImageStore.wayback). */
    private static final String WAYBACK = "wayback:";
    /** Copies people uploaded to the Internet Archive: "search query|file-name pattern" (ImageStore.archiveItems). */
    private static final String UPLOADS = "iasearch:";

    static final Version[] ALL = {
        new Version("m3", "m3", "Milestone 3 beta", "Nov 2007", "Linux 2.6.23", PHONE_SDK, 96, true,
                "The first public SDK build, m3-rc20a. Shown in the phone of the 2007 SDK emulator.",
                new Source("Android Classic package (m3 and 1.1, 194 MB)", CLASSIC_IPA, "Android m3.app/images"),
                new Source("Google SDK m3-rc20a", G + "android_sdk_linux_m3-rc20a.zip", "tools/lib/images", "lib/images")),
        new Version("m5", "m5", "Milestone 5 beta", "Feb 2008", "Linux 2.6.23", PHONE_SDK, 96, false,
                "The m5-rc15 SDK build, with the reworked home screen and apps. Google has removed this SDK; "
                        + "Download tries copies the Internet Archive may have kept, or import the SDK zip if you have it.",
                new Source("Internet Archive uploads: m5 SDK",
                        UPLOADS + "(m5-rc15 OR m5-rc14 OR \"m5 rc15\" OR \"m5 rc14\" OR \"android sdk m5\" OR \"android m5\" "
                                + "OR (android AND sdk AND (2008 OR milestone OR archive)))|m5[-_ ]?rc1[45]",
                        "tools/lib/images", "lib/images"),
                new Source("Internet Archive: m5-rc15 (Linux)", WAYBACK + "android-sdk_m5-rc15_linux-x86.zip", "tools/lib/images", "lib/images"),
                new Source("Internet Archive: m5-rc15 (Windows)", WAYBACK + "android-sdk_m5-rc15_windows.zip", "tools/lib/images", "lib/images"),
                new Source("Internet Archive: m5-rc15 (Mac)", WAYBACK + "android-sdk_m5-rc15_mac-x86.zip", "tools/lib/images", "lib/images"),
                new Source("Internet Archive: m5-rc14 (Linux)", WAYBACK + "android-sdk_m5-rc14_linux-x86.zip", "tools/lib/images", "lib/images"),
                new Source("Internet Archive: m5-rc14 (Windows)", WAYBACK + "android-sdk_m5-rc14_windows.zip", "tools/lib/images", "lib/images"),
                new Source("Internet Archive: m5-rc14 (Mac)", WAYBACK + "android-sdk_m5-rc14_mac-x86.zip", "tools/lib/images", "lib/images"),
                new Source("Google SDK m5-rc15", G + "android-sdk_m5-rc15_linux-x86.zip", "tools/lib/images", "lib/images")),
        new Version("0.9", "0.9", "Beta", "Aug 2008", "Linux 2.6.25", PHONE_DREAM, 96, true,
                "The 0.9 beta SDK, a month before the first phone: the new home screen, sliding drawer and "
                        + "notification shade. Images checked against Google's published checksum.",
                new Source("0.9 beta SDK copy on GitHub (Windows zip, 89 MB)", SDK09 + "android-sdk-windows-0.9_beta.zip", "tools/lib/images"),
                new Source("0.9 beta SDK copy on GitHub (Mac zip)", SDK09 + "android-sdk-mac_x86-0.9_beta.zip", "tools/lib/images"),
                new Source("Internet Archive: 0.9 beta (Linux)", WAYBACK + "android-sdk-linux_x86-0.9_beta.zip", "tools/lib/images")),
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
        new Version("3.0p", "3.0 Preview", "Honeycomb preview", "Jan 2011", "Linux 2.6.29", PHONE_TABLET, 512, true,
                "The Honeycomb preview SDK, Google's beta of Android 3.0 for tablets, a month before the Motorola Xoom. "
                        + "Big, slow to start: allow several minutes on a phone.",
                new Source("Google SDK Honeycomb preview (100 MB)", R + "android-3.0_pre_r01-linux.zip", "android-3.0_pre_r01-linux/images"))
                .screen(1280, 800),
        new Version("3.0", "3.0", "Honeycomb", "Feb 2011", "Linux 2.6.29", PHONE_TABLET, 512, true,
                "API 11, the tablet-only release: holographic look, system bar, action bar, recent apps. "
                        + "Big, slow to start: allow several minutes on a phone. The first start may show "
                        + "\"Launcher has stopped\"; tap Force close and it comes back.",
                new Source("Google SDK 3.0_r02 (105 MB)", R + "android-3.0_r02-linux.zip", "android-3.0_r02-linux/images"))
                .screen(1280, 800),
        new Version("4.0", "4.0", "Ice Cream Sandwich", "Oct 2011", "Linux 2.6.29", PHONE_NEXUS, 512, true,
                "API 14 (4.0.2, Nov 2011), the first Android 4; there was no public beta of it. Phones and "
                        + "tablets in one release, Holo look. Shown as a Nexus S style phone with Back, Home, Menu "
                        + "and Search keys (hold Home for recent apps). Big, slow to start: allow several minutes on a phone.",
                new Source("Google system image 4.0.2 (182 MB)", R + "sysimg_armv7a-14_r02.zip", "armeabi-v7a"))
                .screen(480, 800).armv7(),
    };

    static Version byId(String id) {
        for (Version v : ALL) if (v.id.equals(id)) return v;
        return null;
    }

    private Versions() {}
}
