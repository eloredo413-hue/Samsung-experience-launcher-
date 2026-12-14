#!/usr/bin/env python3
"""Inject the Android 10 compatibility layer into a decoded (apktool) launcher.

1. Calls a third-party app is not allowed to make on Android 10 are routed
   through generated wrappers in sehome.compat.Safe. Each wrapper catches
   SecurityException / IllegalArgumentException / NoSuchMethodError, logs it
   and returns a neutral value (false, 0, null) instead of killing the
   launcher. These calls are writes to Settings.System/Secure/Global, access to
   Samsung system content providers and ActivityManager.semForceStopPackage.
2. Installs a crash reporter (sehome.compat.CrashHandler/CrashActivity).

Usage: inject.py <decoded_dir>                     (the Home app)
       inject.py <decoded_dir> --generic <smali_dir>  (any other app: only the
       call-site rewriting; Safe.smali goes into <smali_dir>; add --light for
       only the service start/bind guards)
"""
import os
import re
import shutil
import sys

D = sys.argv[1]
GENERIC = sys.argv[3] if len(sys.argv) > 3 and sys.argv[2] == "--generic" else None
# --light: only the service start/bind guards, none of the other wrappers.
LIGHT = "--light" in sys.argv
HERE = os.path.dirname(os.path.abspath(__file__))
SAFE = "Lsehome/compat/Safe;"

# (owner class, method-name regex, is_static)
TARGETS = [
    ("Landroid/provider/Settings$System;", r"put\w+", True),
    ("Landroid/provider/Settings$Secure;", r"put\w+", True),
    ("Landroid/provider/Settings$Global;", r"put\w+", True),
    ("Landroid/content/ContentResolver;",
     r"query|registerContentObserver|update|delete|insert|call|notifyChange|"
     r"bulkInsert|openInputStream|openOutputStream|openFileDescriptor|"
     r"openAssetFileDescriptor|acquireContentProviderClient|"
     r"acquireUnstableContentProviderClient", False),
    ("Landroid/app/ActivityManager;", r"semForceStopPackage", False),
    # Reading the wallpaper needs READ_EXTERNAL_STORAGE for non-system apps.
    ("Landroid/app/WallpaperManager;",
     r"getDrawable|peekDrawable|getFastDrawable|peekFastDrawable|"
     r"getWallpaperFile|getBitmap", False),
]

# Applied even with --light: phone-state and device-identifier calls that need
# READ_PHONE_STATE / READ_PRIVILEGED_PHONE_STATE, which only Samsung's own
# signed system apps hold on Android 10. Each returns null / 0 when refused.
ALWAYS_TARGETS = [
    ("Landroid/telephony/SubscriptionManager;", r"[\w$]+", False),
    ("Landroid/telephony/SubscriptionManager;", r"[\w$]+", True),
    ("Landroid/telephony/TelephonyManager;", r"[\w$]+", False),
    ("Landroid/os/Build;", r"getSerial", True),
    # Samsung's IMS (VoLTE/RCS) service only answers Samsung-signed apps.
    ("Lcom/sec/ims/ImsManager;", r"(?!<init>)[\w$]+", False),
]

INVOKE_RE = re.compile(
    r"^(\s*)invoke-(virtual|static)(/range)?\s+\{([^}]*)\},\s+"
    r"(L[^;]+;)->([\w$<>]+)\(([^)]*)\)(\S+)\s*$")
TYPE_RE = re.compile(r"\[*(?:L[^;]+;|[ZBSCIJFD])")

wrappers = {}  # key -> (name, owner, method, params, ret, static)
# Wrappers for calls into Samsung's own framework, which also catch any
# RuntimeException and LinkageError (a class or method that One UI 2.5 changed).
SEM_KEYS = set()

def samsung_framework(owner, method):
    """A call into Samsung's system code (not the app's own classes): its
    com.samsung.android / com.sec classes, or the sem* methods Samsung added to
    Android's classes. Many changed between Android 8 and 10."""
    if owner in SUPERS:
        return False
    if owner.startswith(("Lcom/samsung/android/", "Lcom/sec/android/", "Lcom/samsung/sep",
                         "Lcom/sec/ims/", "Lcom/samsung/telephony", "Lcom/android/internal/")):
        return True
    return owner.startswith("Landroid/") and re.match(r"sem[A-Z]", method) is not None

