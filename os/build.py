#!/usr/bin/env python3
"""Assemble a PettyOS emulator image from the pinned ARM64 Android 16 SDK image."""
import base64
import hashlib
import os
from pathlib import Path
import shutil
import struct
import subprocess
import sys
import tempfile
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / ".work/os"
BASE = WORK / "base/arm64-v8a"
IMAGE = WORK / "image"
MIB = 1024 * 1024
SECTOR = 512
# SDK android-36;default;arm64-v8a, revision 2. This layout is specific to this release.
SUPER = 2 * MIB
PARTITIONS = {"system": (2048, 1836728), "system_dlkm": (1839104, 14448),
              "system_ext": (1855488, 424176), "product": (2281472, 620904),
              "vendor": (2904064, 189784)}
PRODUCT_FS = 312803328
PRODUCT_SIZE = 464 * MIB
ZIP_URL = "https://dl.google.com/android/repository/sys-img/android/arm64-v8a-36_r02.zip"
ZIP_SHA = "c6194eb8ace128b174ea86b5fbc0c78204147123b3b5ce6d0e3d615a06ad31d1"
AVB_URL = ("https://android.googlesource.com/platform/external/avb/+/"
           "refs/tags/android-16.0.0_r1/avbtool.py?format=TEXT")
AVB_SHA = "e5a664a38db623da00f080219bc0ee60a640a9dc4a872803616fae4938ac749b"


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def get(url, dest, expected, encoded=False):
    if not dest.exists():
        print("Fetching", dest.name, flush=True)
        with urllib.request.urlopen(url, timeout=100) as response, dest.with_suffix(".part").open("wb") as f:
            if encoded:
                f.write(base64.b64decode(response.read()))
            else:
                shutil.copyfileobj(response, f)
        dest.with_suffix(".part").replace(dest)
    with dest.open("rb") as f:
        require(hashlib.file_digest(f, "sha256").hexdigest() == expected, f"Unexpected SHA-256 for {dest}")


def prepare():
    WORK.mkdir(parents=True, exist_ok=True)
    if not (BASE / ".verified").exists():
        get(ZIP_URL, WORK / "image.zip", ZIP_SHA)
        with zipfile.ZipFile(WORK / "image.zip") as archive:
            archive.extractall(WORK / "base")
        (BASE / ".verified").write_text(ZIP_SHA)
    require((BASE / ".verified").read_text() == ZIP_SHA, "Unexpected Android base revision")
    get(AVB_URL, WORK / "avbtool.py", AVB_SHA, True)
    if not (WORK / "emulator.pem").exists():
        old = os.umask(0o077)
        try:
            subprocess.run(["openssl", "genrsa", "-out", WORK / "emulator.pem", "4096"], check=True)
        finally:
            os.umask(old)


def e2fs(tool, *args, allowed=(0,)):
    # Only the temporary, regular product.img file is ever opened for writing.
    env = os.environ.copy()
    prefix = Path(os.getenv("E2FSPROGS", "/opt/homebrew/opt/e2fsprogs"))
    binary = prefix / "sbin" / tool
    if not binary.exists():
        binary = shutil.which(tool)
    require(binary, "Install e2fsprogs with brew or set E2FSPROGS")
    if "E2FSPROGS" in env:
        env["DYLD_LIBRARY_PATH"] = f"{prefix}/lib:/opt/homebrew/opt/gettext/lib"
    command = [binary, *args]
    if tool != "resize2fs":
        command.append("product.img")
    p = subprocess.run(command, capture_output=True, env=env, text=True)
    require(p.returncode in allowed, p.stderr + p.stdout)
    return p.stdout


def avb(*args):
    return subprocess.check_output([sys.executable, WORK / "avbtool.py", *args], text=True).strip()


def boot_animation():
    subprocess.run(["swift", ROOT / "os/Boot.swift", "frames"], check=True)
    with zipfile.ZipFile("bootanimation.zip", "w", compression=zipfile.ZIP_STORED) as archive:
        for entry in sorted(Path("frames").rglob("*")):
            if entry.is_file():
                archive.write(entry, entry.relative_to("frames"))


