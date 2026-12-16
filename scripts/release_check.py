#!/usr/bin/env python3
"""Release check: what must be true before a version goes out. Standard library only.

    python3 scripts/release_check.py                                   # repository only
    python3 scripts/release_check.py --aar sdk/build/outputs/aar/sdk-release.aar
    python3 scripts/release_check.py --tag v1.1.0 --aar ... --staging sdk/build/staging

Exit code 1 on any FAIL.
"""
import argparse
import os
import re
import subprocess
import sys
import zipfile

BRAND = "decenterads"
PACKAGE_PATH = "com/decenterads/sdk/"
ARTIFACT = "decenterads-sdk"
MAX_AAR_KB = 400
REQUIRED_PERMISSIONS = [
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "com.google.android.gms.permission.AD_ID",
]
REQUIRED_ACTIVITIES = ["com.decenterads.sdk.AdActivity", "com.decenterads.sdk.VideoActivity"]
ALLOWED_POM_DEPS = {"org.jetbrains.kotlin:kotlin-stdlib"}
CONSENT_ARTIFACT = ARTIFACT + "-consent"
# the optional consent module: the core SDK, Google UMP and the androidx.core UMP really needs
ALLOWED_CONSENT_DEPS = ALLOWED_POM_DEPS | {f"com.{BRAND}:{ARTIFACT}", "com.google.android.ump:user-messaging-platform", "androidx.core:core"}
SKIP_DIRS = {".git", ".gradle", ".kotlin", "build", ".idea"}

results = []


def check(ok, title, detail=""):
    results.append((ok, title, detail))


def repo_files(root):
    for base, dirs, files in os.walk(root):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS]
        for f in files:
            yield os.path.join(base, f)