# Starting or binding another app's service can throw SecurityException on
# Android 10 (Samsung protects many of its services). These are caught on any
# Context subclass, including the app's own Activities and Services.
CONTEXT = "Landroid/content/Context;"
CONTEXT_CALLS = {
    ("bindService", "Landroid/content/Intent;Landroid/content/ServiceConnection;I"),
    ("startService", "Landroid/content/Intent;"),
    ("startForegroundService", "Landroid/content/Intent;"),
    ("stopService", "Landroid/content/Intent;"),
    ("unbindService", "Landroid/content/ServiceConnection;"),
    # Broadcasting to all users needs INTERACT_ACROSS_USERS, which only system apps hold.
    ("sendBroadcastAsUser", "Landroid/content/Intent;Landroid/os/UserHandle;"),
    ("sendBroadcastAsUser", "Landroid/content/Intent;Landroid/os/UserHandle;Ljava/lang/String;"),
    ("sendStickyBroadcastAsUser", "Landroid/content/Intent;Landroid/os/UserHandle;"),
    ("removeStickyBroadcastAsUser", "Landroid/content/Intent;Landroid/os/UserHandle;"),
    ("sendOrderedBroadcastAsUser",
     "Landroid/content/Intent;Landroid/os/UserHandle;Ljava/lang/String;Landroid/content/BroadcastReceiver;"
     "Landroid/os/Handler;ILjava/lang/String;Landroid/os/Bundle;"),
    ("registerReceiverAsUser",
     "Landroid/content/BroadcastReceiver;Landroid/os/UserHandle;Landroid/content/IntentFilter;"
     "Ljava/lang/String;Landroid/os/Handler;"),
}
FRAMEWORK_CONTEXTS = {
    "Landroid/content/Context;", "Landroid/content/ContextWrapper;", "Landroid/view/ContextThemeWrapper;",
    "Landroid/app/Activity;", "Landroid/app/Service;", "Landroid/app/Application;",
    "Landroid/app/IntentService;", "Landroid/app/ListActivity;", "Landroid/app/ExpandableListActivity;",
    "Landroid/app/TabActivity;", "Landroid/app/ActivityGroup;", "Landroid/app/AliasActivity;",
    "Landroid/app/NativeActivity;", "Landroid/preference/PreferenceActivity;",
    "Landroid/accessibilityservice/AccessibilityService;", "Landroid/app/job/JobService;",
    "Landroid/service/notification/NotificationListenerService;",
    "Landroid/inputmethodservice/InputMethodService;", "Landroid/app/backup/BackupAgent;",
}
SUPERS = {}  # class -> super class, filled from the app's smali


def load_supers():
    for sub in os.listdir(D):
        if not sub.startswith("smali"):
            continue
        for root, _, files in os.walk(os.path.join(D, sub)):
            for fn in files:
                if not fn.endswith(".smali"):
                    continue
                cls = sup = None
                with open(os.path.join(root, fn), encoding="utf-8") as f:
                    for line in f:
                        if line.startswith(".class"):
                            cls = line.split()[-1]
                        elif line.startswith(".super"):
                            sup = line.split()[-1]
                            break
                if cls and sup:
                    SUPERS[cls] = sup


def is_context(owner):
    seen = 0
    while owner and seen < 40:
        if owner in FRAMEWORK_CONTEXTS:
            return True
        owner = SUPERS.get(owner)
        seen += 1
    return False


def wrapper_name(owner, method, params, ret, static):
    key = (owner, method, params, ret)
    if key not in wrappers:
        simple = owner.rsplit("/", 1)[-1].rstrip(";").replace("$", "_")
        wrappers[key] = (f"{simple}_{method}_{len(wrappers)}",
                         owner, method, params, ret, static)
    return wrappers[key][0]


def matches(owner, method, static):
    if GENERIC and method != "<init>":
        for o, m, s in ALWAYS_TARGETS:
            if owner == o and s == static and re.fullmatch(m, method):
                return True
    if LIGHT:
        return False
    for o, m, s in TARGETS:
        if owner == o and s == static and re.fullmatch(m, method):
            return True
    return False


