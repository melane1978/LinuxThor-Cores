# LinuxThor Cores (`com.linuxthor.cores`)

Automated companion core-pack APK for **LinuxThor** on the AYN Thor.

## How it works
- Packages all 8 `arm64-v8a` Libretro cores (`mGBA`, `Snes9x`, `FCEUmm`, `Gambatte`, `Genesis Plus GX`, `Mupen64Plus-Next`, `MAME 2003-Plus`, `FinalBurn Neo`) together with the LibretroDroid Thor Engine player.
- No launcher icon (runs seamlessly when launched by LinuxThor).
- GitHub Actions checks Libretro Buildbot every 6 hours (and on manual workflow run) and automatically builds, signs, and publishes a new GitHub Release as soon as any core has an upstream update.
- Inside **LinuxThor → Settings → Emulators → Thor Engine Cores**, tap **Update Core Pack** to install the latest release directly on your Thor.

## Required GitHub Repository Secrets
Configure these 4 secrets in **Settings → Secrets and variables → Actions**:
- `CORES_KEYSTORE_BASE64` — Base64-encoded JKS signing keystore (`base64 -w 0 linuxthor-cores.jks`)
- `CORES_KEYSTORE_PASSWORD` — Keystore password
- `CORES_KEY_ALIAS` — Key alias (e.g. `linuxthor_cores`)
- `CORES_KEY_PASSWORD` — Key password
