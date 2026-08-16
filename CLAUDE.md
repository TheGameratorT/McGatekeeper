# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

# McGatekeeper

Ed25519 public-key authentication for offline-mode Minecraft 1.21.11 servers. Players are held in Minecraft's **configuration phase** (before entering the play state) and only released once they produce a valid cryptographic signature over a server-issued nonce. Unrecognized keys wait for an admin `/gate allow` before being admitted.

Two server implementations — **Fabric** and **Paper** — speak one protocol, with one Fabric client mod. Shared logic lives in a platform-independent `:core` module, in the WorldEdit style.

## Architecture

Gradle multi-project. The root project builds nothing itself.

```
core/               – plain Java: no Minecraft, no Fabric, no Bukkit
  core/auth/        – Ed25519Util, KeyStore, ServerIdentity, PendingAuthManager, AuthService
  core/command/     – GateAdmin: the behaviour behind /gate allow|reset|list
  core/config/      – GateConfig: JSON config file loader/saver
  core/platform/    – GateSession, GatePlatform, GateMessage: what core needs from a host
  core/protocol/    – GateProtocol: cookie keys, byte layout, encode/decode for both ends
  GateCore.java     – logger, KEY_STORE, load(dataDir)

fabric/
  src/main/         – Fabric dedicated-server side
    command/        – GateCommand: Brigadier tree over GateAdmin (OP level 3)
    mixin/          – server mixins (see Mixins section below)
    network/        – GateConfigurationTask: the configuration-phase hold
    platform/       – FabricGateSession, FabricGatePlatform
    Mcgatekeeper.java – ModInitializer: wires everything together
  src/client/       – client-side code (split source set)
    auth/           – ClientKeyStore (per-server Ed25519 keypairs), ClientAuthState,
                      ClientHandshake (verify the challenge, sign the answer)
    mixin/client/   – client mixins (cookie handshake, connection screen overlay)
    McgatekeeperClient.java – ClientModInitializer

paper/              – Paper plugin (server only; uses the same Fabric client mod)
  McGatekeeperPlugin.java  – JavaPlugin: wires everything together
  GateConnectionListener   – login validation, the configuration-phase hold, join cleanup
  PaperGateSession         – one held connection; a CompletableFuture is the gate
  PaperGatePlatform        – GatePlatform over Bukkit
  PaperGateCommand         – Paper Brigadier tree over GateAdmin (mcgatekeeper.admin)
```

Both platform jars embed `:core` (`jar { from project(':core').sourceSets.main.output }`), so
each artifact is self-contained. `:core` compiles against Gson, SLF4J and JetBrains
annotations as `compileOnly` — every host provides them at runtime.

### The platform boundary

`GateSession` is one connection held at the gate: it knows its UUID and username, can send
the two server-to-client payloads, can be disconnected, and can be released into the world.
`GatePlatform` supplies the two server-wide queries core needs (is this UUID in play, kick
any in-play duplicate). `AuthService` and `PendingAuthManager` drive everything else, so the
state machine below is literally the same code on both platforms.

**A session resolves exactly once.** Both implementations guard `release` and `disconnect`
with an `AtomicBoolean`, because vanilla's disconnect is not idempotent: the first call leaves
the channel open long enough for its own `submitAndJoin(connection::handleDisconnection)` to
no-op, and a second call — after netty has closed the channel — performs the real
disconnection handling, leaving `ServerNetworkIo`'s unguarded call to warn
`handleDisconnection() called twice`. A refused connection reaches disconnect twice easily: a
client with no mod answers `null` to both the hello and the response cookie, since they go out
in the same flush. `AuthService` drops the pending entry on the first refusal so the second
answer is ignored rather than reported as a malformed response.

Sessions are used as map keys and must keep identity semantics — no `equals`/`hashCode`
overrides, one instance per connection.

### Authentication flow (Fabric)

Authentication happens entirely during Minecraft's **configuration phase** — the player never enters the play state until auth succeeds.