def rewrite_file(path):
    with open(path, encoding="utf-8") as f:
        lines = f.readlines()
    changed = 0
    for i, line in enumerate(lines):
        m = INVOKE_RE.match(line)
        if not m:
            continue
        indent, kind, rng, regs, owner, method, params, ret = m.groups()
        static = kind == "static"
        sem = False
        if GENERIC and not static and (method, params) in CONTEXT_CALLS and is_context(owner):
            owner = CONTEXT
        elif matches(owner, method, static):
            pass
        elif GENERIC and method != "<init>" and samsung_framework(owner, method):
            sem = True
        else:
            continue
        name = wrapper_name(owner, method, params, ret, static)
        if sem:
            SEM_KEYS.add(name)
        wparams = params if static else owner + params
        lines[i] = (f"{indent}invoke-static{rng or ''} {{{regs}}}, "
                    f"{SAFE}->{name}({wparams}){ret}\n")
        changed += 1
    if changed:
        with open(path, "w", encoding="utf-8") as f:
            f.writelines(lines)
    return changed


def gen_wrapper(name, owner, method, params, ret, static):
    types = ([] if static else [owner]) + TYPE_RE.findall(params)
    nregs = sum(2 if t in ("J", "D") else 1 for t in types)
    kind = "static" if static else "virtual"
    wparams = "".join(types)
    out = [f".method public static {name}({wparams}){ret}",
           "    .locals 2",
           "    :try_start_0",
           (f"    invoke-{kind}/range {{p0 .. p{nregs - 1}}}, {owner}->{method}({params}){ret}" if nregs
            else f"    invoke-{kind} {{}}, {owner}->{method}({params}){ret}")]
    if ret == "V":
        out.append("    return-void")
    elif ret in ("J", "D"):
        out += ["    move-result-wide v0", "    return-wide v0"]
    elif ret.startswith(("L", "[")):
        out += ["    move-result-object v0", "    return-object v0"]
    else:
        out += ["    move-result v0", "    return v0"]
    out += ["    :try_end_0"]
    excs = ["Ljava/lang/SecurityException;", "Ljava/lang/IllegalArgumentException;",
            "Ljava/lang/NoSuchMethodError;", "Ljava/lang/NoClassDefFoundError;"]
    if name in SEM_KEYS:
        excs = ["Ljava/lang/RuntimeException;", "Ljava/lang/LinkageError;"]
    for exc in excs:
        out.append(f"    .catch {exc} {{:try_start_0 .. :try_end_0}} :blocked")
    out += ["    :blocked", "    move-exception v0",
            f"    invoke-static {{v0}}, {SAFE}->log(Ljava/lang/Throwable;)V"]
    if ret == "V":
        out.append("    return-void")
    elif ret in ("J", "D"):
        out += ["    const-wide/16 v0, 0x0", "    return-wide v0"]
    elif owner == "Landroid/os/Build;" and method == "getSerial":
        out += ["    const-string v0, \"unknown\"", "    return-object v0"]
    elif ret.startswith(("L", "[")):
        out += ["    const/4 v0, 0x0", "    return-object v0"]
    else:
        out += ["    const/4 v0, 0x0", "    return v0"]
    out.append(".end method\n")
    return "\n".join(out)


