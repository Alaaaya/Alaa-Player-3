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


## Permanent update identity

All installable variants, including private debug, beta and release builds, use
application id `com.alaa.player3` and the same persistent release certificate.
No variant may use the Android debug key, a newly generated key, or an application
id suffix. Isolated benchmark builds are disabled for this fork. Existing users
must update in place; never instruct them to uninstall to work around a signature
or downgrade error.

The build requires the existing `alaa-player3.jks`, `alaa-player3.pass` and
`alaa-player3-delivery.properties` in the build user's external `.signing`
directory. These files and their backups never belong in Git. Restore them from
the verified secure backup on a replacement build host. Never rotate or regenerate
the key. The expected certificate SHA256 is
`4b895166923cf9a6fbe7612f6306be99bcea11e30c376f7dd8df3237b5894991`.
The build fails if the key is missing or its certificate differs.

`verifyAp3UpdateIdentity`, required by `preBuild`, rejects a versionCode that is
not greater than the last delivered code in the external version state. The
current candidate is code 31, increasing beyond the original private code 30.
Every subsequent delivered update must increase it again. After successful APK
signature, exact package/version and checksum verification, record the delivered
code in the external state and copy that state to the secure backup. Do not
advance the state for a failed build. Back up and verify SHA256 for both the key
and password, restrict directories to 0700 and files to 0600, and keep the actual
backup locations in the private build handoff outside this repository.

## Verification scope

The private build gate covers the panel and adhan suites, all core UI and domain
unit tests, and selected data test classes covering provider setup, streaming protocols,
category policies, staging isolation, cancellation, workflow fences and migrations. The selected data compilation uses
an explicit external Gradle init script, not a global Gradle init directory; it
does not imply the remaining data tests compiled or passed. Device UI, playback,
real panel activation, prayer alarms/audio and in-place installation remain
untested until exercised on an Android device.

## Release 31 category settings

The authenticated active playlist response now consumes the version-one category
visibility extension and optional `category_order` map independently for `live`,
`vod`, and `series`. The expected fields are `category_settings_version`,
`category_provider_generation`, `category_config_revision`,
`hidden_category_ids`, and `category_order`. Settings refresh on the normal panel
poll without changing provider fingerprints or triggering a source re-import.
A source update must finish successfully before its new settings are applied.

Only an explicitly enabled valid `groups` or `manual` order changes the server
sequence. Missing, disabled, unsupported, or malformed ordering restores original
provider order. Prefix matching takes the first Unicode letter/number token after
NFKC normalization and uppercases it without a locale-specific default. `AR` does
not match `ART`; numeric groups such as `4K` are supported. Unranked or newly added
categories retain server order after the explicitly selected groups or IDs.
Visibility is independent of ranking and uses the existing hidden-ID lists.

Preferences are scoped by local provider and media type; every settings update
replaces the whole snapshot so a new provider generation cannot inherit old
visibility or ordering. Panel ordering takes precedence over local category sort,
while local hidden categories and personal virtual categories remain independent.
No channel, movie, or episode item lists are reordered by this feature.

Category IDs are opaque strings on the wire. The existing database stores category
IDs as `Long`, so `007` intentionally does not match stored ID `7`; leading-zero IDs
cannot be represented distinctly without a separate future database migration.

The release variant enables both R8 minification and resource shrinking. Existing
Gson keep rules preserve the new domain policy models alongside the other persisted
models; existing Room, Hilt, Kotlin serialization, and native media consumer rules
remain enabled. A successful build and unit tests are not an on-device playback or
post-shrinking startup verification.


Release 31 also exposes the appearance and prayer-audio controls directly in the
settings sidebar. Theme selection remains persisted by the existing settings
repository and collected at the application theme root. Arabic text retains its
language while the Android configuration, root view and Compose layout stay LTR.
The automated UI journey uses the actual navigation rail and shared production
appearance controls; it is not evidence of a device run unless accompanied by a
successful instrumentation result and its generated screenshot.

Catalog requests use a media-compatible default User-Agent while preserving an
explicit provider override. An exported playlist URL is converted to API setup
only after HTTP 884, only with a validated same-origin get.php URL and unique,
nonempty credentials; redirects and unrelated status codes cannot trigger it.
API setup then follows normal authentication and persistent provider ownership.
Streaming catalog arrays have strict syntax, row/response limits and cancellation
connected to the active HTTP call. Read inactivity, individual request and overall
LIVE-attempt deadlines bound stalls. Failed or empty initial LIVE loading is not
reported as successful empty onboarding. Progress reports staged rows and actual
flushes during downloading, not ready channels. LIVE becomes ready only after a
complete valid response and atomic promotion, before movie and series discovery.
Stopping unfinished loading clears its saved fetching state without undoing an
already committed LIVE catalog.

Panel Xtream sources are not a second catalog implementation. Both the manual
Add provider screen and the panel gateway invoke ValidateAndAddProvider.loginXtream,
which passes the same typed configuration into ProviderRepository.setupProvider,
its ordinary authentication and onboarding sync. The panel only reserves durable
ownership and supplies its provider ID; staged replacement uses the existing
shared edit/commit fence. No panel flag reaches HTTP actions or JSON parsing.
The gateway equivalence regression compares the native repository requests,
including credentials and sync options, allowing only the reserved ID difference.
Read-only server HTTP replay is reported separately from Android runtime proof.

An explicit opt-in real-server check can additionally exercise the production
provider authentication, category mapping, bounded streaming pipeline, staging
and atomic promotion with an in-memory Room database under Robolectric. Its
credential file and sanitized evidence stay outside the repository. This is a
JVM production-code check, not the Android UI, full repository onboarding or
physical-device proof. Stopping native Xtream authentication or synchronization
propagates cancellation through the shared repository instead of converting it
into a saved-provider error.
