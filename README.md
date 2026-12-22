# LinuxThor Cores (`com.linuxthor.cores`)

Automated companion core-pack APK for **LinuxThor** on the AYN Thor.

## How it works
- Packages all 8 `arm64-v8a` Libretro cores (`mGBA`, `Snes9x`, `FCEUmm`, `Gambatte`, `Genesis Plus GX`, `Mupen64Plus-Next`, `MAME 2003-Plus`, `FinalBurn Neo`) together with the LibretroDroid Thor Engine player.
- No launcher icon (runs seamlessly when launched by LinuxThor).
- GitHub Actions checks Libretro Buildbot every 6 hours and automatically builds, signs, and publishes a new GitHub Release as soon as any core has an upstream update.
- Inside **LinuxThor → Settings → Emulators → Thor Engine Cores**, tap **Check Core Pack** to install or update directly on your Thor.
