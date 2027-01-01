# Changelog

## Unreleased

- Send the Werewolf resource pack with `replace(false)` so other plugins' packs stay on the client. Send it once per player session, track load status by this pack's UUID, and ignore status events for other packs. `/werewolf reload` resends the pack when the URL or hash changed, and players already online after a plugin enable receive the pack without reconnecting.
