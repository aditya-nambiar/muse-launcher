"""Provision the personal debug build from a local key on stdin. Never print the key.
Run from the project root with the exact locally built APK installed.
python3 muse-preview/tools/provision_jev.py -d < /path/to/key
Then opt in under Notifications > Attention filter. Use -e for a test emulator.
"""
import hashlib
from pathlib import Path
import subprocess
import sys
import tempfile

PKG = "de.mm20.launcher2.muse"
APK = Path(__file__).resolve().parents[2] / "app/app/build/outputs/apk/default/debug/app-default-debug.apk"


def main():
    if sys.argv[1:] not in (["-d"], ["-e"]) or sys.stdin.isatty():
        raise SystemExit(__doc__)
    key = sys.stdin.buffer.read(512).strip()
    if not 1 <= len(key) <= 318 or not all(33 <= c <= 126 for c in key):
        raise SystemExit("Expected one API token on standard input.")

    def adb(*args, data=None):
        return subprocess.check_output(["adb", sys.argv[1], *args], input=data, timeout=20)

    path = adb("shell", "pm", "path", PKG).decode().strip().removeprefix("package:")
    if not path.startswith("/data/app/") or not path.endswith("/base.apk"):
        raise SystemExit("Unexpected install path")
    if adb("shell", "sha256sum", path).split()[0].decode() != hashlib.sha256(APK.read_bytes()).hexdigest():
        raise SystemExit("Installed Eclipse differs from the local APK")
    pub = adb("exec-out", "run-as", PKG, "cat", "no_backup/jev.pub")
    with tempfile.TemporaryDirectory() as tmp:
        pem = Path(tmp) / "device.der"
        pem.write_bytes(pub)
        wrapped = subprocess.check_output([
            "openssl","pkeyutl","-encrypt","-pubin","-inkey",str(pem),"-keyform","DER",
            "-pkeyopt","rsa_padding_mode:oaep","-pkeyopt","rsa_oaep_md:sha256",
            "-pkeyopt","rsa_mgf1_md:sha1"], input=key)
    if len(wrapped) != 384:
        raise SystemExit("Unexpected device key size")
    adb("shell","-T",f"run-as {PKG} sh -c 'umask 077; cat > no_backup/jev.new'",data=wrapped)
    if adb("exec-out","run-as",PKG,"cat","no_backup/jev.new") != wrapped:
        raise SystemExit("Failed to verify wrapped token")
    adb("shell","run-as",PKG,"mv","no_backup/jev.new","no_backup/jev.token")
    print("Verified encrypted token on the selected device.")


if __name__ == "__main__":
    main()
