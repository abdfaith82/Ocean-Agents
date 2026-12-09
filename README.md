# Ocean Agents

Merged app: Claude Agents Team Muse (agents team, scheduled runs, VPN) +
Underwater browser (GeckoView 141, per-tab isolation, Tor, WireGuard, Mysterium).

- Package: `com.abd.oceanagents`
- Application ID: `com.abd.oceanagents`
- Version: 1.0 (versionCode 1)
- Min SDK 29, compile SDK 35, target SDK 34, arm64-v8a only
- Build: GitHub Actions (`.github/workflows/build.yml`) — `gradle assembleDebug`

Scaffold (v1.0): Underwater v1.9 base, package renamed, gradle merged
(Kotlin 2.1.20, GeckoView 141, WorkManager, Credential Manager).
Feature port from Claude Agents Team Muse v32 follows.