SAFE_HEADER = """.class public final Lsehome/compat/Safe;
.super Ljava/lang/Object;

# Generated by compat/inject.py

.method public static log(Ljava/lang/Throwable;)V
    .locals 2
    const-string v0, "SEHomeCompat"
    const-string v1, "Blocked a call that this Android version does not allow"
    invoke-static {v0, v1, p0}, Landroid/util/Log;->w(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I
    return-void
.end method

# Ask for storage access (needed to read the wallpaper) when Home opens.
.method public static requestStorage(Landroid/app/Activity;)V
    .locals 3
    :try_start_0
    const-string v0, "android.permission.READ_EXTERNAL_STORAGE"
    invoke-virtual {p0, v0}, Landroid/content/Context;->checkSelfPermission(Ljava/lang/String;)I
    move-result v1
    if-eqz v1, :done
    const/4 v1, 0x2
    new-array v1, v1, [Ljava/lang/String;
    const/4 v2, 0x0
    aput-object v0, v1, v2
    const-string v0, "android.permission.WRITE_EXTERNAL_STORAGE"
    const/4 v2, 0x1
    aput-object v0, v1, v2
    const/16 v0, 0x5e1
    invoke-virtual {p0, v1, v0}, Landroid/app/Activity;->requestPermissions([Ljava/lang/String;I)V
    :try_end_0
    .catch Ljava/lang/Throwable; {:try_start_0 .. :try_end_0} :done
    :done
    return-void
.end method

# Once storage is granted, restart Home so wallpaper colours are recomputed.
.method public static onPermissionResult(Landroid/app/Activity;I[I)V
    .locals 1
    const/16 v0, 0x5e1
    if-ne p1, v0, :done
    if-eqz p2, :done
    array-length v0, p2
    if-eqz v0, :done
    const/4 v0, 0x0
    aget v0, p2, v0
    if-nez v0, :done
    invoke-static {}, Landroid/os/Process;->myPid()I
    move-result v0
    invoke-static {v0}, Landroid/os/Process;->killProcess(I)V
    :done
    return-void
.end method

.method public static isCrashProcess()Z
    .locals 2
    :try_start_0
    invoke-static {}, Landroid/app/Application;->getProcessName()Ljava/lang/String;
    move-result-object v0
    if-eqz v0, :no
    const-string v1, ":crash"
    invoke-virtual {v0, v1}, Ljava/lang/String;->endsWith(Ljava/lang/String;)Z
    move-result v0
    return v0
    :try_end_0
    .catch Ljava/lang/Throwable; {:try_start_0 .. :try_end_0} :no
    :no
    const/4 v0, 0x0
    return v0
.end method

"""


def patch_application():
    path = os.path.join(D, "smali/com/android/launcher3/infra/activity/app/LauncherApplication.smali")
    s = open(path, encoding="utf-8").read()
    guard = ("\n    invoke-static {}, Lsehome/compat/Safe;->isCrashProcess()Z\n"
             "    move-result v0\n"
             "    if-eqz v0, :sehome_main\n"
             "    return-void\n"
             "    :sehome_main\n")
    install = "    invoke-static {p0}, Lsehome/compat/CrashHandler;->install(Landroid/content/Context;)V\n"

    sup = "invoke-super {p0, p1}, Landroid/app/Application;->attachBaseContext(Landroid/content/Context;)V\n"
    assert s.count(sup) == 1
    s = s.replace(sup, sup + guard + install)

    sup = "invoke-super {p0}, Landroid/app/Application;->onCreate()V\n"
    assert s.count(sup) == 1
    s = s.replace(sup, sup + guard)
    # Re-install at the end of onCreate so we stay first in line after
    # Samsung's DiagMonLog handler is set.
    m = re.search(r"(\.method public onCreate\(\)V.*?)(\n    return-void\n\.end method)", s, re.S)
    assert m
    s = s[:m.end(1)] + "\n" + install.rstrip("\n") + s[m.end(1):]
    open(path, "w", encoding="utf-8").write(s)


def patch_launcher_activity():
    path = os.path.join(D, "smali/com/android/launcher3/infra/activity/Launcher.smali")
    s = open(path, encoding="utf-8").read()
    sup = "invoke-super {p0, p1}, Lcom/android/launcher3/framework/view/context/QuickStepContext;->onCreate(Landroid/os/Bundle;)V\n"
    assert s.count(sup) == 1
    s = s.replace(sup, sup + "\n    invoke-static {p0}, Lsehome/compat/Safe;->requestStorage(Landroid/app/Activity;)V\n")
    head = ".method public onRequestPermissionsResult(I[Ljava/lang/String;[I)V\n    .locals 0\n"
    assert s.count(head) == 1
    s = s.replace(head, head + "\n    invoke-static {p0, p1, p3}, Lsehome/compat/Safe;->onPermissionResult(Landroid/app/Activity;I[I)V\n")
    open(path, "w", encoding="utf-8").write(s)