**Why not probe for the mod earlier, during login?** It was tried and it breaks the connection. Vanilla negotiates compression in `ServerLoginNetworkHandler#tickVerify`, enabling its own inbound decompression once `LoginCompressionS2CPacket` flushes. A cookie request sent before that point is answered by the client while it is still uncompressed, and the reply lands on a decoder that has already flipped — `DecoderException: Badly compressed packet`, reliably so on a local connection. The login phase also hands over to configuration in the same window, so a reply can arrive at the wrong handler. Everything the gate needs is available one phase later at no extra round trip, so nothing is sent during login.

1. Player enters configuration phase → `ServerConfigurationConnectionEvents.CONFIGURE` fires → `GateConfigurationTask` is added to the handler's task queue.
2. `GateConfigurationTask.sendPacket` fires → `AuthService.sendChallenge` requests the `mcgatekeeper:hello` cookie, then `PendingAuthManager.register` stores a nonce + handler, then it stores the `mcgatekeeper:challenge` cookie (nonce + timeout + server public key + server signature over the nonce) and requests `mcgatekeeper:response`. All three go out together, so the whole exchange costs one round trip. A client without the mod answers `null` to `hello`; an outdated one answers a different protocol version; either way `AuthService.handleClientVersion` refuses it with a message naming the version to install.
3. Client receives the challenge cookie → verifies the server signature (relay-attack protection) → looks up or generates an Ed25519 keypair keyed by the server's public key → signs the message → stashes the answer, which goes out when the `mcgatekeeper:response` request arrives.
4. `ServerCommonNetworkHandlerMixin` hands the cookie to `AuthService.handleResponse`, which verifies the signature against `KeyStore` entries for that player UUID.
   - **Success**: `PendingAuthManager.markInTransition(uuid)` is called first (see below), then `disconnectOthers` kicks any sibling pending or awaiting-admin sessions, then `disconnectDuplicateLogins` kicks any in-play duplicate, and finally `PendingAuthManager.complete` calls `completeTask(GateConfigurationTask.KEY)`, releasing the player into the play state.
   - **Unknown key**: `PendingAuthManager.tryAwaitAdmin` attempts to claim the awaiting-admin slot for this UUID. If another session for the same UUID is already in `pending`, already in `inTransition`, or already awaiting admin, the new connection is rejected immediately — the `mcgatekeeper:awaiting_admin` cookie is only sent when no sibling exists. Admin runs `/gate allow <player> <label>` to register the key and call `complete`.
5. `PendingAuthManager.tick()` (every server tick via `ServerTickEvents.END_SERVER_TICK`): players whose challenge has expired (`authTimeoutSeconds`) are disconnected.
6. If the player disconnects during configuration, `ServerConfigurationConnectionEvents.DISCONNECT` cleans up `PendingAuthManager`.

### Authentication flow (Paper)

Same state machine, different hold point.

1. `PlayerConnectionValidateLoginEvent` fires during the **login** phase. If a player with
   that UUID is already in play or in transition, the newcomer is refused right there —
   see "Duplicate logins" below. Nothing else happens during login; see the Fabric section
   for why no cookie is sent this early.
2. `AsyncPlayerConnectionConfigureEvent` fires on Paper's configuration pool once registry
   sync is done. **The player stays in the configuration phase for exactly as long as this
   handler takes to return**, so `GateConnectionListener.onConfigure` calls
   `AuthService.sendChallenge` and then parks on `PaperGateSession.awaitDecision`. That is
   Paper's equivalent of `GateConfigurationTask`.
3. `PaperGateSession` retrieves `mcgatekeeper:hello`, stores the `mcgatekeeper:challenge`
   cookie and retrieves `mcgatekeeper:response`; the futures' answers go to
   `AuthService.handleClientVersion` and `AuthService.handleResponse` — the same code the
   Fabric mixin calls.
