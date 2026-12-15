#!/usr/bin/env python3
"""Conuse release routine (works on Windows, Linux, macOS).

    python scripts/release.py                    # build + prepare releases/vX.Y.Z/ (APKs, SHA-256, notes); no upload
    python scripts/release.py --skip-build       # use the APKs already built
    python scripts/release.py --publish          # ...and create the GitHub Release with gh (needs `gh auth login`)
    python scripts/release.py --rollback-of 1.0.0 --publish   # a ROLLBACK release (old code, NEW higher versionCode)

Version comes from gradle.properties (the one place): CONUSE_VERSION_NAME + APP_VERSION_CODE.
APK names: Conuse-LowEnd-vX.apk (armeabi-v7a), Conuse-HighEnd-vX.apk (arm64-v8a), Conuse-Universal-vX.apk.
Release notes = the CHANGELOG.md section of this version + which-APK table + SHA-256 + one hidden line
<!-- conuse-meta {...} --> that the in-app updater reads (versionCode, sha256, rollback flag).
Optional env CONUSE_EXPECTED_CERT = SHA-256 of the signing certificate (hex); the script refuses other keys.
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT_APK = os.path.join(ROOT, "TMessagesProj_App", "build", "outputs", "apk", "afat", "release")
REPO = "Skseton007/Conuse"  # keep in sync with com.conuse.links.ConuseLinks.GITHUB_REPO
VARIANTS = [  # (file tag, built APK, who it is for)
    ("HighEnd", "app-arm64-v8a.apk", "Most phones from 2019 on, 4 GB RAM or more (64-bit). **Pick this if unsure.**"),
    ("LowEnd", "app-armeabi-v7a.apk", "Old or budget phones, 1–3 GB RAM or 32-bit Android. Smaller file."),
    ("Universal", "app.apk", "Any phone, tablet or Chromebook. Biggest file."),
]


def props():
    p = {}
    for line in open(os.path.join(ROOT, "gradle.properties"), encoding="utf-8"):
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            p[k.strip()] = v.strip()
    return p


def run(cmd, **kw):
    print("+", " ".join(cmd) if isinstance(cmd, list) else cmd, flush=True)
    return subprocess.run(cmd, cwd=ROOT, **kw)


def build():
    if os.name == "nt":
        r = run(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File",
                 os.path.join(ROOT, "conuse-tools", "build.ps1"), "-Task", ":TMessagesProj_App:assembleAfatRelease"])
    else:
        r = run(["./gradlew", ":TMessagesProj_App:assembleAfatRelease", "--console=plain"])
    if r.returncode != 0:
        sys.exit("build failed")


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def cert_sha256(apk):
    """SHA-256 of the APK signer certificate via apksigner (Android SDK build-tools), or None."""
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    lp = os.path.join(ROOT, "local.properties")
    if not sdk and os.path.exists(lp):
        for line in open(lp, encoding="utf-8"):
            if line.startswith("sdk.dir="):
                sdk = line.split("=", 1)[1].strip().replace("\\:", ":").replace("\\\\", "\\")
    if not sdk:
        return None
    bt = os.path.join(sdk, "build-tools")
    if not os.path.isdir(bt):
        return None
    for ver in sorted(os.listdir(bt), reverse=True):
        jar = os.path.join(bt, ver, "lib", "apksigner.jar")
        if os.path.exists(jar):
            java = os.path.join(os.environ["JAVA_HOME"], "bin", "java") if os.environ.get("JAVA_HOME") else "java"
            out = subprocess.run([java, "-jar", jar, "verify", "--print-certs", apk], capture_output=True, text=True).stdout
            m = re.search(r"certificate SHA-256 digest: ([0-9a-f]+)", out)
            return m.group(1) if m else None
    return None


def changelog_section(version):
    text = open(os.path.join(ROOT, "CHANGELOG.md"), encoding="utf-8").read()
    m = re.search(r"^## \[" + re.escape(version) + r"\][^\n]*\n(.*?)(?=^## \[|^\[[^\]]+\]: )", text, re.S | re.M)
    if not m:
        sys.exit(f"CHANGELOG.md has no section '## [{version}]' — add it first")
    return m.group(1).strip()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--skip-build", action="store_true")
    ap.add_argument("--publish", action="store_true", help="create the GitHub Release (gh CLI)")
    ap.add_argument("--rollback-of", default="", help="this is a rollback release carrying the code of that version")
    ap.add_argument("--draft", action="store_true")
    a = ap.parse_args()

    p = props()
    name, code = p["CONUSE_VERSION_NAME"], int(p["APP_VERSION_CODE"]) * 10 + 9
    tag = "v" + name
    print(f"Conuse {name}  versionCode {code}  tag {tag}" + (f"  ROLLBACK of {a.rollback_of}" if a.rollback_of else ""))

    if not a.skip_build:
        build()

    out = os.path.join(ROOT, "releases", tag)
    os.makedirs(out, exist_ok=True)
    expected_cert = os.environ.get("CONUSE_EXPECTED_CERT", "").lower().replace(":", "")
    files, shas = [], {}
    for vtag, built, _ in VARIANTS:
        src = os.path.join(OUT_APK, built)
        if not os.path.exists(src):
            sys.exit(f"missing {src} — build first")
        dst = os.path.join(out, f"Conuse-{vtag}-{tag}.apk")
        shutil.copyfile(src, dst)
        cert = cert_sha256(dst)
        if expected_cert and cert != expected_cert:
            sys.exit(f"{os.path.basename(dst)} is signed with a DIFFERENT key ({cert}) — refusing")
        shas[os.path.basename(dst)] = sha256(dst)
        files.append(dst)
        print(f"  {os.path.basename(dst)}  {os.path.getsize(dst) / 1048576:.0f} MB  sha256 {shas[os.path.basename(dst)]}"
              + (f"  cert {cert[:16]}…" if cert else ""))

    with open(os.path.join(out, "SHA256SUMS.txt"), "w", encoding="utf-8", newline="\n") as f:
        for n, s in shas.items():
            f.write(f"{s}  {n}\n")

    notes = changelog_section(name)
    lines = []
    if a.rollback_of:
        lines += [f"> ⏪ **Rollback release:** this is the stable code of **{a.rollback_of}** with a new, higher build number,",
                  "> so it installs over a newer version. In the app: Settings → Update → **Install previous stable build**.", ""]
    lines += ["## What's New", "", notes, "", "<!-- end-whats-new -->", "",
              "## ⬇️ Which APK is for my phone?", "", "| File | Who it is for |", "|:--|:--|"]
    for vtag, _, who in VARIANTS:
        lines.append(f"| `Conuse-{vtag}-{tag}.apk` | {who} |")
    lines += ["", "Android 6 or newer. Updating from an older Conuse keeps your chats and logins (same signing key).",
              "Inside Conuse: Settings → Update does all this for you.", "", "## 🔐 SHA-256", "", "```"]
    lines += [f"{s}  {n}" for n, s in shas.items()]
    lines += ["```", "", f"Build {code} · source: this tag · license: GNU GPL (see LICENSE)", ""]
    meta = {"versionCode": code, "versionName": name, "rollback": bool(a.rollback_of), "rollbackOf": a.rollback_of,
            "sha256": shas}
    lines.append("<!-- conuse-meta " + json.dumps(meta, separators=(",", ":")) + " -->")
    notes_path = os.path.join(out, "release-notes.md")
    with open(notes_path, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")

    # the APK's bundled "What's New" copy follows the changelog too (used when GitHub can't be reached)
    with open(os.path.join(ROOT, "TMessagesProj", "src", "main", "assets", "conuse", "whatsnew.md"), "w", encoding="utf-8", newline="\n") as f:
        f.write(f"## What's New in Conuse {name}\n" + notes + "\n<!-- end-whats-new -->\n")

    scan = run([sys.executable, os.path.join(ROOT, "conuse-tools", "secret_scan.py")])
    if scan.returncode != 0:
        sys.exit("secret scan found something — fix it before releasing")

    print(f"\nReady in {out}")
    if not a.publish:
        print("Not published (add --publish).")
        return
    title = f"Conuse {name}" + (f" (rollback to {a.rollback_of})" if a.rollback_of else "")
    cmd = ["gh", "release", "create", tag, *files, os.path.join(out, "SHA256SUMS.txt"),
           "--repo", REPO, "--title", title, "--notes-file", notes_path, "--latest=" + ("false" if a.rollback_of else "true")]
    if a.draft:
        cmd.append("--draft")
    if run(cmd).returncode != 0:
        sys.exit("gh release create failed")
    print(f"Published: https://github.com/{REPO}/releases/tag/{tag}")


if __name__ == "__main__":
    main()
