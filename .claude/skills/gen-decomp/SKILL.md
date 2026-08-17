---
name: gen-decomp
description: >
  Generates (or regenerates) the `game_decomp/` directory of Minecraft decompiled sources using Fabric Loom's `genSources` task and Vineflower. Use this skill whenever the user wants to decompile Minecraft sources, regenerate game_decomp/, look up Mojang's official class or method names, or set up a Minecraft modding workspace with human-readable decompiled code. Trigger even if the user just says "run genSources", "decompile the game", or "set up game_decomp".
---

# gen-decomp

Generates the `game_decomp/` directory containing human-readable Minecraft decompiled sources. Run from the repo root.

Minecraft 26.1 onwards ships unobfuscated, so these are **Mojang's own names** — not a Yarn or intermediary mapping over them. There is nothing to translate: what you read is what you compile against.

## Steps

### 1. Run `genSources`

```sh
JAVA_HOME=/usr/lib/jvm/java-25-openjdk ./gradlew :fabric:genSources
```

This invokes Vineflower to decompile the full game. **Takes a few minutes on first run.** Subsequent runs are faster due to caching.

### 2. Locate the decompiled JARs

```sh
ROOT=$(pwd)
MCVER=$(grep '^minecraft_version=' gradle.properties | cut -d= -f2)
COMMON_SRC=$(find .gradle/loom-cache/minecraftMaven/net/minecraft -name "minecraft-common-*-$MCVER-sources.jar" | head -1)
CLIENT_SRC=$(find .gradle/loom-cache/minecraftMaven/net/minecraft -name "minecraft-clientOnly-*-$MCVER-sources.jar" | head -1)
```

The `find` commands handle the project-specific content hash in the JAR filenames automatically. Matching on `$MCVER` matters: the cache keeps the jars of every version the workspace has built, so an unqualified `head -1` can hand you an old game. Loom's cache lives under the **root** project's `.gradle/`, even though the task belongs to `:fabric`.

### 3. Extract sources into `game_decomp/`

```sh
mkdir -p game_decomp/common game_decomp/client
(cd game_decomp/common && jar xf "$ROOT/$COMMON_SRC")
(cd game_decomp/client && jar xf "$ROOT/$CLIENT_SRC")
```

## Output

| Directory | Contents |
|---|---|
| `game_decomp/common/` | Server-side and shared classes |
| `game_decomp/client/` | Client-only classes |

All classes use **Mojang's official names** (e.g. `DedicatedServer`, `PlayerList`, `ClientConfigurationPacketListenerImpl`).

## Full script (copy-paste)

```sh
JAVA_HOME=/usr/lib/jvm/java-25-openjdk ./gradlew :fabric:genSources

ROOT=$(pwd)
MCVER=$(grep '^minecraft_version=' gradle.properties | cut -d= -f2)
COMMON_SRC=$(find .gradle/loom-cache/minecraftMaven/net/minecraft -name "minecraft-common-*-$MCVER-sources.jar" | head -1)
CLIENT_SRC=$(find .gradle/loom-cache/minecraftMaven/net/minecraft -name "minecraft-clientOnly-*-$MCVER-sources.jar" | head -1)

rm -rf game_decomp
mkdir -p game_decomp/common game_decomp/client
(cd game_decomp/common && jar xf "$ROOT/$COMMON_SRC")
(cd game_decomp/client && jar xf "$ROOT/$CLIENT_SRC")
```

`rm -rf` first: the directory is version-specific, and leftovers from an older Minecraft are worse than no sources at all.

## Troubleshooting

- **`JAVA_HOME` not found**: Adjust the path to match your Java 25 installation (e.g. `/usr/lib/jvm/java-25-openjdk-amd64` on some Debian systems). Minecraft 26.1 onwards requires Java 25.
- **`COMMON_SRC` or `CLIENT_SRC` is empty**: `genSources` may have failed — check Gradle output for errors before running the extract step.
- **Regenerating**: Simply re-run the full script. Existing `game_decomp/` contents are removed first.
