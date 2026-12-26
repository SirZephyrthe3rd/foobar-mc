# foobar-mc

A lightweight client-side **Fabric** mod for **Minecraft 26.2** that lets you control **foobar2000** directly from the game — featuring `/foobar` and `/fb` commands, customizable keybinds, an **event-driven Beefweb HUD (SSE, zero polling)**, **free drag-and-drop HUD positioning**, an **in-game settings screen**, and automatic **English / German** localization.

## Supported Versions

| Minecraft | Loader | Status | File |
| --- | --- | --- | --- |
| `26.2` | Fabric | **Stable** | `foobar-mc-1.2.1.jar` |
| `26.3` | Fabric | **Testing (Beta)** | `foobar-mc-1.2.1+mc26.3-fabric.jar` |
| `26.4.1` | Fabric | **Testing (Beta)** | `foobar-mc-1.2.1+mc26.4.1-fabric.jar` |
| `1.21.1` | NeoForge | **Testing (Beta)** | `foobar-mc-1.2.1+mc1.21.1-neoforge.jar` |

## Features

- **Process & playback control:** Start or exit `foobar2000.exe` directly from Minecraft, resume the last track after a stop, play/pause, skip, seek, adjust volume, mute, show/hide the window, or send custom `/command:` actions.
- **Event-driven Now Playing HUD (no polling):** Subscribes to Beefweb's Server-Sent Events stream (`/api/query/updates`). The thread stays quietly blocked on the socket (~0% CPU while idle), playback time is interpolated locally, and cover art is only fetched on track changes and downscaled to `64×64`.
- **Zero-network CLI mode:** Switch to `cli` mode (or disable the HUD) to run purely via `foobar2000.exe` command-line arguments with no background network thread at all.
- **4 HUD layouts & 5 visual themes:**
  - Modes: `minimal`, `compact`, `card`, `full`
  - Designs: `foobar` (amber), `dark`, `glass`, `vanilla`, `clean` (borderless)
  - Options: scale (`60–160%`), opacity (`20–100%`), max width (`140–360 px`), cover art, progress bar, timestamps, volume badge, pause/stop/F3/screen visibility.
- **Free drag-and-drop positioning:** Drag the live preview directly inside Settings or open the full-screen mover (`/fb hud move`) with alignment grid, magnetic center snap, arrow-key nudging (`±1 px` / `Shift ±10 px`), `R` to reset, `Enter` to save, and `Esc` to cancel.
- **Full command alias:** Every `/foobar` command also works with `/fb`.
- **Automatic localization:** Adapts to the game language (`en_us`, `de_de`, `de_at`, `de_ch`).
- **Lightweight:** ~102 KB JAR, zero bundled third-party dependencies.

## Requirements

