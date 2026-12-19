---
title: Nanny AI chat allowances
description: Server-host guide to AI chat allowances — tiers, prices, guest charges, starter credit, purchased credit and the commands.
---

# Nanny AI chat allowances

Every AI reply from a Nanny costs the server host something: money at a cloud provider, or time on the host's own hardware. This system lets the host decide **how much AI chat each player gets**, in dollars, and keeps track of it.

It is **off by default**. With it off, AI chat works exactly as before and nothing is tracked.

Everything on this page is in `config.yml` under `Nanny` → `Chat` → `AI` → `Usage`.

## Quick start

1. Set `Enabled: true`.
2. Set the two prices to what your AI provider charges per million tokens.
3. Define your tiers: a name, a monthly dollar allowance, and the permission that grants it.
4. Give players the tier permission with your permissions plugin.
5. Run `/nanny reload`.

```yaml
Nanny:
  Chat:
    AI:
      Usage:
        Enabled: true
        Price_In_Per_Million: 0.80
        Price_Out_Per_Million: 4.00
        Tiers:
          supporter:
            Allowance: 5.0
            Permission: accidentprone.nanny.tier.supporter
          patron:
            Allowance: 10.0
            Permission: group.patron
            Membership_Titles: ["Gold Tier"]
        Guest_Daily_Share: 0.2
        Starter_Credit: 1.0
        Max_Message_Length: 300
```

The prices above are placeholders. Use your provider's current price list.

## Prices

| Key | Meaning |
|---|---|
| `Price_In_Per_Million` | Dollars per million tokens **sent to** the model |
| `Price_Out_Per_Million` | Dollars per million tokens the model **answers with** |

The cost of each reply is worked out from the real token counts the model reports. If your endpoint does not report them, the plugin estimates from the length of the text.

As a guide, one reply now sends roughly 500 to 1,000 tokens (a greeting is the smallest; a rules question or a task request the largest) and receives about 150. The size is capped by `Nanny.Chat.AI.Prompt_Budget_Tokens` (default 1200; the old prompt was about 3,600 every time). `/nanny aistats` shows your server's real totals and the average prompt size.

**Running a local model?** Leave both prices at 0 and nothing is ever used up. Or set a price anyway if you want allowances to limit how much players use your hardware.

## Tiers

A tier is a monthly allowance. You decide the names, the amounts and how many there are. This list is the only place tiers are defined.

| Key | Meaning |
|---|---|
| `Allowance` | Dollars of AI chat per calendar month |
| `Permission` | The permission node that gives a player this tier. If left out: `accidentprone.nanny.tier.<name>` |
| `Membership_Titles` | Optional. Patreon / Subscribestar tier titles that also give this tier to players who linked their account (see [Nanny AI Membership](membership.md)) |

- Assign the permission with your permissions plugin, for example `/lp user <name> permission set accidentprone.nanny.tier.supporter`. You can reuse a node you already have, such as a rank group.
- A player holding several tiers gets the one with the **largest allowance**.
- **Server operators do not get a tier automatically.** The permission has to be assigned to them like anyone else.
- Allowances refill on the **1st of each calendar month**. Unused allowance does not carry over.
- The short form `supporter: 5.0` also works; the permission is then `accidentprone.nanny.tier.supporter`.

A tier decides how much AI chat a player gets. Whether a player may use the AI chat tier **at all** is still decided by the [membership settings](membership.md).

## Who pays for a reply

Decided before the model is asked:

1. **The speaker**, if they have a tier with allowance left this month.
2. Otherwise **the Nanny's owner**, as a *guest charge* — limited by `Guest_Daily_Share`.
3. Otherwise the speaker's own starter or purchased credit, if they have any.
4. Otherwise **nobody**: no AI request is made and the Nanny answers with her written lines.

Reactions the Nanny makes on her own (not in answer to a message) are paid by her owner.

A player who has used up their own tier allowance is treated as a guest.

When the owner runs out, they are told once, with the date their allowance refills. The Nanny keeps talking using her written lines.

Only messages the Nanny actually answers cost anything. The [reply gate](nanny.md#reply-gate) decides that in code before the model is asked.

### Guest charges

`Guest_Daily_Share` protects an owner from having their allowance spent by other people talking to their Nanny.

| Value | Meaning |
|---|---|
| `0.2` (default) | Guests can use up to one fifth of the owner's monthly allowance per day |
| `1` | No limit |
| `0` | Guests never use the owner's allowance |

## Balances and the order they are spent in

Each player has three balances:

| Balance | Where it comes from | Resets? |
|---|---|---|
| Monthly allowance | Their tier | Yes, on the 1st |
| Starter credit | `Starter_Credit`, once per account | No |
| Purchased credit | `/nanny credit add` | No |

They are spent in that order, so credit someone paid for is used last.

### Starter credit

`Starter_Credit` gives every account a one-time amount the first time it uses AI chat. `0` turns it off. An account receives it once, ever — changing the setting later does not grant it again.

This relies on real accounts. On an offline-mode ("cracked") server anyone can make a new name and collect it again, so leave it at 0 there.

### Purchased credit

The plugin never takes payments. It gives you one command; your webstore or donation system runs it when someone buys credit.

```
/nanny credit add <player> <dollars> [note]
/nanny credit remove <player> <dollars> [note]
/nanny credit show <player>
```

- Console or players with `accidentprone.nanny.admin` only.
- The amount is in dollars, up to 1000 per command.
- Works for offline players who have joined before.
- Every change is written to `plugins/Accident-Prone/ai_credit_log.txt`: time, who ran it, player, amount, new balance, note. Put the order number in the note.

Example for a webstore package (the syntax for the player's name depends on your store):

```
nanny credit add {username} 5.00 order {transaction}
```

Credit **cannot be moved between players**, cannot be turned back into money, and only works on your server. Keep it that way: Minecraft's commercial usage rules for servers allow selling a server currency only when it has no real-world value and cannot be cashed out or transferred. Read the current [Minecraft Usage Guidelines](https://www.minecraft.net/en-us/usage-guidelines) before selling anything on your server.

## What players see

```
/nanny usage
```

Shows their tier, what they have used this month, starter and purchased credit, and the date the allowance refills. Admins can add a player name to look someone up.

The welcome book gains a short page about allowances when this system is on.

## Other settings

| Key | Meaning |
|---|---|
| `Max_Message_Length` | Characters of a player's message sent to the model (default 300). Longer messages are cut. `0` = no limit. |

Related settings elsewhere under `Nanny.Chat`: the [reply gate](nanny.md#reply-gate) (how often she answers) and the [request queue](nanny.md#ai-request-queue) (how many requests run at once).

## Files

| File | Contents |
|---|---|
| `ai_usage.yml` | Each player's balances and this month's token counts. Written in the background, at most once a minute, and at shutdown. |
| `ai_credit_log.txt` | Every `/nanny credit` change. |

Include both in your backups. Deleting `ai_usage.yml` resets everyone — including who has already had starter credit.

## Limits to know about

- A tier is read from the player's permissions while they are **online**. `/nanny usage <player>` for someone offline shows their credit but "Tier: none".
- A membership tier title is refreshed when the player joins or re-links, not continuously.
- If several replies for the same player are in progress as their balance reaches zero, the last one may cost slightly more than what was left. The difference is not charged to anyone.
