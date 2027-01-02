# Tag Manager

Tag Manager provides selectable player tags through placeholders.
[LuckPerms](https://luckperms.net/) stores grants and the selected ID in
the player's global `kaituotags.current` metadata. Tag text uses
[MiniMessage](https://docs.advntr.dev/minimessage/format.html), and players can
choose their obtained tags through Minecraft's native dialog UI or a chest menu.

Choose one jar per server. The version immediately after Fabric or Paper is
the Minecraft target. The final version is the Tag Manager release.

| Gradle module | Distribution | Java | Role |
| --- | --- | --- | --- |
| `fabric-26.1.2` | `TagManager-Fabric-26.1.2-<version>.jar` | 25 | Native dialogs |
| `fabric-26.2` | `TagManager-Fabric-26.2-<version>.jar` | 25 | Native dialogs |
| `paper-1.21.4` | `TagManager-Paper-1.21.4-<version>.jar` | 21+ | Chest menu for Paper 1.21.4 and later |
| `paper-1.21.10` | `TagManager-Paper-1.21.10-<version>.jar` | 21 | Native dialogs |
| `paper-26.2` | `TagManager-Paper-26.2-<version>.jar` | 25 | Native dialogs |
| `velocity` | `TagManager-Velocity-<version>.jar` | 25 | Network commands, data and backend updates |

LuckPerms is required on every platform that runs Tag Manager.
All Fabric and Paper builds support standalone and network mode.

## Placeholders

Fabric includes [Text Placeholder API](https://modrinth.com/mod/placeholder-api).
Install [PlaceholderAPI](https://modrinth.com/plugin/placeholderapi) on each
Paper server that needs placeholders. The expansion is
built in. No separate expansion download is needed.

| Value | Fabric | Paper (all builds) |
| --- | --- | --- |
| Selected ID | `%tagmanager:id%` | `%tagmanager_id%` |
| MiniMessage with hover description | `%tagmanager:minimessage%` | `%tagmanager_minimessage%` |
| Legacy prefix | `%tagmanager:legacy_prefix%` | `%tagmanager_legacy_prefix%` |
| Legacy description | `%tagmanager:legacy_description%` | `%tagmanager_legacy_description%` |

Fabric returns a native component for MiniMessage. On Paper the chat plugin must
parse MiniMessage after placeholder expansion to display the formatting and
hover text. The two legacy fields are independent strings. Named colors use
codes such as `&a`, and RGB colors use `&#12ABCD`. To get `&{#12ABCD}`, add
`"legacyBracedHex": true` to the backend's `config.json` and restart it.

Missing selections and missing descriptions produce empty strings. Placeholder
requests only use loaded data and never load offline players from storage.
To check the ID in Paper, run `/papi parse me %tagmanager_id%` after selecting a tag.

### Upgrading from prefix-based releases

Switch chat and display configurations from the LuckPerms prefix to the
appropriate placeholder. Players with old assignments must select a tag once
to store its ID. Existing LuckPerms prefixes are left untouched, even on
unassign. Review old prefixes separately if another plugin still displays them.
Update Velocity and its backends together in network mode.

## Installation

### Standalone Fabric or Paper

Install the matching Tag Manager artifact and LuckPerms on the server. Fabric
also needs its declared Fabric API and permissions dependencies. Adventure and
Placeholder API are bundled in the Fabric artifact. On first
startup, Tag Manager creates `config.json` and `tags.json` in its platform data
directory. Leave `network` set to `false` (the default).

In standalone mode, the backend registers `/tags`, owns its local `tags.json`,
and opens dialogs directly.

### Paper 1.21.10 native dialogs

Use `TagManager-Paper-1.21.10-<version>.jar` for native tag selection on
Paper 1.21.10 with Java 21. When switching from the chest menu build,
replace the old jar and keep the existing `plugins/TagManager` directory.

### Paper 1.21.4 chest menu

Install `TagManager-Paper-1.21.4-<version>.jar` and LuckPerms on Paper 1.21.4
or later. Install only one Tag Manager Paper build per server. All Paper builds use
the same `plugins/TagManager/config.json` and `tags.json` files.

`/tags` opens a six-row chest. Each tag is a `minecraft:name_tag` with its
formatted prefix as the item name and its description in the lore. Click a
tag to assign it, or use **Clear your tag** to unassign it. Five rows display
up to 45 tags per page; the bottom row contains page controls and **Close**.
`/tags listall` uses the same chest layout for browsing every registered tag.

The chest items stay in the menu and cannot be taken or moved. Closing the
menu without selecting a tag leaves the current assignment unchanged.

### Velocity network

Install the Velocity artifact and LuckPerms on Velocity. Install the matching
Fabric or Paper artifact on every backend that should display tag UIs, then
set that backend's `config.json` to:

```json
{
  "network": true
}
```

Restart the backend after changing the setting. In this mode, Velocity owns
`/tags` and its `tags.json`; backends do not register the command or store tag
data. Velocity forwards dialog requests on the `tag-manager:dialog` plugin
message channel to the player's current backend, which renders the dialog with
its native API, or a chest menu on the Paper 1.21.4 build. Chest selections return to
Velocity on `tag-manager:selection`, where the normal assignment commands check
ownership and permissions. Use the updated Velocity artifact with the Paper 1.21.4 build
so these selection messages can be handled.

Velocity sends the current ID and display text over `tag-manager:current`
when a player connects or changes backend, after a successful save, and when
the catalog changes. Backends cache the selection until it changes or the
player leaves. Only use network mode behind a trusted Velocity proxy with
direct client connections to backends blocked.

After saving a grant, revoke, assignment or removal, Tag Manager requests a
LuckPerms update for that player. For cross-server updates, configure shared
LuckPerms storage and messaging on the proxy and backends. With messaging
disabled, changes still save but Tag Manager cannot broadcast them. Velocity
logs a warning at startup if the LuckPerms messaging service is unavailable.
Updates for a player are queued in order within each Tag Manager instance.

## Tag configuration

`tags.json` maps an ID to its display prefix and optional description:

```json
{
  "vip": {
    "prefix": "<gold>[VIP]</gold>",
    "description": "A premium tag"
  },
  "builder": {
    "prefix": "<blue>[Builder]</blue>",
    "description": "For creative builders"
  }
}
```

Tag IDs are command words (no spaces). Prefixes and descriptions are parsed as
MiniMessage, so escape untrusted text before writing it to the file. Use
`/tags reload` after a manual edit.

The MiniMessage placeholder serializes a tag with a description as
`<hover:show_text:'description'>prefix</hover>`, with the description escaped
and the prefix's formatting enclosed by the hover tag.

Legacy section-sign codes such as `§a`, `§l`, and `§r` are automatically converted
to named MiniMessage tags when tags are loaded or created on every platform
(for example, `§cRed` becomes `<red>Red</red>`). Both
`§#RRGGBB` and `§x§R§R§G§G§B§B` hex colors are supported. Converted prefixes and
descriptions are written in MiniMessage format the next time tags are saved.

## Commands

| Command | Purpose | Permission |
| --- | --- | --- |
| `/tags` | Open the tag selector (dialog or legacy chest) | — |
| `/tags help` | Show available commands | — |
| `/tags list` | List the caller's obtained tags | Player only |
| `/tags listall` | Show every registered tag | `kaituotags.command.listall` |
| `/tags reload` | Reload `tags.json` | `kaituotags.command.reload` |
| `/tags create <id> <format> [description]` | Create a tag | `kaituotags.command.create` |
| `/tags delete <id>` | Delete a tag | `kaituotags.command.delete` |
| `/tags grant <player> <id>` | Grant a tag | `kaituotags.command.grant` |
| `/tags revoke <player> [id]` | Revoke one or all tags | `kaituotags.command.revoke` |
| `/tags assign <id> [player]` | Assign a tag | `kaituotags.command.assign` when specifying a player |
| `/tags unassign [player]` | Clear the selected ID | `kaituotags.command.unassign` when specifying a player |

Starting with 2.3.0, `grant` creates a global `kaituotags.tag.<id>` node
without a server restriction. The selector, suggestions and assignment checks
use the player's active LuckPerms permissions and inheritance contexts.
For offline players, LuckPerms uses the server's static contexts. Direct grants
from older releases with only `server=global` remain usable unless an active
rule overrides them.

`revoke` removes direct grants and clears the selected ID if the player loses
their last effective grant for it. Explicit denials are preserved.
`delete` requires `kaituotags.command.delete` and clears matching ID selections
in LuckPerms storage, including those for offline players. Tags with identical
display text remain independent. Reloading changed formatting updates the
display without requiring players to select the tag again.

Players can equip owned tags and clear their current tag without
command permissions by omitting the player name. Server operators (or
Velocity users with `kaituotags.admin`) may assign any registered tag.

For example:

```mcfunction
/tags create vip "<gold>[VIP]</gold>" "A premium tag"
/tags grant Alex vip
/tags assign vip
```

## Building from source

Use Java 25 to run Gradle, with Java 21 also installed for the shared and
Paper 1.21.x tests, and run:

```sh
./gradlew :build
```

The root tasks provide a unified entry point:

| Task | Purpose |
| --- | --- |
| `:build` | Build and check every module, then collect the installable jars |
| `:jar` | Package all six builds and collect their installable jars |
| `:clean` | Remove the root and every module's build outputs |

The six installable jars are collected into the root `build/libs` directory.
Individual module artifacts remain in their own `build/libs` directories.
`:common` contains the shared command, tag-storage,
MiniMessage, and dialog-request abstractions; the platform modules supply the
native command, threading, and dialog integrations.

To build a single target, run a task such as `./gradlew :fabric-26.1.2:build`
or `./gradlew :paper-1.21.10:build`. Both Fabric modules compile the shared
`fabric/src` sources and tests against their own dependency versions.
The shared module and both Paper 1.21.x builds compile to Java 21 bytecode.
The other platform modules compile to Java 25.

## License

This project is licensed under the [MIT License](LICENSE).
