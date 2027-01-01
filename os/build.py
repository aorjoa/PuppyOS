#!/usr/bin/env python3
"""Assemble a PuppyOS emulator image from Android 16 ARM64 (Google Play GMS if installed, else AOSP)."""
import base64
import hashlib
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import urllib.request
import zipfile
import zlib

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / ".work/os"
BASE = WORK / "base/arm64-v8a"
IMAGE = WORK / "image"
MIB = 1024 * 1024
SECTOR = 512
SUPER = 2 * MIB

# Default AOSP fallback (android-36;default;arm64-v8a, revision 2).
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


def sdk_google_play_base():
    android_home = Path(os.getenv("ANDROID_HOME", Path.home() / "Library/Android/sdk"))
    candidate = android_home / "system-images/android-36/google_apis_playstore/arm64-v8a"
    return candidate if (candidate / "system.img").is_file() else None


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


def prepare(google_base):
    WORK.mkdir(parents=True, exist_ok=True)
    if google_base is None:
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


def erofs_tool(tool, *args):
    env = os.environ.copy()
    prefix = Path(os.getenv("EROFS_TOOLS", WORK / "erofs"))
    binary = prefix / "bin" / tool
    if not binary.exists():
        binary = shutil.which(tool)
    require(binary, "Install erofs-utils with brew or set EROFS_TOOLS")
    if (prefix / "lib").is_dir():
        env["DYLD_LIBRARY_PATH"] = str(prefix / "lib")
    p = subprocess.run([str(binary), *args], capture_output=True, env=env, text=True)
    require(p.returncode == 0, p.stderr + p.stdout)
    return p.stdout


def avb(*args):
    return subprocess.check_output([sys.executable, WORK / "avbtool.py", *args], text=True).strip()


def boot_animation():
    subprocess.run(["swift", ROOT / "os/Boot.swift", "frames"], check=True)
    with zipfile.ZipFile("bootanimation.zip", "w", compression=zipfile.ZIP_STORED) as archive:
        for entry in sorted(Path("frames").rglob("*")):
            if entry.is_file():
                archive.write(entry, entry.relative_to("frames"))


def set_selinux(path, context="u:object_r:system_file:s0"):
    subprocess.run(["/usr/bin/xattr", "-w", "security.selinux", context, str(path)], check=True)


def parse_liblp(data):
    require(data[:12] == struct.pack("<IHHI", 0x414c5030, 10, 0, 128), "Unsupported liblp header")
    tables_size, = struct.unpack_from("<I", data, 44)
    p_off, p_num, p_sz = struct.unpack_from("<III", data, 80)
    e_off, e_num, e_sz = struct.unpack_from("<III", data, 92)
    bd_off, bd_num, bd_sz = struct.unpack_from("<III", data, 116)
    tables = data[128:128 + tables_size]
    parts = {}
    for i in range(p_num):
        name = tables[p_off + i * p_sz:p_off + i * p_sz + 36].split(b"\0")[0].decode()
        first_ext, num_ext = struct.unpack_from("<II", tables, p_off + i * p_sz + 40)
        require(num_ext == 1, f"Expected single extent for {name}")
        cnt, ttype, target, src = struct.unpack_from("<QIQI", tables, e_off + first_ext * e_sz)
        parts[name] = (first_ext, target, cnt)
    return parts, (p_off, p_num, p_sz), (e_off, e_num, e_sz), (bd_off, bd_num, bd_sz)