- **OS:** Windows (for launching/controlling `foobar2000.exe`)
- **Minecraft:** `26.2` (Java `25`)
- **Fabric Loader:** `>= 0.18.4` (`0.20.1` tested)
- **Fabric API:** for Minecraft `26.2` (`0.161.2+26.2` tested)
- **Optional:** [Mod Menu](https://modrinth.com/mod/modmenu) (adds a config button in the mods list)
- **Optional (for HUD, track info, seek, exact volume):** [foo_beefweb](https://www.foobar2000.org/components/view/foo_beefweb) component for foobar2000

## Installation

1. Install **Fabric Loader** and **Fabric API** for Minecraft **26.2**.
2. Drop `foobar-mc-1.2.1.jar` into `.minecraft/mods/`.
3. *(Optional)* Install **Mod Menu** to open settings from the Mods list.
4. *(Optional)* Install **foo_beefweb** in foobar2000 (see below) to enable the Now Playing HUD, exact volume percentages, and seeking.

## Setting Up Beefweb (for the HUD)

If you only need playback/process commands (`start`, `pause`, `next`, `prev`, `stop`, etc.), you can skip this and set `/fb mode cli`.

1. Download **`foo_beefweb`** from the [foobar2000 components page](https://www.foobar2000.org/components/view/foo_beefweb).
2. In foobar2000, open **File → Preferences → Components → Install…**, select the downloaded `.fb2k-component` file, click **Apply**, and restart foobar2000.
3. Open **File → Preferences → Tools → Beefweb Remote Control**:
   - Check **Enable**.
   - Default port is **`8880`** (matches the mod default `http://127.0.0.1:8880`).
   - Keep **Allow remote access** unchecked unless you specifically need LAN access.
   - If you enable authentication, configure the username and password in `/fb settings → Connection` or via `/fb beefweb auth <user> <password>`.
4. Back in Minecraft, run `/fb beefweb test` (or use the **Connection** tab in `/fb settings`) to verify the connection.

## Opening Settings

You can open the settings screen in any of three ways:
1. **Mod Menu** → `foobar-mc` → Config button
2. **Command:** `/fb settings` (or `/foobar settings`, `gui`, `menu`)
3. **Keybind:** *Options → Controls → Key Binds → foobar2000 → Open Settings*

All keybinds are unbound by default so they never conflict with existing controls.

## Commands

Every command works with both **`/foobar`** and **`/fb`**.

| Command | Description |
| --- | --- |
| `/fb` | Launch or cleanly exit `foobar2000.exe` |
| `/fb start` / `/fb play` | Launch foobar2000 (if closed) and resume playback |
| `/fb pause` / `/fb toggle` / `/fb stop` | Pause / play-pause / stop playback |
| `/fb next` / `/fb prev` / `/fb rand` | Next / previous / random track |
| `/fb hud [on\|off\|status\|move]` | Toggle HUD, print live diagnostics, or open full-screen drag mover |
| `/fb hud mode <minimal\|compact\|card\|full>` | Switch HUD layout mode |
| `/fb hud design <foobar\|dark\|glass\|vanilla\|clean>` | Switch HUD visual design |
| `/fb hud pos <top-left\|top-center\|top-right\|bottom-left\|bottom-right\|custom>` | Switch HUD anchor position |
| `/fb hud cover <on\|off>` | Toggle album cover art in HUD |
| `/fb settings` / `/fb gui` / `/fb menu` | Open the in-game settings screen |
| `/fb show` / `/fb hide` | Show or hide the foobar2000 window |
| `/fb launch` / `/fb exit` / `/fb kill` | Explicitly launch, exit, or force-kill the process |
| `/fb status` / `/fb now` | Show process status (plus track, time, and volume via Beefweb) |
| `/fb vol up\|down\|mute\|<0-100>` | Adjust volume (exact `%` requires Beefweb) |
| `/fb seek <s\|m:s\|+s\|-s>` | Seek playback position (requires Beefweb) |
| `/fb path [path]` | Show or set the path to `foobar2000.exe` |
| `/fb mode <auto\|beefweb\|cli>` | Switch backend mode (default: `auto`) |
| `/fb beefweb on\|off\|test\|url\|auth` | Configure or test the Beefweb connection |
| `/fb feedback <actionbar\|chat\|both\|off>` | Choose where command feedback appears |
| `/fb cmd <menu command>` | Execute any foobar2000 `/command:` action |
| `/fb reload` | Reload `config/foobar-mc.json` |
| `/fb help` | Show command overview in chat |

## Configuration

Settings are stored in `.minecraft/config/foobar-mc.json` and can be edited either in-game (`/fb settings`) or manually (run `/fb reload` afterwards).

## Transparency & Security Notes

- **Local process execution:** This mod invokes the user-configured local `foobar2000.exe` executable via Java's `ProcessBuilder` solely to launch and send foobar2000 CLI playback commands.
- **Network access:** In `auto` or `beefweb` mode (with the HUD enabled), the mod connects **only** to the configured Beefweb URL (default: `http://127.0.0.1:8880`). It does not contact any external servers, collect telemetry, or download executables/code. Setting `/fb mode cli` disables all network access completely.

## Building from Source

Requires **JDK 25**.

```bash
./gradlew build
```

The compiled JAR will be written to `build/libs/foobar-mc-1.2.1.jar`.

## License

This project is licensed under the [MIT License](LICENSE).
