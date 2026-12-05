# Zoro's mic - voice changer for other apps (root + LSPosed)

Requirements: rooted phone with Magisk + Zygisk, and LSPosed (Zygisk version).

1. Push to GitHub, download the APK from the Actions run, install it.
2. LSPosed > Modules > enable "Zoro's mic". In its scope tick Discord / your game / any app that uses the mic.
   Do NOT tick "System Framework".
3. Force-stop the ticked apps (and reboot once if it doesn't show as active).
4. Open Zoro's mic: the status line should say "LSPosed module: active".
5. Tap "Start floating overlay", open your game, tap the MIC bubble to change gain, mute or voice preset live.

Limit: only apps that record through Java AudioRecord are hooked (most WebRTC-based apps). Apps that use
native AAudio/OpenSL (some games, engines using Oboe) need a native Zygisk hook instead.