def unpack():
    with (BASE / "system.img").open("rb") as disk:
        disk.seek(MIB)
        Path("base.img").write_bytes(disk.read(MIB))
        for name, (start, count) in PARTITIONS.items():
            disk.seek(SUPER + start * SECTOR)
            length = PRODUCT_FS if name == "product" else count * SECTOR
            with open(name + ".img", "wb") as out:
                while length:
                    data = disk.read(min(length, 4*MIB))
                    require(data, "Truncated Android image")
                    out.write(data)
                    length -= len(data)
    original = avb("calculate_vbmeta_digest", "--image", "base.img")
    require(original in (BASE / "VerifiedBootParams.textproto").read_text(), "Unexpected base vbmeta")


def install(apk):
    # Expand before converting the read-only deduplicated ext4 layout.
    e2fs("resize2fs", "-f", "-p", "product.img", "448M")
    e2fs("e2fsck", "-fy", "-E", "unshare_blocks", allowed=(0, 1))
    props = e2fs("debugfs", "-R", "cat /etc/build.prop")
    require("ro.product.product.model=Android SDK built for arm64" in props, "Unknown product properties")
    props = props.replace("ro.product.product.model=Android SDK built for arm64",
                          "ro.product.product.model=PettyOS One")
    props = props.replace("ro.product.product.brand=Android", "ro.product.product.brand=PettyOS")
    props = props.replace("ro.product.product.manufacturer=unknown", "ro.product.product.manufacturer=PettyOS")
    props += "\nro.config.wallpaper=/product/media/petty-wallpaper.png\nro.product.bootanim.file=bootanimation.zip\n"
    Path("build.prop").write_text(props)
    shutil.copyfile(apk, "PettyOS.apk")
    shutil.copyfile(WORK / "navigation/PettyNavigation.apk", "PettyNavigation.apk")
    shutil.copyfile(ROOT / "os/lock.png", "lock.png")
    files = {"PettyOS.apk": "/app/PettyOS/PettyOS.apk", "bootanimation.zip": "/media/bootanimation.zip",
             "PettyNavigation.apk": "/overlay/PettyNavigation.apk",
             "lock.png": "/media/petty-wallpaper.png", "build.prop": "/etc/build.prop"}
    commands = ["rm /etc/build.prop", "mkdir /app/PettyOS"]
    commands += [f"write {src} {dest}" for src, dest in files.items()]
    Path("context").write_bytes(b"u:object_r:system_file:s0\0")
    for item in ["/app/PettyOS", *files.values()]:
        mode = "040755" if item == "/app/PettyOS" else "0100644"
        commands.extend([f"set_inode_field {item} mode {mode}", f"set_inode_field {item} uid 0",
                         f"set_inode_field {item} gid 0", f"ea_set -f context {item} security.selinux"])
    Path("install.txt").write_text("\n".join(commands) + "\n")
    e2fs("debugfs", "-w", "-f", "install.txt")
    for src, dest in files.items():
        e2fs("debugfs", "-R", f"dump {dest} verify")
        require(Path("verify").read_bytes() == Path(src).read_bytes(), f"Failed to write {dest}")
        Path("verify").unlink()
        require("system_file:s0" in e2fs("debugfs", "-R", f"ea_list {dest}"), f"Bad label on {dest}")
    e2fs("e2fsck", "-fn")