4. Whatever resolves the session — a verified signature, `/gate allow`, `PendingAuthManager.tick`
   — completes the `CompletableFuture`, the parked handler returns, and Paper moves the
   player on. Returning from that handler is what lets a player in, so every failure path
   must kick or the gate fails open. `onConfigure` therefore wraps its whole body in a
   `catch (Throwable)` that disconnects: Paper calls `finishCurrentTask` unconditionally once
   the event returns and Bukkit swallows listener exceptions, so anything escaping would put
   an unauthenticated player into the world.

**Threading.** Cookie traffic goes out on the main thread, matching the rest of Paper's
connection API; `PaperGateSession.runOnMain` hops there when called from the parked
configuration thread or from a future's callback.

**Duplicate logins.** Vanilla kicks an in-play player as soon as a second connection claims
their UUID, at login, before the newcomer has proved anything. Fabric suppresses that with
`ServerLoginNetworkHandlerMixin` and arbitrates after the handshake, so an authenticated
newcomer takes over. Paper has no hook to suppress it, so `onValidateLogin` refuses the
newcomer *earlier* than the kick would happen: the established session always wins. Both
close the same denial-of-service hole; only the tie-break differs, and the difference is
documented in README.md.

**Paper logs every configuration-phase kick twice. This is upstream, not ours — do not
re-investigate.** A refused connection produces two
`Name (uuid) lost connection: <reason>` lines from
`ServerConfigurationPacketListenerImpl#onDisconnect`. Established by elimination on Paper
1.21.11:

- One `AsyncPlayerConnectionConfigureEvent`, one refusal, one `connection.disconnect()`
  (`PaperGateSession` resolves once, guarded by `decided`), and one
  `PlayerConnectionCloseEvent` — which fires *inside* `Connection#handleDisconnection` right
  after `onDisconnect`, so that method ran once while `onDisconnect` ran twice.
- Reproduced with every variable of ours removed: a listener whose whole body is
  `event.getConnection().disconnect(Component.text("test"))` — no cookies, no parked thread,
  no main-thread hop — still logs twice, the second line reading `Disconnected`, which is
  `multiplayer.disconnect.generic`, the fallback used when the connection carries no
  disconnection details.
- Not reproducible through the login phase: the whitelist check kicks there and logs once, in
  `ServerLoginPacketListenerImpl`'s `Name (address)` format. Only the configuration listener's
  `Name (uuid)` format doubles up.

Cosmetic: the player is kicked once, sees the right message once, and no cleanup runs twice.
Note that Paper comments out vanilla's `handleDisconnection() called twice` warning as a
"useless message", which is why the same class of bug is loud on Fabric and silent here.

### In-transition state

`PendingAuthManager.inTransition` maps UUIDs that have been authenticated but have not yet appeared in the player list to the session carrying out the handoff. It closes a race between authentication and play-state entry, and it is shared by both platforms:

- `markInTransition(uuid)` is called **before** `complete(session)` removes the entry from `pending` and releases the session — on the authenticated path in `AuthService.handleResponse` and equally on the admin path in `GateAdmin.allow`, which is the same handoff.
- Between `pending.remove` and the platform's join callback, `GatePlatform.isPlayerInPlay` returns false for the transitioning UUID. Without `inTransition`, a concurrent sibling connection arriving in this window would see no conflicting `pending` entry and no in-play player, and `tryAwaitAdmin` would incorrectly park it on the awaiting-admin screen — even though the authorised user is about to occupy that UUID slot.
- `tryAwaitAdmin` calls `isInTransition(uuid)` and rejects the sibling outright if the UUID is transitioning.
- `clearInTransition(uuid)` is called on join — `ServerPlayConnectionEvents.JOIN` on Fabric, `PlayerJoinEvent` on Paper — once the player is safely in the player list and the normal in-play check takes over. Paper additionally consults `isInTransition` at login validation.
- **A mark must never outlive its handoff.** Join is the only thing that clears one, so a player who drops between release and play-state entry would otherwise leave a mark with nothing left to remove it — and a stale mark blocks the awaiting-admin screen for that UUID on both platforms, while on Paper `onValidateLogin` refuses every later login for the account until a restart. The mark therefore holds the `GateSession`, and both `isInTransition` (on read) and `tick()` drop one whose connection has closed. It deliberately is **not** a timer: releasing a player only starts the rest of the configuration phase — `ServerConfigurationNetworkHandler.endConfiguration` still has to sync registries, ship any resource pack, and wait for the client's `ReadyC2SPacket` — so the gap before join can legitimately run to minutes on a pack-heavy server, and any timer short enough to be useful would expire live marks.

