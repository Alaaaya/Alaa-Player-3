# Alaa Player 3

Alaa Player 3 is based on [StreamVault](https://github.com/Davidona/StreamVault-IPTV) by David Nashash (Davidona). Support the original author: https://ko-fi.com/davidona

## License and source

StreamVault is released under a Source-Available Non-Commercial license (see `LICENSE`, not MIT). This fork keeps that license and the original attribution. Rules that apply to this fork:

- Non-commercial use only. Do not sell or monetise it.
- If you distribute a build, you must also make the corresponding source code public. A private repository is for personal testing only.
- Keep the license text, the author attribution and the Ko-fi links.

## What this fork adds

An "Alaa panel" tile in Add provider. It shows a device code and QR for activation, registers the device with the Alaa panel, and mirrors the playlists assigned by the admin (M3U and Xtream) into normal providers. The device identity derives from ANDROID_ID, so a reinstall with the same signing key keeps the same code. Only the public anon key is embedded, no service key.

## Identity

Application id `com.alaa.player3` (normal debug test builds keep the same application id), name "Alaa Player 3". The in-app updater is disabled for this fork so the upstream StreamVault build is never offered as an update.
