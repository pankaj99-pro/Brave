# Attribution & License Compliance (GNU GPLv3)

BraveO is licensed under the **GNU General Public License v3.0 (GPLv3)** (or later).
See [LICENSE](LICENSE) for the full license text.

## Upstream Credits

The media resolution, InnerTube client rotation, PoToken/BotGuard attestation,
cipher/`n`-parameter deobfuscation, and adaptive download architecture under
`io.braveo.media.*` are clean-room reimplementations inspired by and compatible with
the following GPLv3 open-source projects:

1. **Flow (`Flow-Tube/Flow`)**
   - Copyright © 2025–2026 A-EDev
   - License: GNU General Public License v3.0 (GPLv3)
   - Repository: https://github.com/Flow-Tube/Flow
   - Capabilities referenced:
     - Multi-client InnerTube stream resolution & fallback rotation
     - Mutex-serialized BotGuard / PoToken WebView lifecycle (`PoTokenGenerator`, `PoTokenWebView`)
     - Dynamic `player.js` fetching, function name extraction, and isolated cipher/`n`-transform execution (`PlayerJsFetcher`, `FunctionNameExtractor`, `CipherDeobfuscator`, `CipherWebView`)
     - Room + WorkManager adaptive media download & staging pipeline (`VideoDownloadManager`)

2. **Metrolist (`MetrolistGroup/Metrolist`)**
   - License: GNU General Public License v3.0 (GPLv3)
   - Repository: https://github.com/MetrolistGroup/Metrolist
   - Lineage noted in Flow's `PoTokenGenerator`, `PoTokenWebView`, `CipherDeobfuscator`, `CipherWebView`, and `PlayerJsFetcher` components.

3. **ViMusic (`vfsfitvnm/ViMusic`)**
   - License: GNU General Public License v3.0 (GPLv3)
   - Repository: https://github.com/vfsfitvnm/ViMusic
   - Lineage noted in Flow's `innertube/YouTube.kt` InnerTube client definitions.

## Compliance Notes

- All `io.braveo.media.*` source files are released under **GPLv3** and must remain
  isolated from any non-GPLv3 or closed-source modules.
- Any modified or redistributed versions of BraveO must retain this attribution file
  and provide complete corresponding source code under GPLv3.
