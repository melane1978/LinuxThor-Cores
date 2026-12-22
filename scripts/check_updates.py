#!/usr/bin/env python3
"""
Compares upstream Libretro Buildbot arm64-v8a Last-Modified timestamps against the
thor_cores.json asset from the latest GitHub Release of this repository.

Writes GitHub Actions outputs (needs_release, updated_summary) to $GITHUB_OUTPUT
and writes release notes markdown to release-notes.md.
"""
import email.utils
import json
import os
import sys
import urllib.error
import urllib.request
from datetime import datetime, timezone

BUILDBOT_BASE = "https://buildbot.libretro.com/nightly/android/latest/arm64-v8a/"
TOLERANCE_MS = 3_600_000  # 1 hour

CORES = [
    ("GBA", "mGBA", "libmgba_libretro_android.so", "mgba_libretro_android.so.zip"),
    ("SNES", "Snes9x", "libsnes9x_libretro_android.so", "snes9x_libretro_android.so.zip"),
    ("NES", "FCEUmm", "libfceumm_libretro_android.so", "fceumm_libretro_android.so.zip"),
    ("GBC", "Gambatte", "libgambatte_libretro_android.so", "gambatte_libretro_android.so.zip"),
    ("MD", "Genesis Plus GX", "libgenesis_plus_gx_libretro_android.so", "genesis_plus_gx_libretro_android.so.zip"),
    ("N64", "Mupen64Plus-Next", "libmupen64plus_next_gles3_libretro_android.so", "mupen64plus_next_gles3_libretro_android.so.zip"),
    ("Arcade", "MAME 2003-Plus", "libmame2003_plus_libretro_android.so", "mame2003_plus_libretro_android.so.zip"),
    ("Arcade", "FinalBurn Neo", "libfbneo_libretro_android.so", "fbneo_libretro_android.so.zip"),
]


def http_json(url: str, token: str | None = None) -> dict | None:
    req = urllib.request.Request(url, headers={"User-Agent": "LinuxThor-Cores-CI"})
    if token:
        req.add_header("Authorization", f"Bearer {token}")
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as err:
        if err.code == 404:
            return None
        raise


def fetch_latest_manifest(repo: str, token: str | None) -> tuple[str | None, dict[str, dict]]:
    release = http_json(f"https://api.github.com/repos/{repo}/releases/latest", token)
    if not release:
        return None, {}
    tag = release.get("tag_name")
    for asset in release.get("assets", []):
        if asset.get("name") == "thor_cores.json":
            url = asset.get("browser_download_url")
            if url:
                data = http_json(url, token)
                if data and isinstance(data.get("cores"), list):
                    return tag, {c["coreSo"]: c for c in data["cores"] if "coreSo" in c}
    return tag, {}


def fetch_buildbot_epoch_ms(zip_name: str) -> tuple[int | None, str | None]:
    req = urllib.request.Request(
        BUILDBOT_BASE + zip_name,
        method="HEAD",
        headers={"User-Agent": "LinuxThor-Cores-CI"},
    )
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            last_mod = resp.headers.get("Last-Modified")
            if not last_mod:
                return None, None
            dt = email.utils.parsedate_to_datetime(last_mod).astimezone(timezone.utc)
            return int(dt.timestamp() * 1000), dt.strftime("%Y-%m-%d")
    except Exception as exc:
        print(f"Warning: HEAD failed for {zip_name}: {exc}", file=sys.stderr)
        return None, None


def main() -> None:
    repo = os.environ.get("GITHUB_REPOSITORY", "melane1978/LinuxThor-Cores")
    token = os.environ.get("GITHUB_TOKEN")
    force = os.environ.get("FORCE_RELEASE", "false").lower() == "true"

    latest_tag, prev_by_so = fetch_latest_manifest(repo, token)
    print(f"Latest release tag: {latest_tag or 'none'} ({len(prev_by_so)} cores in manifest)")

    updated_lines: list[str] = []
    all_lines: list[str] = []
    needs_release = force or (latest_tag is None) or (len(prev_by_so) < len(CORES))

    for platform, display, core_so, zip_name in CORES:
        remote_ms, remote_date = fetch_buildbot_epoch_ms(zip_name)
        prev = prev_by_so.get(core_so)
        prev_ms = int(prev.get("bundledEpochMs", 0)) if prev else 0
        prev_date = prev.get("bundledDate", "none") if prev else "none"

        is_newer = remote_ms is not None and remote_ms > (prev_ms + TOLERANCE_MS)
        if is_newer:
            needs_release = True
            updated_lines.append(f"- **{display}** ({platform}): `{prev_date}` -> `{remote_date}`")
        all_lines.append(f"- **{display}** ({platform}): `{remote_date or prev_date}`")

    print(f"Needs release: {needs_release} ({len(updated_lines)} updated core(s))")

    today = datetime.now(timezone.utc).strftime("%Y-%m-%d")
    notes = [f"## LinuxThor Cores ({today})", ""]
    if updated_lines:
        notes.append("### Updated Cores")
        notes.extend(updated_lines)
        notes.append("")
    elif latest_tag is None:
        notes.append("Initial automated release of all 8 bundled `arm64-v8a` Thor Engine Libretro cores.")
        notes.append("")
    else:
        notes.append("Manual refresh build of all 8 `arm64-v8a` Thor Engine Libretro cores.")
        notes.append("")

    notes.append("### Included Cores (`arm64-v8a`)")
    notes.extend(all_lines)
    notes.append("")
    notes.append("Install or update directly inside **LinuxThor -> Settings -> Emulators -> Thor Engine Cores**.")

    with open("release-notes.md", "w", encoding="utf-8") as handle:
        handle.write("\n".join(notes) + "\n")

    gh_output = os.environ.get("GITHUB_OUTPUT")
    if gh_output:
        with open(gh_output, "a", encoding="utf-8") as out:
            out.write(f"needs_release={'true' if needs_release else 'false'}\n")
            out.write(f"updated_count={len(updated_lines)}\n")


if __name__ == "__main__":
    main()
