"""Build the PSNova Recomp APK with the Android SDK tools and JDK 17. It never contains game files."""

import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
BUILD = ROOT / "build"
APP = ROOT / "app" / "src" / "main"
NAMESPACE = "dev.vitanative.library"  # where the app's generated R class goes
ENGINE_LIBS = ("libmain.so", "libSDL3.so")
DRIVER_LIBS = ("libnativ_vulkan.so", "libmain_hook.so", "libhook_impl.so")
TOOL_LIBS = ("libvita_python.so", "libvita_zig.so")
# parts of the base toolkit that the app does not use
UNUSED = ("packs/", "nativ/pipeline/", "nativ/recompiler/", "prepare_game",
          *(f"python/lib/python3.14/{name}/" for name in ("test", "idlelib", "tkinter", "turtledemo")))
SCRIPTS = ("generate_guest.sh", "extract_firmware.sh", "experimental_launch.py",
           "guest_module.c", "guest_module.h", "guest_module.map")


def run(*arguments):
    subprocess.run([str(argument) for argument in arguments], check=True, cwd=ROOT)


def own_tools():
    """The files of the on-device toolkit that come from this repository: {name in the ZIP: file}."""
    files = {name: ROOT / "tools/android" / name for name in SCRIPTS}
    for folder in ("pipeline", "recompiler"):
        for path in sorted((ROOT / "engine" / folder).rglob("*")):
            relative = path.relative_to(ROOT / "engine")
            if path.is_file() and not {"tests", "__pycache__"} & set(relative.parts):
                files["nativ/" + relative.as_posix()] = path
    return files


def stage_toolkit(base, output):
    """Copy the base toolkit (Python, compiler, headers) and put this repository's own files in it."""
    own = own_tools()
    with zipfile.ZipFile(base) as source, zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as target:
        for item in source.infolist():
            name = item.filename
            if item.is_dir() or name in own or name.startswith(UNUSED):
                continue
            target.writestr(name, source.read(item))
        for name, path in own.items():
            data = path.read_bytes()
            target.writestr(name, data if b"\0" in data else data.replace(b"\r\n", b"\n"))


def build(args):
    java, javac, keytool = (args.jdk / "bin" / name for name in ("java", "javac", "keytool"))
    aapt, zipalign = args.build_tools / "aapt2", args.build_tools / "zipalign"
    d8, signer = args.build_tools / "lib/d8.jar", args.build_tools / "lib/apksigner.jar"
    android = args.platform / "android.jar"
    BUILD.mkdir(exist_ok=True)
    key, alias, password = args.keystore, args.key_alias, "env:PSNOVA_KEY_PASSWORD"
    if not args.release:
        key, alias, password = BUILD / "debug.keystore", "androiddebugkey", "pass:android"
        if not key.exists():
            run(keytool, "-genkeypair", "-keystore", key, "-storepass", "android", "-keypass", "android",
                "-alias", alias, "-dname", "CN=Android Debug", "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000")
    with tempfile.TemporaryDirectory(prefix="apk-", dir=BUILD) as staging:
        tmp = Path(staging)
        classes, dex, generated, assets = (tmp / name for name in ("classes", "dex", "generated", "assets"))
        for folder in (classes, dex, generated):
            folder.mkdir()
        shutil.copytree(APP / "assets", assets, ignore=shutil.ignore_patterns("__pycache__", "*.pyc", ".DS_Store"))
        shutil.copytree(args.runtime / "licenses", assets / "licenses")
        shutil.copyfile(ROOT / "LICENSE", assets / "licenses" / "psnova-recomp-gpl-2.0.txt")
        stage_toolkit(args.toolkit / "builder.zip", assets / "builder.zip")
        unsigned, compiled = tmp / "unsigned.apk", tmp / "resources.zip"
        run(aapt, "compile", "--dir", APP / "res", "-o", compiled)
        run(aapt, "link", "-I", android, "--manifest", APP / "AndroidManifest.xml", "-A", assets, "--java", generated,
            "--custom-package", NAMESPACE, *([] if args.release else ["--debug-mode"]), "-o", unsigned, compiled)
        run(javac, "--release", "17", "-Xlint:-options", "-nowarn", "-encoding", "UTF-8", "-cp", android, "-d", classes,
            *sorted((APP / "java").rglob("*.java")), *sorted(generated.rglob("*.java")))
        run(java, "-cp", d8, "com.android.tools.r8.D8", "--release" if args.release else "--debug", "--lib", android,
            "--min-api", "33", "--output", dex, *sorted(classes.rglob("*.class")))
        with zipfile.ZipFile(unsigned, "a") as archive:
            for item in sorted(dex.glob("classes*.dex")):
                archive.write(item, item.name, compress_type=zipfile.ZIP_DEFLATED)
            for folder, names in ((args.engine, ENGINE_LIBS), (args.runtime, DRIVER_LIBS), (args.toolkit, TOOL_LIBS)):
                for name in names:
                    # The app unpacks its libraries when it is installed, so they can be compressed here.
                    archive.write(folder / name, "lib/arm64-v8a/" + name, compress_type=zipfile.ZIP_DEFLATED)
        aligned, signed = tmp / "aligned.apk", tmp / "signed.apk"
        run(zipalign, "-P", "16", "4", unsigned, aligned)
        run(java, "-jar", signer, "sign", "--ks", key, "--ks-key-alias", alias, "--ks-pass", password,
            "--out", signed, aligned)
        run(java, "-jar", signer, "verify", signed)
        output = BUILD / ("psnova-recomp.apk" if args.release else "psnova-recomp-debug.apk")
        signed.replace(output)
        return output


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jdk", type=Path, required=True)
    parser.add_argument("--platform", type=Path, required=True, help="Android SDK platforms/android-36")
    parser.add_argument("--build-tools", type=Path, required=True, help="Android SDK build-tools/36.0.0")
    parser.add_argument("--engine", type=Path, required=True, help="The split folder made by engine/build_android.sh")
    parser.add_argument("--runtime", type=Path, required=True, help="The GPU driver loader libraries and the licences folder")
    parser.add_argument("--toolkit", type=Path, required=True, help="The on-device Python and compiler")
    parser.add_argument("--release", action="store_true", help="Sign with your own key. Needs PSNOVA_KEY_PASSWORD.")
    parser.add_argument("--keystore", type=Path)
    parser.add_argument("--key-alias", default="psnova")
    args = parser.parse_args()
    if args.release and not (args.keystore and os.environ.get("PSNOVA_KEY_PASSWORD")):
        parser.error("--release needs --keystore and PSNOVA_KEY_PASSWORD")
    for name, value in vars(args).items():
        if isinstance(value, Path):
            setattr(args, name, value.resolve())
    print(build(args))
