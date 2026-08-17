# Changelog

## 1.1+26.1

A port of 1.1 to Minecraft 26.1 and 26.2 — **one jar covers 26.1, 26.1.1, 26.1.2 and 26.2**,
on both platforms. No behaviour changes and no protocol change: this is still protocol
version 2, so nothing about approving players or migrating a server directory differs from
1.1 on 1.21.11.

### Changed

- **Minecraft 26.1 dropped obfuscation**, so the mod is now built against Mojang's own names
  with no Yarn mappings and no remapping step. The jar `build` produces is the finished mod —
  there is no longer a `-dev` jar beside it.
- **Java 25 is required to build and to run**, up from Java 21, following Minecraft.
- The Paper plugin builds against Paper's new release artifacts
  (`26.1.2.build.<n>-stable` instead of `1.21.11-R0.1-SNAPSHOT`) and declares `api-version` in
  the new scheme. Its source is unchanged: every connection API the gate relies on survived.
- The client's key-management screen switches screens through `setScreenAndShow`, the one
  spelling 26.1 and 26.2 share, which is what lets a single jar serve both.

## 1.1

### Added

- **Paper server support.** A plugin that speaks the same protocol as the Fabric server mod,
  so the same Fabric client mod authenticates against either one. `/gate allow|reset|list`
  behave identically, behind the `mcgatekeeper.admin` permission instead of Fabric's operator
  level 3.
- **Migration between platforms.** `server.key` and `players.json` have the same format on
  both, so copying `config/mcgatekeeper/` to `plugins/McGatekeeper/` (or back) keeps the
  server's identity and every approved key — nobody has to be re-approved.

### Changed

- **The handshake moved from plugin messaging channels to vanilla cookies, and the protocol
  version is now 2. This is a breaking change: servers and clients must both be updated to
  1.1.** A 1.0 client connecting to a 1.1 server is refused with a message naming the version
  to install.
- The client no longer announces a plugin channel on every server it joins, so servers that
  do not use McGatekeeper are told nothing about it.

### Fixed

- A player who authenticated but dropped before reaching the world could leave their UUID
  marked as in transition indefinitely, which blocked admin approval for that account until
  the server restarted. The mark is now dropped as soon as the connection closes.

## 1.0

Initial release: Ed25519 public-key authentication for offline-mode Fabric servers, with
players held in Minecraft's configuration phase until their signature checks out.

- `/gate allow|reset|list` for approving players and managing per-device keys.
- Client-side key management screen, reachable through Mod Menu.
- Per-server key pairs, stored outside the Minecraft instance directory so they are never
  shared along with an exported modpack.
- Relay-attack protection: the server signs its own challenge and the client verifies it
  before answering.
- Translated into 19 locales.