# Targeted fixes for crashes reported from a Galaxy S9 on Android 10.
# (smali file, method signature line, code inserted after its .locals line)
NULL_GUARDS = [
    # Resizing a widget whose host page (CellLayout) is not set:
    # NPE in HomeResizeState.canEnterState -> refuse to enter resize mode.
    ("smali/com/android/launcher3/infra/stage/homeinternalstate/HomeResizeState.smali",
     ".method public canEnterState()Z",
     "    iget-object v0, p0, Lcom/android/launcher3/infra/stage/homeinternalstate/HomeResizeState;"
     "->mLayout:Lcom/android/launcher3/framework/view/ui/icon/CellLayout;\n"
     "    if-nez v0, :sehome_layout_ok\n"
     "    const/4 v2, 0x0\n"
     "    goto :goto_2\n"
     "    :sehome_layout_ok\n"),
]


def patch_null_guards():
    for rel, sig, code in NULL_GUARDS:
        path = os.path.join(D, rel)
        s = open(path, encoding="utf-8").read()
        m = re.search(re.escape(sig) + r"\n\s*\.locals \d+\n", s)
        assert m, f"{sig} not found in {rel}"
        s = s[:m.end()] + code + s[m.end():]
        open(path, "w", encoding="utf-8").write(s)


def patch_manifest():
    path = os.path.join(D, "AndroidManifest.xml")
    s = open(path, encoding="utf-8").read()
    act = ('        <activity android:name="sehome.compat.CrashActivity" '
           'android:process=":crash" android:exported="false" '
           'android:excludeFromRecents="true" android:taskAffinity="sehome.crash" '
           'android:theme="@android:style/Theme.DeviceDefault"/>\n    </application>')
    assert s.count("</application>") == 1
    s = s.replace("    </application>", act) if "    </application>" in s else s.replace("</application>", act)
    open(path, "w", encoding="utf-8").write(s)


total = 0
if GENERIC:
    load_supers()
for sub in sorted(os.listdir(D)):
    if not sub.startswith("smali"):
        continue
    for root, _, files in os.walk(os.path.join(D, sub)):
        for fn in files:
            if fn.endswith(".smali"):
                total += rewrite_file(os.path.join(root, fn))

def patch_kotlin_null_checks():
    """Kotlin's "must not be null" checks on values returned by Java code
    (Cursor.getString and friends) crash when a column is empty, which is
    normal for music without album info. Turn those checks into no-ops."""
    n = 0
    for sub in sorted(os.listdir(D)):
        path = os.path.join(D, sub, "kotlin/jvm/internal/Intrinsics.smali")
        if not sub.startswith("smali") or not os.path.exists(path):
            continue
        s = open(path, encoding="utf-8").read()
        # Matched by what the method does, since R8 often renames it (to "a").
        def relax(m):
            nonlocal n
            body = m.group(0)
            if '" must not be null"' not in body or "IllegalStateException" not in body:
                return body
            n += 1
            return m.group(1) + "\n    .locals 0\n    return-void\n.end method"
        s = re.sub(r"(\.method public static [\w$]+\(Ljava/lang/Object;Ljava/lang/String;\)V)\n.*?\.end method",
                   relax, s, flags=re.S)
        open(path, "w", encoding="utf-8").write(s)
    return n


def patch_default_sms():
    """Samsung apps ask to become the default SMS app by sending
    Telephony.ACTION_CHANGE_DEFAULT to com.android.settings, which Android 10's
    Settings no longer handles. Route those intents through DefaultSms.fix(),
    which turns them into the Android 10 role request."""
    n = 0
    setpkg = re.compile(r'^(\s*)invoke-virtual \{(v\d+|p\d+), (v\d+|p\d+)\}, '
                        r'Landroid/content/Intent;->setPackage\(Ljava/lang/String;\)Landroid/content/Intent;\s*$')
    for root, _, files in os.walk(D):
        if "/smali" not in root.replace(os.sep, "/") + "/":
            continue
        for fn in files:
            if not fn.endswith(".smali"):
                continue
            path = os.path.join(root, fn)
            src = open(path, encoding="utf-8").read()
            if "android.provider.Telephony.ACTION_CHANGE_DEFAULT" not in src:
                continue
            lines = src.split("\n")
            changed = False
            for i, line in enumerate(lines):
                m = setpkg.match(line)
                if not m:
                    continue
                window = "\n".join(lines[max(0, i - 16):i])
                if ("android.provider.Telephony.ACTION_CHANGE_DEFAULT" not in window
                        or 'const-string %s, "com.android.settings"' % m.group(3) not in window):
                    continue
                nxt = next((l for l in lines[i + 1:] if l.strip()), "")
                if nxt.strip().startswith("move-result"):
                    continue
                lines[i] = "%sinvoke-static {%s}, Lsehome/compat/DefaultSms;->fix(Landroid/content/Intent;)V" % (m.group(1), m.group(2))
                changed = True
                n += 1
            if changed:
                open(path, "w", encoding="utf-8").write("\n".join(lines))
    return n


