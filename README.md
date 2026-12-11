# Morphe Watch Later Triage Add-on

Standalone Morphe add-on patch bundle containing **Watch Later triage** for YouTube.

Built on Morphe's official `AddOnManager` / `AddOnApi` / `morphe_addon_prefs.xml` contract so you can keep the official **Morphe Patches** source enabled in **Morphe Manager** and receive upstream YouTube updates automatically.

## Install in Morphe Manager

1. Open **Morphe Manager → Settings → Sources → `+` → Remote**.
2. Add:
   ```
   https://github.com/facundopignanelli/morphe-watch-later/releases/download/latest/patches-bundle.json
   ```
   *(Or paste `https://github.com/facundopignanelli/morphe-watch-later`, or import `patches-watch-later.mpp` locally.)*
3. **Keep the official Morphe Patches source turned ON.**
4. Patch **YouTube** as usual (make sure **Watch Later triage** is checked if using Expert mode).
5. In the patched YouTube app, tap the new **Watch Later** icon next to Search (or open **Settings → Morphe → General → Watch Later Triage**) to connect your Switchyard server (`https://chaozz.ar`) and `sy_tok_...` token.