def sign():
    key = WORK / "emulator.pem"
    avb("add_hashtree_footer", "--image", "product.img", "--partition_size", str(PRODUCT_SIZE),
        "--partition_name", "product", "--hash_algorithm", "sha256", "--do_not_generate_fec",
        "--key", key, "--algorithm", "SHA256_RSA4096")
    print(avb("verify_image", "--image", "product.img", "--key", key), flush=True)
    # avbtool takes the last descriptor for each partition. Keep the SDK's other descriptors.
    avb("make_vbmeta_image", "--output", "vbmeta.img", "--algorithm", "SHA256_RSA4096",
        "--key", key, "--include_descriptors_from_image", "base.img",
        "--include_descriptors_from_image", "product.img")
    digest = avb("calculate_vbmeta_digest", "--image", "vbmeta.img")
    # The chained 'system' descriptor and the original chain's size do not change.
    meta = Path("vbmeta.img").read_bytes()
    total = len(meta) + 6848 - 5120
    require(len(meta) <= MIB, "vbmeta is too large")
    params = [f"androidboot.vbmeta.{k}={v}" for k, v in (
        ("size", total), ("hash_alg", "sha256"), ("digest", digest))]
    Path("params").write_text('major_version: 2\n' + ''.join(f'param: "{p}"\n' for p in params))
    return meta


def resize_metadata(data):
    # liblp v10.0, one linear extent per partition. Grow product into the free
    # tail of super, moving the untouched vendor extent to the next MiB boundary.
    require(data[:12] == struct.pack("<IHHI", 0x414c5030, 10, 0, 128), "Unsupported liblp header")
    header = bytearray(data[:128])
    n, = struct.unpack_from("<I", header, 44)
    tables = bytearray(data[128:128+n])
    require(struct.unpack_from("<III", header, 92) == (260, 5, 24), "Unexpected extent table")
    for index, (name, (start, count)) in enumerate(PARTITIONS.items()):
        require(tables[52*index:52*index+36].split(b"\0")[0] == name.encode(), "Unexpected partition")
        require(struct.unpack_from("<QIQI", tables, 260+index*24) == (count, 0, start, 0),
                "Unsupported partition layout")
    vendor = PARTITIONS["product"][0] + PRODUCT_SIZE // SECTOR
    require((vendor + PARTITIONS["vendor"][1]) * SECTOR <= 1895825408, "Out of space in super")
    struct.pack_into("<Q", tables, 260+3*24, PRODUCT_SIZE // SECTOR)
    struct.pack_into("<Q", tables, 260+4*24+12, vendor)
    header[48:80] = hashlib.sha256(tables).digest()
    header[12:44] = bytes(32)
    header[12:44] = hashlib.sha256(header).digest()
    return header + tables, vendor


def assemble(meta):
    shutil.copyfile(BASE / "system.img", "disk.img")
    with open("disk.img", "r+b") as disk:
        disk.seek(MIB)
        disk.write(meta.ljust(MIB, b"\0"))
        for slot in range(4):
            offset = SUPER + 12288 + slot * 65536
            disk.seek(offset)
            updated, vendor = resize_metadata(disk.read(65536))
            disk.seek(offset)
            disk.write(updated)
        for name, start in [("product", PARTITIONS["product"][0]), ("vendor", vendor)]:
            disk.seek(SUPER + start * SECTOR)
            with open(name + ".img", "rb") as part:
                shutil.copyfileobj(part, disk, 4*MIB)
    if not IMAGE.exists():
        shutil.copytree(BASE, IMAGE, ignore=shutil.ignore_patterns("system.img", ".verified"))
    Path("disk.img").replace(IMAGE / "system.img")
    Path("params").replace(IMAGE / "VerifiedBootParams.textproto")


def main():
    apk = ROOT / "app/build/outputs/apk/petty/app-petty.apk"
    require(apk.is_file(), "Run ./gradlew assemblePetty first")
    require(subprocess.run([ROOT / "os/is-running.sh"]).returncode == 1,
            "Close the PettyOS System emulator before rebuilding")
    prepare()
    with tempfile.TemporaryDirectory(dir=WORK) as stage:
        os.chdir(stage)
        try:
            boot_animation()
            unpack()
            install(apk)
            assemble(sign())
        finally:
            os.chdir(ROOT)
    print("Built", IMAGE / "system.img")


if __name__ == "__main__":
    main()
