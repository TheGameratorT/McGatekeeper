# McGatekeeper

<img src="icon-512.jpg" alt="McGatekeeper icon" width="128" align="right" />

A Minecraft authentication system that replaces username/password login with **cryptographic key authentication**. Instead of a shared password, every player holds a unique digital key that the server recognises. No password can be guessed or stolen — only players with the right key can connect.

Designed for offline-mode servers where the operator personally knows every player.

Runs on **Fabric** and on **Paper**. Both server implementations speak the same protocol, so the same Fabric client mod works with either — and a player's keys carry over if you migrate a server between them.

---

## Gallery

See [gallery/GALLERY.md](gallery/GALLERY.md) for screenshots.

---

## How it works (simple version)

Think of it like a physical lock and key:

- When you connect to a McGatekeeper server for the first time, the mod **generates a unique key pair** for that server and stores it on your computer. You never see or type this key — it happens automatically.
- Every time you connect after that, your game quietly **proves to the server that it holds the right key**, without ever sending the key itself over the network.
- The server checks your key against its approved list. If your key is on the list, you're let in. If not, the connection is held until an admin approves it.

No passwords. No shared secrets. Nothing to forget or leak.

---

## Requirements

**Server** — either one:

- [Fabric](https://fabricmc.net/) with [Fabric API](https://modrinth.com/mod/fabric-api), or
- [Paper](https://papermc.io/)

**Client** — always Fabric:

- [Fabric](https://fabricmc.net/) with [Fabric API](https://modrinth.com/mod/fabric-api) and the McGatekeeper mod

Every client must have the mod, whichever server platform you run. Client and server speak a
versioned protocol and must be updated together — a client on an older version is turned away
with a message telling the player which version to install.

---

## Installation

### Server (Fabric)

1. Install [Fabric](https://fabricmc.net/use/server/) and [Fabric API](https://modrinth.com/mod/fabric-api) on your server.
2. Drop `gatekeeper-<version>.jar` into the server's `mods/` folder.
3. Set `online-mode=false` in `server.properties`. McGatekeeper replaces Mojang's online-mode authentication with its own.
4. Start the server. A `config/mcgatekeeper/` directory is created automatically with default settings.

### Server (Paper)

1. Drop `gatekeeper-paper-<version>.jar` into the server's `plugins/` folder.
2. Set `online-mode=false` in `server.properties`. McGatekeeper replaces Mojang's online-mode authentication with its own.
3. Start the server. A `plugins/McGatekeeper/` directory is created automatically with default settings.

Run the Paper build for the same Minecraft version as the client mod — that is what your players have to be running to connect at all. Holding a player in the configuration phase needs Paper's connection API; Spigot and CraftBukkit have no equivalent and are not supported. Folia is not supported either.

> **Important:** With `online-mode=false` and no McGatekeeper, anyone who knows a player's username can impersonate them. McGatekeeper eliminates that risk — but it means **you must approve every new player** before they can join.

### Client

1. Install [Fabric](https://fabricmc.net/use/installer/) and [Fabric API](https://modrinth.com/mod/fabric-api) on your Minecraft instance.
2. Drop `gatekeeper-<version>.jar` into your `mods/` folder.
3. That's it. Keys are generated and managed automatically.

The client mod is the same regardless of which server platform you connect to.

You can view and manage your stored keys from the Mods screen (via Mod Menu) → McGatekeeper → Manage Keys. Each entry shows the server address the key was last used with, alongside short fingerprints for the server and client keys. You can delete individual keys or export/import the full set.

---

## Connecting for the first time

The first time a player connects to a McGatekeeper server:

1. The game generates a unique key pair for that server behind the scenes.
2. The connection screen shows a message saying the server is waiting for admin approval.
3. An operator runs:

```
/gate allow <username> <label>
```

Where `<label>` is a short name you choose for the key (e.g. `home-pc`, `laptop`). Once approved, the player is let in immediately and their key is remembered for all future connections.

---

## Admin commands

The commands are identical on both platforms.

- **Fabric:** operator level 3 (`ops.json` entry with `"level": 3` or higher).
- **Paper:** the `mcgatekeeper.admin` permission, granted to operators by default.

### `/gate allow <player> <label>`

Approves a player who is currently waiting for admission and registers their key under the given label. The player is released into the game immediately.

Tab-complete suggests the names of players currently awaiting approval.

### `/gate reset <player>`

Removes **all** registered keys for a player. Their next connection will be held for admin approval again.

### `/gate reset <player> <label>`

Removes only the key with the given label. Useful when a player loses a device (e.g. their laptop's key should be revoked, but their desktop key should remain).

### `/gate list <player>`

Shows all registered keys for a player, along with a short fingerprint for each one so you can identify which device is which.

---

## Configuration

The config file is created automatically at `config/mcgatekeeper/config.json` (Fabric) or
`plugins/McGatekeeper/config.json` (Paper):

```json
{
  "authTimeoutSeconds": 30,
  "replaceOfflineModeWarning": true
}
```

| Option | Default | Description |
|---|---|---|
| `authTimeoutSeconds` | `30` | How long (in seconds) a connecting player has to complete authentication before being disconnected. Increase this if players have very slow connections. |
| `replaceOfflineModeWarning` | `true` | Suppresses Minecraft's four console warnings about running in offline mode and replaces them with a single info line confirming McGatekeeper is active. **Fabric only** — Paper prints its offline-mode warning before plugins load, so the plugin cannot suppress it and ignores this option. |

---

## Files created

On the server, everything lives in one directory: `config/mcgatekeeper/` on Fabric,
`plugins/McGatekeeper/` on Paper. The file names and formats are identical, so you can copy
the directory across when moving between platforms.

| File | What it stores |
|---|---|
| `config.json` | Server configuration (see above) |
| `server.key` | The server's own key pair, generated once. **Back this up.** If lost, all client keys become invalid and every player must be re-approved. |
| `players.json` | Approved player keys, indexed by UUID |
| *(client)* see below | Per-server key pairs and last known server address, stored on each player's computer |

Client keys are stored **outside** the Minecraft instance directory so they are never accidentally shared when exporting or copying a modpack. The location depends on your operating system:

| OS | Path |
|---|---|
| Linux / Steam Deck / Flatpak | `$XDG_DATA_HOME/mcgatekeeper/<hash>/server-keys.json` (defaults to `~/.local/share/…`) |
| macOS | `~/Library/Application Support/mcgatekeeper/<hash>/server-keys.json` |
| Windows | `%APPDATA%\mcgatekeeper\<hash>\server-keys.json` |

`<hash>` is a short identifier derived from the path of your Minecraft instance. If you run multiple instances they each get their own subdirectory and therefore their own independent set of keys.

---

## Frequently asked questions

**Can a player connect without the mod?**
No. The server asks every connection which version of the mod it speaks at the same moment it issues the challenge, and anything that cannot answer is disconnected with a message telling it which version to install. A player running an outdated mod is told to update instead.

**Does the mod announce itself to other servers I play on?**
No. The handshake rides on Minecraft's own cookie mechanism, and the client only ever replies to a server that asks for a McGatekeeper cookie. Servers that do not use McGatekeeper learn nothing about it.

**What if a player gets a new computer?**
Their new device generates a new key. On first connection it will be held for admin approval, just like the first time. You can approve the new key with `/gate allow` — their old keys (from other devices) remain valid.

**Can I revoke a specific device?**
Yes. Use `/gate list <player>` to see the labels and fingerprints of each registered key, then `/gate reset <player> <label>` to remove just that one.

**Which server platforms are supported?**
Fabric and Paper. Both hold the player in Minecraft's configuration phase, which is
what makes the whole design work; Spigot and CraftBukkit expose no way to do that. Forge and
NeoForge are not supported.

**Can I move a server from Fabric to Paper, or back?**
Yes. Copy `server.key` and `players.json` into the other platform's data directory. Because
the server keeps its identity, players' existing keys keep working and nobody has to be
re-approved.

**Does this work with proxies (BungeeCord / Velocity)?**
Only on the backend servers where McGatekeeper is installed. Proxy-level setups vary — test carefully.

**Is my key the same on every server?**
No. A separate key pair is generated for each server you connect to. This prevents one server from impersonating another.

---

## Technical details and security model

This section is for operators who want to understand the security properties in depth.

### Cryptographic algorithm

McGatekeeper uses **Ed25519**, an elliptic-curve digital signature algorithm. It produces 64-byte signatures over arbitrary messages using a 32-byte private key. Ed25519 is:

- Fast (signing and verification take microseconds)
- Compact (small keys and signatures)
- Widely considered secure against all known classical attacks
- Not vulnerable to weak random number generation during signing (unlike ECDSA)

### What is actually proved when a player joins

The server issues a **nonce** (a random 32-byte challenge, used only once) together with a signature over that nonce made with the server's own private key. The client:

1. Verifies the server's signature — confirming it is talking to the expected server and not a relay/proxy that is forwarding its packets.
2. Signs a message derived from the server's public key and the nonce using its own private key.
3. Sends its public key and signature back.

The server checks that the submitted public key matches an approved entry for the player's UUID, and that the signature over the message is valid. If both checks pass, the player is admitted.

### Relay attack protection

The server signs the nonce with its own private key and sends the signature to the client. The client verifies this signature before responding. A relay or man-in-the-middle that forwards challenges from a different server would have a different server public key, causing client-side verification to fail. The client will refuse to sign.

### Session management

Authentication occurs entirely during Minecraft's **configuration phase**, before the player enters the world. Minecraft holds the connection at this phase until the mod explicitly releases it. This means:

- No player can enter the world without completing authentication.
- If the player disconnects during authentication, the pending state is cleaned up immediately.
- If authentication takes longer than `authTimeoutSeconds`, the connection is closed.
- If a second connection from the same account arrives while one is already authenticated or transitioning to the play state, the new connection is rejected.

Vanilla Minecraft kicks an in-play player the moment a second connection claims their UUID,
and it does so at login — before anyone has proved anything. On an offline-mode server that
would let anyone who knows a username boot that player at will, so both implementations
close it, by different means:

- **Fabric** suppresses the login-time kick and decides once the handshake resolves. A
  connection that authenticates takes over the account and kicks the old session; one that
  fails is refused and the old session is untouched. This is the intended behaviour: it is
  what vanilla does in online mode, and for the same reason — a duplicate login is nearly
  always the player themselves reconnecting after a crash, and McGatekeeper's signature check
  re-establishes the proof of identity that makes handing them the slot safe.
- **Paper** cannot do this today, so it refuses the newcomer at login instead, before the kick
  can happen. The established session always wins.

  The limitation is in Paper's connection API rather than in this plugin. Authenticating
  before the kick would mean running the handshake during the login phase, and Paper's
  `PlayerLoginConnection` is read-only for cookies — there is no way to send the challenge.
  The login event is also synchronous on the main server thread, so a plugin cannot wait
  there for a reply without deadlocking the thread that would deliver it. Paper would need
  to let a plugin defer the duplicate kick, as the Fabric mod does with a mixin.

  In practice this means that after a hard network drop, you may have to wait out the
  server's connection timeout (about 30 seconds) before reconnecting, rather than taking
  over immediately. The kick message on Paper says so, since nothing at that point can tell
  your own stale session apart from someone else's connection.

### Key storage

Private keys are stored in plaintext and are **not** encrypted at rest. Operating system file permissions are your only protection. Ensure:

- The server's `config/mcgatekeeper/server.key` is readable only by the server process user.
- Players' `server-keys.json` (in the OS data directory described above) is on a machine they control and not synced to untrusted locations.

### What McGatekeeper does NOT protect against

- **Compromised client machine.** If an attacker has access to a player's computer and can read their `server-keys.json`, they can impersonate that player. Revoke the key with `/gate reset <player> <label>` if a device is compromised.
- **Compromised server files.** The server stores approved public keys in `players.json`. If an attacker can modify this file, they can add their own key. This is a server file-system security concern, not a protocol concern.
- **Denial of service.** McGatekeeper does not rate-limit connection attempts. A flood of connections will consume server resources during the authentication phase. The `authTimeoutSeconds` timeout limits how long each unauthenticated connection can hold a slot.

---

## License

[LGPL-3.0](LICENSE)

---

## Disclaimer

This software is provided "as is", without warranty of any kind, express or implied. The authors make no guarantees about the security, correctness, or fitness for purpose of this mod. You are solely responsible for the security of your server and the safety of any data on it. The authors are not liable for any loss, breach, or damage arising from the use or misuse of this software.

McGatekeeper is a best-effort authentication layer. It substantially raises the bar for unauthorised access on offline-mode servers, but no software can guarantee absolute security. Conduct your own risk assessment before deploying it in any context where a security breach would have serious consequences.
