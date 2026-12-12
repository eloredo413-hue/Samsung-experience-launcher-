#!/usr/bin/env python3
"""Turn a decoded (apktool) Samsung app into a copy that installs next to the
system version on a Galaxy running One UI 2.

A Samsung system app can't be replaced without root, and a re-signed APK with
the same package name is refused. This gives the app its own package name and
renames everything else that must be unique on the device:

* the manifest package (and the resource table with it),
* content provider authorities (in the manifest, string resources and smali),
* permissions the app declares (likewise),
* string literals in the code that are exactly the old package name, so the
  app talks to itself rather than to the One UI version.

It also marks every <uses-library> optional, drops split-APK requirements and
adds a crash reporter (sehome.compat.AppCrash*).

Usage: clone.py <decoded_dir> <new_package|-> <crash_smali_dir> <dex_dir_name>
       ("-" keeps the package name: for apps that aren't preinstalled.)
"""
import os
import re
import shutil
import sys

D, NEW, CRASH_SMALI, DEX = sys.argv[1:5]
MANIFEST = os.path.join(D, "AndroidManifest.xml")
ANDROID = "http://schemas.android.com/apk/res/android"

m = open(MANIFEST, encoding="utf-8").read()
OLD = re.search(r'<manifest[^>]*\spackage="([^"]+)"', m).group(1)
KEEP = NEW == "-"
if KEEP:
    NEW = OLD


def rename(name):
    """New name for an authority or permission that has to be unique."""
    if KEEP:
        return name
    if name == OLD or name.startswith(OLD + "."):
        return NEW + name[len(OLD):]
    return NEW + ".r." + name


# ---- string resources used as authorities
def string_res(name):
    for root, _, files in os.walk(os.path.join(D, "res")):
        if not os.path.basename(root).startswith("values"):
            continue
        for fn in files:
            p = os.path.join(root, fn)
            s = open(p, encoding="utf-8").read()
            mm = re.search(r'<string name="%s"[^>]*>([^<]*)</string>' % re.escape(name), s)
            if mm:
                yield p, mm.group(1)


mapping = {}  # old literal -> new literal (authorities and permissions)

for auth_attr in re.findall(r'android:authorities="([^"]+)"', m):
    if auth_attr.startswith("@string/"):
        key = auth_attr[len("@string/"):]
        for p, val in list(string_res(key)):
            new = ";".join(rename(a) for a in val.split(";"))
            for a in val.split(";"):
                mapping[a] = rename(a)
            s = open(p, encoding="utf-8").read()
            s = re.sub(r'(<string name="%s"[^>]*>)[^<]*(</string>)' % re.escape(key),
                       lambda mo: mo.group(1) + new + mo.group(2), s)
            open(p, "w", encoding="utf-8").write(s)
    else:
        for a in auth_attr.split(";"):
            mapping[a] = rename(a)


def fix_authorities(mo):
    v = mo.group(1)
    if v.startswith("@"):
        return mo.group(0)
    return 'android:authorities="%s"' % ";".join(mapping.get(a, rename(a)) for a in v.split(";"))


m = re.sub(r'android:authorities="([^"]+)"', fix_authorities, m)

perms = re.findall(r'<permission\s[^>]*android:name="([^"]+)"', m)
perms += re.findall(r'<permission-group\s[^>]*android:name="([^"]+)"', m)
for p in perms:
    mapping[p] = rename(p)


def fix_perm_attr(mo):
    v = mo.group(2)
    return '%s="%s"' % (mo.group(1), mapping.get(v, v))


m = re.sub(r'(android:(?:name|permission|readPermission|writePermission|permissionGroup))="([^"]+)"',
           lambda mo: fix_perm_attr(mo) if mo.group(2) in perms else mo.group(0), m)

# ---- manifest housekeeping
m = re.sub(r'(<manifest[^>]*\spackage=")[^"]+"', r'\g<1>%s"' % NEW, m, count=1)
m = re.sub(r'\s+android:sharedUserId="[^"]*"', "", m)
m = re.sub(r'\s+android:sharedUserLabel="[^"]*"', "", m)
m = re.sub(r'(<uses-library\s[^>]*?)\s+android:required="true"', r"\1", m)
m = re.sub(r'<uses-library\s+android:name="([^"]+)"\s*/>',
           r'<uses-library android:name="\1" android:required="false"/>', m)
