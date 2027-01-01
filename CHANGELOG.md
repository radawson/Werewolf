# Changelog

## Unreleased

- Send the Werewolf resource pack with `replace(false)` so other plugins' packs stay on the client. Send it once per player session, track load status by this pack's UUID, and ignore status events for other packs.
