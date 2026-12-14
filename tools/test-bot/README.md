# Test bot

A scripted fake player for the throwaway test servers, so features that need
someone online can be checked without a person logging in.

- `bot.js` joins as `TestBot`, prints one JSON line per thing it sees (chat,
  titles, health), and reads commands from `/ctl/cmd` (`chat <text>`, `quit`).
- `smoke.sh` is a first end-to-end check: join, `/debug state`, forced accident,
  event log.

## Safety
- Dependencies are pinned in `package-lock.json` (Mineflayer 4.39.0) and
  installed with `npm ci --ignore-scripts`. Do not update them casually: review
  first, and skip releases younger than seven days.
- The bot runs in a container on a Docker network with no internet
  (`--internal`), shared only with the 1.21.4 test server.
- That test server runs with `ONLINE_MODE=FALSE` so the bot needs no Minecraft
  account. It must only listen on localhost. Never do this on a real server.

Mineflayer 4.39.0 supports Minecraft up to 26.1, so the bot is used on the
1.21.4 test server only.