def read(path):
    with open(path, encoding="utf-8") as f:
        return f.read()


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--repo", default=os.path.join(os.path.dirname(__file__), ".."))
    p.add_argument("--tag", help="release tag, e.g. v1.1.0")
    p.add_argument("--aar", help="built AAR to inspect")
    p.add_argument("--staging", help="Maven staging repository (sdk/build/staging)")
    a = p.parse_args()
    root = os.path.abspath(a.repo)

    # version
    m = re.search(r"^sdk\.version=(\S+)", read(os.path.join(root, "version.properties")), re.M)
    version = m.group(1) if m else ""
    check(bool(re.fullmatch(r"\d+\.\d+\.\d+", version)), f"version.properties: {version or 'missing'}", "use MAJOR.MINOR.PATCH")
    if a.tag:
        check(a.tag == f"v{version}", f"tag {a.tag} matches version {version}", "tag must be v<sdk.version>")

    changelog = read(os.path.join(root, "CHANGELOG.md"))
    check(f"## [{version}]" in changelog, f"CHANGELOG.md has a [{version}] section")
    readme = read(os.path.join(root, "README.md"))
    check(f"{ARTIFACT}:{version}" in readme and f"Version {version}" in readme, f"README.md shows version {version}",
          "update the version line and the dependency lines")
    old = sorted(set(re.findall(rf"{ARTIFACT}:(\d+\.\d+\.\d+)", readme)) - {version})
    check(not old, "README.md has no other versions in dependency lines", ", ".join(old))

    # secrets
    leaks = []
    for path in repo_files(root):
        rel = os.path.relpath(path, root)
        if rel.endswith((".gpg", ".jks", ".keystore")) or rel.startswith("secring"):
            leaks.append(rel)
            continue
        try:
            if os.path.getsize(path) > 2_000_000:
                continue
            text = read(path)
        except (UnicodeDecodeError, OSError):
            continue
        if re.search(r"BEGIN (PGP |RSA |EC |OPENSSH )?PRIVATE KEY", text) and rel != os.path.join("scripts", "release_check.py"):
            leaks.append(rel)
    check(not leaks, "no private keys or keystores in the repository", ", ".join(leaks))
    if os.path.isdir(os.path.join(root, ".git")):
        tracked = subprocess.run(["git", "-C", root, "ls-files", "local.properties"], capture_output=True, text=True).stdout.strip()
        check(not tracked, "local.properties is not committed")

    # AAR
    if a.aar:
        if not os.path.isfile(a.aar):
            check(False, f"AAR exists: {a.aar}")
        else:
            kb = os.path.getsize(a.aar) // 1024
            check(kb <= MAX_AAR_KB, f"AAR size {kb} KB (limit {MAX_AAR_KB} KB)")
            with zipfile.ZipFile(a.aar) as aar:
                manifest = aar.read("AndroidManifest.xml").decode("utf-8")
                missing = [x for x in REQUIRED_PERMISSIONS + REQUIRED_ACTIVITIES if x not in manifest]
                check(not missing, "AAR manifest declares permissions and activities", ", ".join(missing))
                proguard = aar.read("proguard.txt").decode("utf-8") if "proguard.txt" in aar.namelist() else ""
                check("JavascriptInterface" in proguard, "AAR ships consumer R8 rules for the MRAID bridge")
                with zipfile.ZipFile(__import__("io").BytesIO(aar.read("classes.jar"))) as jar:
                    classes = [n for n in jar.namelist() if n.endswith(".class")]
                foreign = sorted({c.rsplit("/", 1)[0] for c in classes if not c.startswith(PACKAGE_PATH)})
                check(classes and not foreign, f"AAR contains only {PACKAGE_PATH} classes ({len(classes)})",
                      "foreign packages: " + ", ".join(foreign[:10]))
                check(not any("Test" in c.rsplit("/", 1)[-1] for c in classes), "no test classes in the AAR")

    # Maven publication
    if a.staging:
        base = os.path.join(a.staging, "com", BRAND, ARTIFACT, version)
        pom_path = os.path.join(base, f"{ARTIFACT}-{version}.pom")
        if not os.path.isfile(pom_path):
            check(False, f"POM exists: {pom_path}")
        else:
            pom = read(pom_path)
            deps = set(re.findall(r"<groupId>([^<]+)</groupId>\s*<artifactId>([^<]+)</artifactId>",
                                  pom.split("<dependencies>", 1)[1] if "<dependencies>" in pom else ""))
            extra = sorted(f"{g}:{n}" for g, n in deps if f"{g}:{n}" not in ALLOWED_POM_DEPS)
            check(not extra, "POM depends on kotlin-stdlib only", ", ".join(extra))
            for tag in ("<name>", "<description>", "<url>", "<license>", "<developer>", "<scm>"):
                check(tag in pom, f"POM has {tag} (Maven Central requirement)")
            for suffix in (".aar", "-sources.jar", "-javadoc.jar"):
                check(os.path.isfile(os.path.join(base, f"{ARTIFACT}-{version}{suffix}")), f"publication has {suffix}")
            cbase = os.path.join(a.staging, "com", BRAND, CONSENT_ARTIFACT, version)
            cpom_path = os.path.join(cbase, f"{CONSENT_ARTIFACT}-{version}.pom")
            if not os.path.isfile(cpom_path):
                check(False, f"consent module POM exists: {cpom_path}")
            else:
                cpom = read(cpom_path)
                cdeps = set(re.findall(r"<groupId>([^<]+)</groupId>\s*<artifactId>([^<]+)</artifactId>",
                                       cpom.split("<dependencies>", 1)[1] if "<dependencies>" in cpom else ""))
                cextra = sorted(f"{g}:{n}" for g, n in cdeps if f"{g}:{n}" not in ALLOWED_CONSENT_DEPS)
                check(not cextra, "consent POM depends on the core SDK, UMP and androidx.core only", ", ".join(cextra))
                check(f"<artifactId>{ARTIFACT}</artifactId>" in cpom and f"<version>{version}</version>" in cpom,
                      f"consent module depends on {ARTIFACT} {version}")
                for suffix in (".aar", "-sources.jar", "-javadoc.jar"):
                    check(os.path.isfile(os.path.join(cbase, f"{CONSENT_ARTIFACT}-{version}{suffix}")), f"consent publication has {suffix}")
            signed = os.path.isfile(pom_path + ".asc")
            print(f"[INFO] publication {'is signed' if signed else 'is not signed (no SIGNING_KEY): fine for JitPack and local builds'}")

    failed = 0
    for ok, title, detail in results:
        print(f"[{'PASS' if ok else 'FAIL'}] {title}" + ("" if ok or not detail else f"\n       → {detail}"))
        failed += 0 if ok else 1
    print(f"\n{BRAND} SDK {version}: {'release check passed' if not failed else f'{failed} check(s) failed'}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
