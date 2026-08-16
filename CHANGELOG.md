# Changelog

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
