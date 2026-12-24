# Horizon web client build workflow

Source-only CI wrapper for the pinned open-source Horizon web client fork:
https://github.com/nobuildersnotools/horizon-web/tree/fa6cf5bea3e05e04cb47564cb4894162a5980e2a

This repository contains only client source patches and build instructions. No
Minecraft game files, assets, worlds, tokens, private settings, or shader packs
are required or uploaded. The compiled WASM and its generated JavaScript glue
are the only client artifact. The upstream project and its applicable licenses
remain authoritative for the client and derivative changes.

The workflow uses a standard Ubuntu runner, with an optimized non-LTO build,
two compilation jobs, and a dependency cache. It can be started manually in
Actions using **Build Horizon 26.3 web client**, or automatically when the
workflow/patch files change. Client resources must be supplied separately from
a legitimately obtained local Minecraft installation.
