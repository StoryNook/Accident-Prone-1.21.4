// Scripted test player. Prints one JSON line per event; reads commands from /ctl/cmd
// (one per line: "chat <text>" sends chat or a /command, "quit" leaves).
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
  }
  seen = lines.length
}, 250)