### Why configuration phase instead of packet interception

The configuration phase is a natural hold point: Minecraft doesn't advance the player to the play state until all configuration tasks call `completeTask` (Fabric) or until the configure event returns (Paper). No custom packet interception is needed.

### Wire protocol

`GateProtocol` (in `:core`) is the *single* authority on the four cookie keys and their byte
layouts, and it is used by all three sides — the Fabric server mod, the Paper plugin, and the
client mod, which all embed `:core`. There is no second encoding to keep in sync.

| Cookie key | Phase | Direction | Payload |
|---|---|---|---|
| `mcgatekeeper:hello` | configuration | request S2C → reply C2S | 4 bytes: protocol version (`null` ⇒ no mod; mismatch ⇒ outdated) |
| `mcgatekeeper:challenge` | configuration | store S2C | 132 bytes: nonce(32) ‖ timeout(4) ‖ serverPubKey(32) ‖ serverSig(64) |
| `mcgatekeeper:response` | configuration | request S2C → reply C2S | 96 bytes: clientPubKey(32) ‖ clientSig(64) |
| `mcgatekeeper:awaiting_admin` | configuration | store S2C | 4 bytes: timeout seconds |

**Why cookies rather than plugin messaging channels.** Cookies carry arbitrary bytes in the
login and configuration phases, need no channel registration and no announcement handshake,
are reachable through supported API on both platforms (`storeCookie`/`retrieveCookie` on
Paper, plain vanilla packets on Fabric), and are only ever exchanged with a server that asks —
so joining an unrelated server discloses nothing about this mod. Channels could not deliver
any of that: during configuration the Fabric client only announces its channels in reply to a
server announcement, which Paper never sends, and making Paper send one meant reaching past
the Bukkit API into server internals by reflection.

`PROTOCOL_VERSION` and `MIN_CLIENT_VERSION` live together at the top of `GateProtocol` and are
**bumped together** — the second is the version the refusal messages tell players to install,
so a stale value misdirects them.

### Key storage

- **Server** (`config/mcgatekeeper/players.json` on Fabric, `plugins/McGatekeeper/players.json` on Paper): maps player UUID → list of `{label, username, publicKey}` entries (raw 32-byte Ed25519 keys, Base64-encoded). Managed via `/gate allow|reset|list`. The file format is identical on both platforms, so a server can be migrated by copying the data directory.
- **Client** (OS data directory, outside the instance folder): maps server public key (Base64) → Ed25519 `{privateKey, publicKey, lastKnownAddress}` entries. Keys are generated automatically on first connection to each server; `lastKnownAddress` is updated on every successful authentication from `ServerInfo.address`. The file is stored at `$XDG_DATA_HOME/mcgatekeeper/<hash>/server-keys.json` on Linux (Flatpak-compatible), `~/Library/Application Support/mcgatekeeper/<hash>/server-keys.json` on macOS, and `%APPDATA%/mcgatekeeper/<hash>/server-keys.json` on Windows, where `<hash>` is the first 16 hex digits of SHA-256 of the absolute game directory path. This prevents key leakage when sharing or exporting an instance.
- **Server identity** (`server.key`, in the same directory): persisted Ed25519 keypair (JSON). Generated once. The public key identifies the server; the private key signs challenges so the client can detect relay attacks. If it cannot be read or written, Fabric aborts server startup and Paper calls `Bukkit.shutdown()` — never fail open.

