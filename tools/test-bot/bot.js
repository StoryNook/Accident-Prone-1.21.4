// Scripted test player. Prints one JSON line per event; reads commands from /ctl/cmd
// (one per line: chat <text>, inv, equip <text>, useon <dx> <dy> <dz>, use, pos, quit).
const fs = require('fs')
const mineflayer = require('mineflayer')
const out = (type, data = {}) => console.log(JSON.stringify({ t: new Date().toISOString(), type, ...data }))
const bot = mineflayer.createBot({
  host: process.env.AP_HOST || 'ap-compat-1214', port: 25565,
  username: process.env.AP_NAME || 'TestBot', auth: 'offline', version: process.env.AP_VERSION || '1.21.4'
})
bot.on('login', () => out('login'))
bot.once('spawn', () => out('spawn', { pos: bot.entity.position.floored().toString() }))
bot.on('resourcePack', () => { out('resource_pack'); bot.acceptResourcePack() })
bot.on('messagestr', (message, position) => out('message', { position, message }))
bot.on('title', (text) => out('title', { text: String(text) }))
bot.on('health', () => out('health', { health: bot.health, food: bot.food }))
bot.on('kicked', (reason) => { out('kicked', { reason: String(reason) }); process.exit(2) })
bot.on('error', (e) => { out('error', { error: String(e) }); process.exit(3) })
bot.on('end', (reason) => { out('end', { reason }); process.exit(0) })
let seen = 0
setInterval(() => {
  let lines = []
  try { lines = fs.readFileSync('/ctl/cmd', 'utf8').split('\n').filter(Boolean) } catch (e) { return }
  for (const line of lines.slice(seen)) {
    out('cmd', { line })
    if (line === 'quit') bot.quit()
    else if (line.startsWith('chat ')) bot.chat(line.slice(5))
    else if (line === 'inv') out('inv', { items: bot.inventory.items().map(i => ({ name: i.name, count: i.count, slot: i.slot, label: i.customName || null })) })
    else if (line.startsWith('equip ')) {
      // equip <text>: hold the first item whose id or custom name contains the text
      const want = line.slice(6).toLowerCase()
      const item = bot.inventory.items().find(i => i.name.includes(want) || String(i.customName || '').toLowerCase().includes(want))
      if (!item) out('equip', { ok: false, want })
      else bot.equip(item, 'hand').then(() => out('equip', { ok: true, name: item.name })).catch(e => out('equip', { ok: false, error: String(e) }))
    } else if (line.startsWith('useon ')) {
      // useon <dx> <dy> <dz>: right-click the block at that offset from the bot's feet with the held item
      const [dx, dy, dz] = line.slice(6).split(/\s+/).map(Number)
      const block = bot.blockAt(bot.entity.position.floored().offset(dx, dy, dz))
      if (!block) out('useon', { ok: false })
      else bot.lookAt(block.position.offset(0.5, 1, 0.5)).then(() => bot.activateBlock(block)).then(() => out('useon', { ok: true, block: block.name })).catch(e => out('useon', { ok: false, error: String(e) }))
    } else if (line === 'use') { bot.activateItem(); out('use', {}) }
    else if (line === 'pos') out('pos', { pos: bot.entity.position.toString() })
  }
  seen = lines.length
}, 250)
