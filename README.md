# kemis-backup

A backup mod for small servers and singleplayer.

## Overview

**Warnings:**

- No stable release; no backward compatibility.
- Rapidly built with AI; not thoroughly tested.
- Human-tested primary functionality: `26.4.1` only.
- No guarantees of mod compatibility, fitness, or safety.
- Assumes `SHA-256` never collides.

**Design:**

- Whitelist permissions based on online-mode UUIDs.
- Compressed, content-addressed file objects shared across snapshots.
- Minimal features and a simple model to keep maintenance and migration costs low.

## Usage

| Command | Purpose |
|---|---|
| `/backup list` | List backups |
| `/backup start [comment]` | Create a backup |
| `/backup restore [backup]` | Restore the latest or a specified backup |
| `/backup delete <backup>` | Delete a specific backup |
| `/backup whitelist list` | List whitelisted players |
| `/backup whitelist add <player/uuid>` | Whitelist a player or UUID |
| `/backup whitelist remove <player/uuid>` | Remove a player or UUID from the whitelist |

**Configuration:** Configure the mod in `config/kemis-backup.json5`.

**Server deployment:**

- Use a supervisor such as `systemd` to restart the server after a restore shuts it down.
- Add players to the whitelist manually on first use.

## Credits

- (Mod) **Textile Backup:** Primary design reference
- (Mod) **Mochi Backup:** Upstream project
- (Contrib) **LeafSpeak:** Icon design and Mochi Backup development
- (Contrib) **kemiamu:** Mod development
- (Tool) **deepseek-v4.1-flash-1214:** Development

---

_License: MIT_

_Made with 🍡🥥 by LeafSpeak & kemiamu._