### Configuration

`config.json` is created on first run with defaults:

```json
{
  "authTimeoutSeconds": 30,
  "replaceOfflineModeWarning": true
}
```

`replaceOfflineModeWarning`: when `true`, the four vanilla offline-mode WARN lines are suppressed and replaced with a single `[mcgatekeeper] INFO: Protected by McGatekeeper!` message. **Fabric only** — Paper prints its warning before plugins load, so the plugin ignores this option and just logs the INFO line on enable.

## Translations

Language files live in `fabric/src/main/resources/assets/mcgatekeeper/lang/`. The Paper plugin
ships none: it sends translatable components (with English fallbacks, see `GateMessage`) and
the client mod supplies the translations. Most are hand-written. The exception is `en_ud.json` (upside-down English), which is **generated** from `en_us.json` — do not edit it directly.

After adding or changing strings in `en_us.json`, regenerate it from the repo root:

```sh
python3 tools/generate_en_ud.py
```

Note that `tools/generate_en_ud.py` resolves the lang directory relative to the repo root.

The script (`tools/generate_en_ud.py`) applies Minecraft's character-flip algorithm (reversing each string and mapping each character to its upside-down Unicode equivalent) and writes `en_ud.json` in place. It prints a self-check against three known Minecraft `en_ud` values before writing.

### Adding or updating Pirate (en_pt), Shakespearean (enws), and Anglish (enp)

These are hand-written. Use the add-lang skill for the full workflow (vanilla lang file lookup, Anglish vocabulary reference).

## Build

Requires Java 21. The system default may be Java 17; always pass `JAVA_HOME` explicitly:

```sh
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew build          # everything
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :fabric:build  # Fabric mod only
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :paper:build   # Paper plugin only
```

Output jars:

| Artifact | Path |
|---|---|
| Fabric mod (client + server) | `fabric/build/libs/gatekeeper-<version>.jar` |
| Paper plugin | `paper/build/libs/gatekeeper-paper-<version>.jar` |

For Fabric, the remapped production jar is the one without the `-dev` or `-sources` suffix.

`:fabric:runServer` and `:fabric:runClient` start a dev instance in `fabric/run/`.

## Exploring Minecraft sources for mixin development

The `game_decomp/` directory contains Yarn-named Minecraft sources decompiled by Fabric Loom. Browse them directly with the Read tool when writing or debugging mixins:

```
game_decomp/
  common/    – server+shared classes  (net/minecraft/server/…, etc.)
  client/    – client-only classes    (net/minecraft/client/…, etc.)
```

All class and method names use Yarn's human-readable names (e.g. `MinecraftDedicatedServer`, `PlayerManager`, `ClientConfigurationNetworkHandler`).

### Generating game_decomp

If the directory is missing, generate it using the gen-decomp skill.

### Intermediary names

Fabric API source jars use intermediary names (`class_XXXX` / `method_XXXXX`) instead of Yarn. These appear when reading Fabric API sources extracted from the Gradle cache. Loom handles the translation at compile time; you rarely need to reference intermediary names directly, but `~/.gradle/caches/fabric-loom/1.21.11/intermediary-v2.tiny` maps them if needed.

## Mixins

Mixins are Fabric-only. They live under `com.thegameratort.mcgatekeeper.mixin` (server) or `com.thegameratort.mcgatekeeper.mixin.client` (client) in the `fabric/` module, and are registered in `mcgatekeeper.mixins.json` / `mcgatekeeper.client.mixins.json`.

