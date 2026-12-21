"""Prepare launcher-only releases. Never execute downloaded code or read signing keys."""
import argparse
import base64
import json
from pathlib import Path
import re
import subprocess
import tempfile
from zipfile import ZipFile

from package import digest, release_version, verify_pack_mode

PUBLIC = "MCowBQYDK2VwAyEA8cAcouYSyhc8kQ8yTsMaDWhnhpy1o5wz8WB5vtM3pAk="
BASELINE = "eeed3df7e3d901da2a06566af98ffe384e0dd69628f23c6c61f4df4cb7d32924"
ASSETS = [
    "logo.png", "lyrics/title.lrc", "music/title.ogg", "fonts/SAOUITT-Regular.ttf",
    "fonts/SAOUITT-Bold.ttf", "fonts/SAOWelcomeTT-Regular.ttf",
    "neoforge/neoforge-1.20.1-47.1.106-offline.zip",
    *(f"music/helmet_{part}.ogg" for part in ("intro", "loop", "outro")),
    *(f"wallpapers/wallpaper_{n:02}.jpg" for n in range(1, 17)),
]


def restore(jar, dest):
    if digest(jar) != BASELINE:
        raise ValueError("Expected official 0.1.5 baseline")
    with ZipFile(jar) as archive:
        for name in ASSETS:
            data = archive.read("assets/sao-launcher/" + name)
            target = dest / name
            target.parent.mkdir(parents=True, exist_ok=True)
            if target.exists():
                if target.read_bytes() != data:
                    raise ValueError("Refusing to replace local asset " + name)
            else:
                with target.open("xb") as output:
                    output.write(data)


def verify(document, signature, public=PUBLIC):
    raw = base64.b64decode(signature, validate=True)
    if len(raw) != 64 or base64.b64encode(raw) != signature:
        raise ValueError("Invalid Ed25519 signature format")
    with tempfile.TemporaryDirectory() as tmp:
        key, sig = Path(tmp) / "public.der", Path(tmp) / "signature"
        key.write_bytes(base64.b64decode(public, validate=True))
        sig.write_bytes(raw)
        subprocess.run(["openssl", "pkeyutl", "-verify", "-pubin", "-keyform", "DER",
                        "-inkey", key, "-rawin", "-in", document, "-sigfile", sig], check=True)


def policy(previous, jar):
    verify(previous, previous.with_suffix(".json.sig").read_bytes())
    data = json.loads(previous.read_bytes())
    version = release_version(jar)
    if jar.name != f"NerveGear-Launcher-{version}.jar":
        raise ValueError("Unexpected JAR name")
    if tuple(map(int, version.split("."))) <= tuple(map(int, data["launcher"]["latest"].split("."))):
        raise ValueError("Launcher version must increase")
    data["sequence"] += 1
    data["launcher"].update(latest=version, file=jar.name, size=jar.stat().st_size,
                            sha256=digest(jar), nativeRequired=True)
    return (json.dumps(data, ensure_ascii=False, indent=2) + "\n").encode()


def check_jar(jar):
    verify_pack_mode(jar, False)
    with ZipFile(jar) as archive:
        for name in ASSETS:
            if not archive.getinfo("assets/sao-launcher/" + name).file_size:
                raise ValueError("Empty asset " + name)
        props = archive.read("assets/hmcl.properties")
        if not re.search(rb"^hmcl\.microsoft\.auth\.id=[^\s]+", props, re.M):
            raise ValueError("Missing Microsoft application ID")
        if archive.testzip():
            raise ValueError("Invalid JAR CRC")


def check_setup(setup, jar, version):
    subprocess.run(["7zz", "t", setup], check=True, stdout=subprocess.DEVNULL)
    with tempfile.TemporaryDirectory() as directory:
        subprocess.run(["7zz", "x", "-y", "-o" + directory, setup], check=True, stdout=subprocess.DEVNULL)
        payload = Path(directory) / ".nervegear-update-new"
        if digest(payload / "app/launcher.jar") != digest(jar):
            raise ValueError("Embedded JAR differs from the candidate")
        config, = (payload / "app").glob("*.cfg")
        if "app.version=" + version not in config.read_text(encoding="utf-8").splitlines():
            raise ValueError("Windows bootstrap version mismatch")
        for file in ("runtime/bin/javaw.exe", "runtime/bin/server/jvm.dll", "NerveGear启动器.exe"):
            with (payload / file).open("rb") as source:
                if source.read(2) != b"MZ":
                    raise ValueError("Invalid Windows runtime component " + file)
        if not (payload / "runtime/lib/modules").stat().st_size:
            raise ValueError("Empty runtime modules")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=["restore", "check", "draft", "verify"])
    parser.add_argument("path", type=Path)
    parser.add_argument("--previous", type=Path)
    args = parser.parse_args()
    if args.mode == "restore":
        restore(args.path, Path("HMCL/src/main/resources/assets/sao-launcher"))
        return
    jar, = args.path.glob("NerveGear-Launcher-*.jar")
    check_jar(jar)
    if args.mode == "check":
        setup, = args.path.glob("*.exe")
        check_setup(setup, jar, release_version(jar))
        return
    expected = policy(args.previous, jar)
    candidate = args.path / "version.json"
    if args.mode == "draft":
        with candidate.open("xb") as file:
            file.write(expected)
    else:
        if candidate.read_bytes() != expected:
            raise ValueError("Stale or modified draft")
        verify(candidate, (args.path / "version.json.sig").read_bytes())


if __name__ == "__main__":
    main()