m = re.sub(r'(<uses-library\s+android:name="[^"]+")(\s*/>)', r'\1 android:required="false"\2', m)
m = re.sub(r'\s+android:isSplitRequired="[^"]*"', "", m)
m = re.sub(r'\s+android:requiredSplitTypes="[^"]*"', "", m)
m = re.sub(r'<meta-data android:name="com\.android\.vending\.(splits|splits\.required|derived\.apk\.id)"[^>]*/>', "", m)
m = re.sub(r'\s+android:(coreApp|isolatedSplits)="[^"]*"', "", m)
# Relative class names would now resolve against the new package.
m = re.sub(r'(android:(?:name|targetActivity|backupAgent|manageSpaceActivity)=")\.([^"]+")',
           r"\g<1>%s.\2" % OLD, m)

crash = (
    '\n        <provider android:name="sehome.compat.AppCrashInit" android:authorities="%s.sehomecrash"'
    ' android:exported="false" android:initOrder="2147483647"/>'
    '\n        <activity android:name="sehome.compat.AppCrashScreen" android:process=":sehomecrash"'
    ' android:exported="false" android:excludeFromRecents="true" android:taskAffinity="sehome.crash"'
    ' android:theme="@android:style/Theme.DeviceDefault"/>\n    </application>' % NEW)
m = m.replace("</application>", crash, 1)
open(MANIFEST, "w", encoding="utf-8").write(m)

# ---- res xml namespaces that name the old package
for root, _, files in os.walk(os.path.join(D, "res")):
    for fn in files:
        if not fn.endswith(".xml"):
            continue
        p = os.path.join(root, fn)
        s = open(p, encoding="utf-8").read()
        t = s.replace("schemas.android.com/apk/res/" + OLD + '"', "schemas.android.com/apk/res-auto\"")
        if t != s:
            open(p, "w", encoding="utf-8").write(t)

# ---- smali string literals
mapping[OLD] = NEW
LIT = re.compile(r'^(\s*const-string(?:/jumbo)?\s+[vp]\d+,\s+)"((?:[^"\\]|\\.)*)"\s*$')
CONTENT = re.compile(r"^content://([^/]+)(/.*)?$")
changed = 0
for sub in os.listdir(D):
    if not sub.startswith("smali"):
        continue
    for root, _, files in os.walk(os.path.join(D, sub)):
        for fn in files:
            if not fn.endswith(".smali"):
                continue
            p = os.path.join(root, fn)
            lines = open(p, encoding="utf-8").readlines()
            dirty = False
            for i, line in enumerate(lines):
                if "const-string" not in line:
                    continue
                mo = LIT.match(line)
                if not mo:
                    continue
                v = mo.group(2)
                new = mapping.get(v)
                if new is None:
                    cm = CONTENT.match(v)
                    if cm and cm.group(1) in mapping:
                        new = "content://" + mapping[cm.group(1)] + (cm.group(2) or "")
                if new is not None and new != v:
                    lines[i] = '%s"%s"\n' % (mo.group(1), new)
                    dirty = True
                    changed += 1
            if dirty:
                open(p, "w", encoding="utf-8").writelines(lines)

dest = os.path.join(D, DEX)
shutil.copytree(CRASH_SMALI, dest, dirs_exist_ok=True)

# The crash screen runs in its own process, which also creates the app's
# Application object. Skip the app's start-up there, so an app that crashes
# while starting can still show the report.
app = re.search(r'<application\s[^>]*android:name="([^"]+)"', m)
guarded = False
if app:
    cls = "L" + app.group(1).replace(".", "/") + ";"
    rel = cls[1:-1] + ".smali"
    for sub in os.listdir(D):
        p = os.path.join(D, sub, rel)
        if sub.startswith("smali") and os.path.exists(p):
            src = open(p, encoding="utf-8").read()
            mo = re.search(r"(\.method (?:public|protected) onCreate\(\)V\n)(\s*\.(?:locals|registers) (\d+)\n)", src)
            if mo:
                directive = mo.group(2)
                if ".registers" in directive:
                    n = int(mo.group(3))
                    new_dir = directive.replace(".registers %d" % n, ".registers %d" % (n + 1))
                else:
                    n = int(mo.group(3))
                    new_dir = directive.replace(".locals %d" % n, ".locals %d" % max(n, 1))
                guard = ("    invoke-static {}, Lsehome/compat/AppCrash;->isCrashProcess()Z\n"
                         "    move-result v0\n"
                         "    if-eqz v0, :sehome_not_crash\n"
                         "    return-void\n"
                         "    :sehome_not_crash\n")
                src = src[:mo.start()] + mo.group(1) + new_dir + guard + src[mo.end():]
                open(p, "w", encoding="utf-8").write(src)
                guarded = True
            break
print(f"      clone: {OLD} -> {NEW}; {len(mapping) - 1} authorities/permissions renamed; "
      f"{changed} code literals updated; crash reporter added"
      + ("" if guarded else " (no Application.onCreate to guard)"))