| Mixin | Target | Purpose |
|---|---|---|
| `MinecraftDedicatedServerMixin` | `MinecraftDedicatedServer` | Redirects the first `isOnlineMode()` call in `setupServer`. When the server is offline and `replaceOfflineModeWarning` is enabled, logs one INFO line and returns `true`, skipping the four vanilla WARN lines. |
| `ServerConfigurationNetworkHandlerAccessor` | `ServerConfigurationNetworkHandler` | `@Accessor` to read the `profile` field (a `GameProfile`) from the configuration handler. Used by `GateConfigurationTask`. |
| `ServerLoginNetworkHandlerMixin` | `ServerLoginNetworkHandler` | `@Redirect` suppressing `disconnectDuplicateLogins` during `tickVerify`. Vanilla calls it before auth completes; `AuthService` handles the kick once the auth outcome is known. Paper has no equivalent hook and refuses the duplicate at login instead — see "Authentication flow (Paper)". |
| `ServerCommonNetworkHandlerMixin` | `ServerCommonNetworkHandler` | `@Inject` on `onCookieResponse` receiving `mcgatekeeper:hello` and `mcgatekeeper:response` during configuration. Targets the common class because that is where the handler is declared, with an `instanceof ServerConfigurationNetworkHandler` guard inside. Cancels on the network thread, then hands the judging to `server.execute` — see "Judging a cookie belongs on the server thread" below. |
| `ConnectScreenMixin` *(client)* | `ConnectScreen` | `@ModifyArg` on the `render` method: replaces the connection status text with a countdown when `ClientAuthState.isAwaitingAdmin()` is true. |
| `ClientCommonNetworkHandlerMixin` *(client)* | `ClientCommonNetworkHandler` | The whole client half of the handshake: `onStoreCookie` answers the challenge (via `ClientHandshake`) and the awaiting-admin notice, `onCookieRequest` returns this mod's protocol version and the stashed answer. Both bail out unless the handler is the configuration one — this class is also the play-phase handler's parent — and only the first challenge on a connection is answered. |
| `ClientCommonNetworkHandlerAccessor` *(client)* | `ClientCommonNetworkHandler` | `@Accessor` to read the `serverInfo` field (a `ServerInfo`). Used to record `ServerInfo.address` as `lastKnownAddress` after each successful authentication. `getCurrentServerEntry()` on `MinecraftClient` cannot be used here because it delegates to the play-phase handler, which is null during the configuration phase. |

**Every cookie injection must cancel.** Vanilla's server handlers disconnect on *any* cookie
response (`ServerCommonNetworkHandler#onCookieResponse`, `ServerLoginNetworkHandler#onCookieResponse`),
and the client's handlers would otherwise file our cookies into the map it carries across
transfers. All three injections match on the key, `ci.cancel()`, then do their own work — a
missed cancel shows up as an `Unexpected query response` kick.

**Judging a cookie belongs on the server thread.** Cookie responses are handled on the network
thread, so `ServerCommonNetworkHandlerMixin` cancels there — that part has to be synchronous —
and then defers the actual judging with `server.execute`. What follows reaches for state
vanilla only touches on the server thread: `PlayerManager`, when an authenticated newcomer
kicks a duplicate, and the configuration task queue when the gate opens. Vanilla guards its own
configuration packets the same way — see the `NetworkThreadUtils.forceMainThread` calls in
`ServerConfigurationNetworkHandler#onReady` and `#onSelectKnownPacks`. Disconnecting from the
network thread additionally closes the channel inline, which is one of the two ways to
provoke the `handleDisconnection() called twice` warning described above.

**The client answers at most one challenge per connection.** Answering costs an Ed25519
keypair generation and a `server-keys.json` write for any server public key not seen before,
and the server's signature proves only that the sender holds the key it claims — which any
attacker can arrange. Without the limit, a hostile server could grow a player's key store, and
churn their disk, by sending challenges in a loop. `ClientAuthState.clear()` resets it when the
connection ends or the player reaches play, so a legitimate re-configuration is still answered.

### `@Shadow @Final` on records

When shadowing fields of a record (which has a canonical constructor that assigns all finals), do **not** give the shadow field an initializer — use bare `@Shadow @Final`:

```java
@Shadow @Final private PacketListener listener;
```

Adding `= null` causes Mixin to inject a null-assignment into the canonical constructor, which corrupts the field.
