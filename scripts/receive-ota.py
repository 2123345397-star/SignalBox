"""Forced SSH command on the OTA host. stdin is a JSON header followed by the APK."""

import fcntl
import hashlib
import json
import os
import re
import sys
import tempfile
from pathlib import Path


def receive():
    root = Path("/opt/SignalBox")
    stream = sys.stdin.buffer
    line = stream.readline(1024)
    if not line.endswith(b"\n"):
        raise ValueError("Missing release header")
    version, code, size, digest = json.loads(line)
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version) or len(version) > 50:
        raise ValueError("Invalid version name")
    if type(code) is not int or code <= 0 or type(size) is not int or not 0 < size <= 256 * 1024**2:
        raise ValueError("Invalid version code or APK size")
    if not re.fullmatch(r"[0-9a-f]{64}", digest):
        raise ValueError("Invalid SHA-256")

    manifest = root / "version.json"
    apk = root / f"SignalBox-v{version}.apk"
    with (Path.home() / ".publish.lock").open("a") as lock, tempfile.TemporaryDirectory(dir=root) as staging:
        fcntl.flock(lock, fcntl.LOCK_EX)
        previous = json.loads(manifest.read_text(encoding="utf-8-sig"))
        if code < previous["versionCode"] or (code == previous["versionCode"] and
                (version != previous["versionName"] or digest != previous["sha256"])):
            raise ValueError("Refusing to replace an existing or newer release")
        candidate = Path(staging) / "release.apk"
        checksum = hashlib.sha256()
        remaining = size
        with candidate.open("wb") as output:
            while remaining:
                chunk = stream.read(min(remaining, 1024**2))
                if not chunk:
                    raise ValueError("Incomplete APK")
                output.write(chunk)
                checksum.update(chunk)
                remaining -= len(chunk)
        if stream.read(1) or checksum.hexdigest() != digest:
            raise ValueError("APK checksum or size mismatch")
        if apk.exists():
            with apk.open("rb") as existing:
                if hashlib.sha256(existing.read()).hexdigest() != digest:
                    raise ValueError("Versioned APK already exists with different contents")
        else:
            candidate.chmod(0o644)
            candidate.replace(apk)
        data = dict(versionCode=code, versionName=version,
                    apkUrl=f"http://47.114.104.30/signalbox/{apk.name}", sha256=digest,
                    fileSizeBytes=size, minAndroidSdk=26, changelog=f"信标箱 {version} 版本更新")
        pending = Path(staging) / "version.json"
        pending.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
        pending.chmod(0o644)
        pending.replace(manifest)


if __name__ == "__main__":
    receive()