def patch_crash_handlers():
    """Keep the crash screen: route the app's setDefaultUncaughtExceptionHandler
    calls through AppCrash.setDefault, and install the crash reporter from the
    Application class too, so processes other than the main one (where the
    AppCrashInit provider doesn't run) are covered."""
    n = 0
    call = "Ljava/lang/Thread;->setDefaultUncaughtExceptionHandler(Ljava/lang/Thread$UncaughtExceptionHandler;)V"
    for root, _, files in os.walk(D):
        r = root.replace(os.sep, "/") + "/"
        if "/smali" not in r or "/sehome/compat/" in r:
            continue
        for fn in files:
            if not fn.endswith(".smali"):
                continue
            path = os.path.join(root, fn)
            src = open(path, encoding="utf-8").read()
            if call not in src:
                continue
            src, k = re.subn(r"invoke-static (\{[vp]\d+\}), " + re.escape(call),
                             r"invoke-static \1, Lsehome/compat/AppCrash;->setDefault(Ljava/lang/Thread$UncaughtExceptionHandler;)V", src)
            open(path, "w", encoding="utf-8").write(src)
            n += k
    app = None
    man = open(os.path.join(D, "AndroidManifest.xml"), encoding="utf-8").read()
    m = re.search(r"<application\b[^>]*?\sandroid:name=\"([^\"]+)\"", man, re.S)
    hooked = False
    if m:
        app = m.group(1)
        rel = app.replace(".", "/") + ".smali"
        for root in sorted(os.listdir(D)):
            path = os.path.join(D, root, rel)
            if root.startswith("smali") and os.path.isfile(path):
                src = open(path, encoding="utf-8").read()
                mm = re.search(r"(\.method (?:public |protected )?onCreate\(\)V\s*\n\s*\.(?:locals|registers) \d+\s*\n)", src)
                if mm and "sehome/compat/AppCrash;->install" not in src:
                    src = src[:mm.end()] + "    invoke-static {p0}, Lsehome/compat/AppCrash;->install(Landroid/content/Context;)V\n" + src[mm.end():]
                    open(path, "w", encoding="utf-8").write(src)
                    hooked = True
                break
    return n, hooked


if GENERIC:
    h, hooked = patch_crash_handlers()
    print(f"      compat: kept the crash screen over {h} other crash handlers" + ("; also installed from the Application class" if hooked else ""))
    print(f"      compat: relaxed {patch_kotlin_null_checks()} Kotlin null checks")
    print(f"      compat: default-SMS requests fixed at {patch_default_sms()} places")
    dest = os.path.join(D, GENERIC, "sehome/compat")
    os.makedirs(dest, exist_ok=True)
    with open(os.path.join(dest, "Safe.smali"), "w", encoding="utf-8") as f:
        f.write(SAFE_HEADER)
        for w in wrappers.values():
            f.write(gen_wrapper(*w) + "\n")
    print(f"      compat: rewrote {total} call sites through {len(wrappers)} safe wrappers")
    sys.exit(0)

dest = os.path.join(D, "smali_classes2/sehome/compat")
os.makedirs(dest, exist_ok=True)
for fn in os.listdir(os.path.join(HERE, "smali/sehome/compat")):
    shutil.copy(os.path.join(HERE, "smali/sehome/compat", fn), dest)
with open(os.path.join(dest, "Safe.smali"), "w", encoding="utf-8") as f:
    f.write(SAFE_HEADER)
    for w in wrappers.values():
        f.write(gen_wrapper(*w) + "\n")

patch_application()
patch_launcher_activity()
patch_null_guards()
patch_manifest()
print(f"      compat: rewrote {total} call sites through {len(wrappers)} safe wrappers; crash reporter installed")