def build_google_play(google_base, apk):
    """Build PuppyOS System on top of Google Play Android 16 (with GMS, Play Store, and YouTube)."""
    src_img = google_base / "system.img"
    with src_img.open("rb") as disk:
        disk.seek(MIB)
        base_vb = disk.read(MIB)
        Path("base.img").write_bytes(base_vb)
        disk.seek(SUPER + 12288)
        lp_data = disk.read(65536)
    parts, _, _, _ = parse_liblp(lp_data)
    prod_ext, prod_start, prod_count = parts["product"]
    dlkm_ext, dlkm_start, dlkm_count = parts["system_dlkm"]
    _, sys_start, sys_count = parts["system"]
    require(dlkm_start > prod_start, "Expected system_dlkm after product in Google Play image")

    # avbtool calculate_vbmeta_digest follows the chained 'system' descriptor using ./system.img.
    with src_img.open("rb") as disk, open("system.img", "wb") as out:
        disk.seek(SUPER + sys_start * SECTOR)
        rem = sys_count * SECTOR
        while rem:
            chunk = disk.read(min(rem, 4 * MIB))
            require(chunk, "Truncated system partition")
            out.write(chunk)
            rem -= len(chunk)

    # Verify base vbmeta digest matches VerifiedBootParams.textproto.
    vb_params_text = (google_base / "VerifiedBootParams.textproto").read_text()
    original_digest = avb("calculate_vbmeta_digest", "--image", "base.img")
    require(original_digest in vb_params_text, "Unexpected base vbmeta digest")
    m_size = re.search(r"androidboot\.vbmeta\.size=(\d+)", vb_params_text)
    require(m_size is not None, "Missing vbmeta size in VerifiedBootParams.textproto")
    orig_total = int(m_size.group(1))
    auth_sz, aux_sz = struct.unpack_from(">QQ", base_vb, 12)
    orig_vb_size = 256 + auth_sz + aux_sz

    # Extract product EROFS preserving all Google GMS/YouTube files, permissions, symlinks, and SELinux labels.
    prod_dir = Path("product_fs")
    prod_offset = str(SUPER + prod_start * SECTOR)
    erofs_tool("fsck.erofs", f"--offset={prod_offset}", f"--extract={prod_dir}",
               "--xattrs", "--preserve-perms", "--overwrite", str(src_img))

    # Patch product/etc/build.prop for PuppyOS One while preserving Google's GMS properties.
    bp = prod_dir / "etc/build.prop"
    props = bp.read_text()
    require("ro.product.product.model=sdk_gphone64_arm64" in props, "Unknown Google Play product properties")
    props = props.replace("ro.product.product.model=sdk_gphone64_arm64", "ro.product.product.model=PuppyOS One")
    props += "\nro.config.wallpaper=/product/media/puppy-wallpaper.png\nro.product.bootanim.file=bootanimation.zip\n"
    bp.write_text(props)
    os.chmod(bp, 0o644)
    set_selinux(bp)

    # Install PuppyOS priv-app, permissions, overlays, wallpaper, and boot animation.
    additions = [
        (apk, prod_dir / "priv-app/PuppyOS/PuppyOS.apk"),
        (ROOT / "os/privapp-permissions-puppyos.xml", prod_dir / "etc/permissions/privapp-permissions-puppyos.xml"),
        (Path("bootanimation.zip"), prod_dir / "media/bootanimation.zip"),
        (WORK / "navigation/PuppyNavigation.apk", prod_dir / "overlay/PuppyNavigation.apk"),
        (WORK / "lockscreen/PuppyLockscreen.apk", prod_dir / "overlay/PuppyLockscreen.apk"),
        (ROOT / "os/lock.png", prod_dir / "media/puppy-wallpaper.png"),
    ]
    for src, dst in additions:
        if not dst.parent.exists():
            dst.parent.mkdir(parents=True, exist_ok=True)
            os.chmod(dst.parent, 0o755)
            set_selinux(dst.parent)
        shutil.copyfile(src, dst)
        os.chmod(dst, 0o644)
        set_selinux(dst)

    # Repack product as 4K-block LZ4HC EROFS image.
    erofs_tool("mkfs.erofs", "-b4096", "-zlz4hc", "--all-root", "product.img", str(prod_dir))
    raw_size = Path("product.img").stat().st_size
    # Leave ~3% + 24 MiB headroom for AVB hashtree + FEC footer, rounded up to 4 MiB.
    part_size = ((int(raw_size * 1.04) + 24 * MIB + 4 * MIB - 1) // (4 * MIB)) * (4 * MIB)

    key = WORK / "emulator.pem"
    avb("add_hashtree_footer", "--image", "product.img", "--partition_size", str(part_size),
        "--partition_name", "product", "--hash_algorithm", "sha256", "--do_not_generate_fec",
        "--key", key, "--algorithm", "SHA256_RSA4096")
    print(avb("verify_image", "--image", "product.img", "--key", key), flush=True)
    avb("make_vbmeta_image", "--output", "vbmeta.img", "--algorithm", "SHA256_RSA4096",
        "--key", key, "--include_descriptors_from_image", "base.img",
        "--include_descriptors_from_image", "product.img")
    digest = avb("calculate_vbmeta_digest", "--image", "vbmeta.img")
    meta = Path("vbmeta.img").read_bytes()
    total = len(meta) + orig_total - orig_vb_size
    require(len(meta) <= MIB, "vbmeta is too large")
    params = [f"androidboot.vbmeta.{k}={v}" for k, v in (
        ("size", total), ("hash_alg", "sha256"), ("digest", digest))]
    Path("params").write_text('major_version: 2\n' + ''.join(f'param: "{p}"\n' for p in params))

    # Extract untouched system_dlkm so we can relocate it immediately after the expanded product partition.
    with src_img.open("rb") as disk:
        disk.seek(SUPER + dlkm_start * SECTOR)
        dlkm_bytes = disk.read(dlkm_count * SECTOR)

    new_prod_count = part_size // SECTOR
    # Align system_dlkm to 1 MiB (2048 sectors) after product.
    new_dlkm_start = ((prod_start + new_prod_count + 2047) // 2048) * 2048
    new_super_sectors = ((new_dlkm_start + dlkm_count + 4095) // 2048) * 2048
    super_lba_start = SUPER // SECTOR  # 4096
    new_super_end_lba = super_lba_start + new_super_sectors + 2048 - 1
    # Add 2048 sectors (1 MiB) after super for backup GPT.
    new_disk_sectors = new_super_end_lba + 1 + 2048
    new_disk_size = new_disk_sectors * SECTOR

    shutil.copyfile(src_img, "disk.img")
    with open("disk.img", "r+b") as disk:
        disk.truncate(new_disk_size)
        # Update vbmeta.
        disk.seek(MIB)
        disk.write(meta.ljust(MIB, b"\0"))

        # Update liblp metadata across all 4 slots.
        for slot in range(4):
            offset = SUPER + 12288 + slot * 65536
            disk.seek(offset)
            raw = disk.read(65536)
            header = bytearray(raw[:128])
            tables_size, = struct.unpack_from("<I", header, 44)
            e_off, _, e_sz = struct.unpack_from("<III", header, 92)
            bd_off, _, _ = struct.unpack_from("<III", header, 116)
            tables = bytearray(raw[128:128 + tables_size])
            # Update product extent count and system_dlkm extent start (LP_TARGET_TYPE_LINEAR = 0).
            struct.pack_into("<QIQI", tables, e_off + prod_ext * e_sz, new_prod_count, 0, prod_start, 0)
            struct.pack_into("<QIQI", tables, e_off + dlkm_ext * e_sz, dlkm_count, 0, new_dlkm_start, 0)
            # Update super block_device size (bytes).
            struct.pack_into("<Q", tables, bd_off + 16, new_super_sectors * SECTOR)
            header[48:80] = hashlib.sha256(tables).digest()
            header[12:44] = bytes(32)
            header[12:44] = hashlib.sha256(header).digest()
            disk.seek(offset)
            disk.write(header + tables)

        # Write new product.img and relocated system_dlkm.
        disk.seek(SUPER + prod_start * SECTOR)
        with open("product.img", "rb") as prod_f:
            shutil.copyfileobj(prod_f, disk, 4 * MIB)
        disk.seek(SUPER + new_dlkm_start * SECTOR)
        disk.write(dlkm_bytes)

        # Update Protective MBR + Primary GPT + Backup GPT for expanded disk/super size.
        disk.seek(0)
        mbr = bytearray(disk.read(512))
        struct.pack_into("<I", mbr, 446 + 12, min(0xFFFFFFFF, new_disk_sectors - 1))
        disk.seek(0)
        disk.write(mbr)

        disk.seek(512)
        gpt_hdr = bytearray(disk.read(512))
        pe_lba, pe_num, pe_sz, _ = struct.unpack_from("<QIII", gpt_hdr, 72)
        disk.seek(pe_lba * 512)
        pe_bytes = bytearray(disk.read(pe_num * pe_sz))
        # Update super GPT entry (index 1) end LBA.
        super_name = pe_bytes[pe_sz + 56:pe_sz + 128].decode("utf-16le").rstrip("\0")
        require(super_name == "super", f"Expected GPT entry 1 to be super, got {super_name}")
        struct.pack_into("<Q", pe_bytes, pe_sz + 40, new_super_end_lba)
        pe_crc = zlib.crc32(pe_bytes) & 0xFFFFFFFF

        bak_hdr_lba = new_disk_sectors - 1
        bak_pe_lba = bak_hdr_lba - (pe_num * pe_sz // 512)
        last_usable_lba = bak_pe_lba - 1

        # Primary GPT header.
        struct.pack_into("<Q", gpt_hdr, 24, 1)
        struct.pack_into("<Q", gpt_hdr, 32, bak_hdr_lba)
        struct.pack_into("<Q", gpt_hdr, 48, last_usable_lba)
        struct.pack_into("<Q", gpt_hdr, 72, 2)
        struct.pack_into("<I", gpt_hdr, 88, pe_crc)
        struct.pack_into("<I", gpt_hdr, 16, 0)
        struct.pack_into("<I", gpt_hdr, 16, zlib.crc32(gpt_hdr[:92]) & 0xFFFFFFFF)
        disk.seek(512)
        disk.write(gpt_hdr)
        disk.seek(2 * 512)
        disk.write(pe_bytes)

        # Backup GPT entries + header.
        bak_hdr = bytearray(gpt_hdr)
        struct.pack_into("<Q", bak_hdr, 24, bak_hdr_lba)
        struct.pack_into("<Q", bak_hdr, 32, 1)
        struct.pack_into("<Q", bak_hdr, 72, bak_pe_lba)
        struct.pack_into("<I", bak_hdr, 16, 0)
        struct.pack_into("<I", bak_hdr, 16, zlib.crc32(bak_hdr[:92]) & 0xFFFFFFFF)
        disk.seek(bak_pe_lba * 512)
        disk.write(pe_bytes)
        disk.seek(bak_hdr_lba * 512)
        disk.write(bak_hdr)

    if IMAGE.exists():
        shutil.rmtree(IMAGE)
    shutil.copytree(google_base, IMAGE, ignore=shutil.ignore_patterns("system.img", ".verified"))
    Path("disk.img").replace(IMAGE / "system.img")
    Path("params").replace(IMAGE / "VerifiedBootParams.textproto")


def unpack():
    with (BASE / "system.img").open("rb") as disk:
        disk.seek(MIB)
        Path("base.img").write_bytes(disk.read(MIB))
        for name, (start, count) in PARTITIONS.items():
            disk.seek(SUPER + start * SECTOR)
            length = PRODUCT_FS if name == "product" else count * SECTOR
            with open(name + ".img", "wb") as out:
                while length:
                    data = disk.read(min(length, 4 * MIB))
                    require(data, "Truncated Android image")
                    out.write(data)
                    length -= len(data)
    original = avb("calculate_vbmeta_digest", "--image", "base.img")
    require(original in (BASE / "VerifiedBootParams.textproto").read_text(), "Unexpected base vbmeta")


def install(apk):
    e2fs("resize2fs", "-f", "-p", "product.img", "448M")
    e2fs("e2fsck", "-fy", "-E", "unshare_blocks", allowed=(0, 1))
    props = e2fs("debugfs", "-R", "cat /etc/build.prop")
    require("ro.product.product.model=Android SDK built for arm64" in props, "Unknown product properties")
    props = props.replace("ro.product.product.model=Android SDK built for arm64",
                          "ro.product.product.model=PuppyOS One")
    props = props.replace("ro.product.product.brand=Android", "ro.product.product.brand=PuppyOS")
    props = props.replace("ro.product.product.manufacturer=unknown", "ro.product.product.manufacturer=PuppyOS")
    props += "\nro.config.wallpaper=/product/media/puppy-wallpaper.png\nro.product.bootanim.file=bootanimation.zip\n"
    Path("build.prop").write_text(props)
    shutil.copyfile(apk, "PuppyOS.apk")
    shutil.copyfile(ROOT / "os/privapp-permissions-puppyos.xml", "privapp-permissions-puppyos.xml")
    shutil.copyfile(WORK / "navigation/PuppyNavigation.apk", "PuppyNavigation.apk")
    shutil.copyfile(WORK / "lockscreen/PuppyLockscreen.apk", "PuppyLockscreen.apk")
    shutil.copyfile(ROOT / "os/lock.png", "lock.png")
    files = {"PuppyOS.apk": "/priv-app/PuppyOS/PuppyOS.apk",
             "privapp-permissions-puppyos.xml": "/etc/permissions/privapp-permissions-puppyos.xml",
             "bootanimation.zip": "/media/bootanimation.zip",
             "PuppyNavigation.apk": "/overlay/PuppyNavigation.apk",
             "PuppyLockscreen.apk": "/overlay/PuppyLockscreen.apk",
             "lock.png": "/media/puppy-wallpaper.png", "build.prop": "/etc/build.prop"}
    commands = ["rm /etc/build.prop", "mkdir /priv-app/PuppyOS"]
    commands += [f"write {src} {dest}" for src, dest in files.items()]
    Path("context").write_bytes(b"u:object_r:system_file:s0\0")
    for item in ["/priv-app/PuppyOS", *files.values()]:
        mode = "040755" if item == "/priv-app/PuppyOS" else "0100644"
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
    avb("make_vbmeta_image", "--output", "vbmeta.img", "--algorithm", "SHA256_RSA4096",
        "--key", key, "--include_descriptors_from_image", "base.img",
        "--include_descriptors_from_image", "product.img")
    digest = avb("calculate_vbmeta_digest", "--image", "vbmeta.img")
    meta = Path("vbmeta.img").read_bytes()
    total = len(meta) + 6848 - 5120
    require(len(meta) <= MIB, "vbmeta is too large")
    params = [f"androidboot.vbmeta.{k}={v}" for k, v in (
        ("size", total), ("hash_alg", "sha256"), ("digest", digest))]
    Path("params").write_text('major_version: 2\n' + ''.join(f'param: "{p}"\n' for p in params))
    return meta


def resize_metadata(data):
    require(data[:12] == struct.pack("<IHHI", 0x414c5030, 10, 0, 128), "Unsupported liblp header")
    header = bytearray(data[:128])
    n, = struct.unpack_from("<I", header, 44)
    tables = bytearray(data[128:128 + n])
    require(struct.unpack_from("<III", header, 92) == (260, 5, 24), "Unexpected extent table")
    for index, (name, (start, count)) in enumerate(PARTITIONS.items()):
        require(tables[52 * index:52 * index + 36].split(b"\0")[0] == name.encode(), "Unexpected partition")
        require(struct.unpack_from("<QIQI", tables, 260 + index * 24) == (count, 0, start, 0),
                "Unsupported partition layout")
    vendor = PARTITIONS["product"][0] + PRODUCT_SIZE // SECTOR
    require((vendor + PARTITIONS["vendor"][1]) * SECTOR <= 1895825408, "Out of space in super")
    struct.pack_into("<Q", tables, 260 + 3 * 24, PRODUCT_SIZE // SECTOR)
    struct.pack_into("<Q", tables, 260 + 4 * 24 + 12, vendor)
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
                shutil.copyfileobj(part, disk, 4 * MIB)
    if not IMAGE.exists():
        shutil.copytree(BASE, IMAGE, ignore=shutil.ignore_patterns("system.img", ".verified"))
    Path("disk.img").replace(IMAGE / "system.img")
    Path("params").replace(IMAGE / "VerifiedBootParams.textproto")


def main():
    apk = ROOT / "app/build/outputs/apk/puppy/app-puppy.apk"
    require(apk.is_file(), "Run ./gradlew assemblePuppy first")
    require(subprocess.run([ROOT / "os/is-running.sh"]).returncode == 1,
            "Close the PuppyOS System emulator before rebuilding")
    google_base = sdk_google_play_base()
    prepare(google_base)
    with tempfile.TemporaryDirectory(dir=WORK) as stage:
        os.chdir(stage)
        try:
            boot_animation()
            if google_base is not None:
                print("Building PuppyOS System with Google Play (GMS + YouTube) from", google_base, flush=True)
                build_google_play(google_base, apk)
            else:
                unpack()
                install(apk)
                assemble(sign())
        finally:
            os.chdir(ROOT)
    print("Built", IMAGE / "system.img")


if __name__ == "__main__":
    main()
