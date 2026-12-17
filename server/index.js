import http from 'node:http'
import { randomBytes, randomUUID, scryptSync, timingSafeEqual } from 'node:crypto'
import { fileURLToPath } from 'node:url'
import { WebSocketServer } from 'ws'

const MAX_MEMBERS = 20
const PHASES = new Set(['idle', 'focus', 'break'])
const ROOM_RE = /^[A-Z0-9]{3,12}$/
const MAX_PASSWORD = 64
const MAX_BAD_PASSWORDS = 5 // per connection, then it is closed

const hashPassword = (password, salt) => scryptSync(password, salt, 32)

/** Rooms live in memory only: code -> Map(id -> member). Nothing is written to disk. */
export function createRoomsServer({ port = 0 } = {}) {
  const rooms = new Map()
  /** code -> { salt, hash }. Only set when the first member chose a password; removed with the room. */
  const passwords = new Map()

  const httpServer = http.createServer((req, res) => {
    if (req.url === '/health') {
      res.writeHead(200, { 'content-type': 'application/json' })
      res.end(JSON.stringify({ ok: true, rooms: rooms.size }))
      return
    }
    res.writeHead(404).end()
  })
  const wss = new WebSocketServer({ server: httpServer, maxPayload: 1024 })

  const broadcast = (code) => {
    const room = rooms.get(code)
    if (!room) return
    const members = [...room.values()].map(({ id, name, phase, endAt, subject }) => ({ id, name, phase, endAt, subject }))
    const msg = JSON.stringify({ type: 'room', room: code, serverNow: Date.now(), members })
    for (const m of room.values()) if (m.ws.readyState === 1) m.ws.send(msg)
  }

  const leave = (ws) => {
    const { code, id } = ws.meta ?? {}
    if (!code) return
    const room = rooms.get(code)
    ws.meta = null
    if (!room) return
    room.delete(id)
    if (room.size === 0) {
      rooms.delete(code)
      passwords.delete(code)
    } else broadcast(code)
  }

  const fail = (ws, error) => ws.send(JSON.stringify({ type: 'error', error }))

  wss.on('connection', (ws) => {
    ws.meta = null
    ws.alive = true
    ws.badPasswords = 0
    ws.on('pong', () => (ws.alive = true))

    ws.on('message', (raw) => {
      let msg
      try {
        msg = JSON.parse(raw.toString())
      } catch {
        return fail(ws, 'bad_json')
      }

      if (msg.type === 'join') {
        const code = String(msg.room ?? '').toUpperCase()
        const name = String(msg.name ?? '').trim().slice(0, 20)
        if (!ROOM_RE.test(code)) return fail(ws, 'bad_room')
        if (!name) return fail(ws, 'bad_name')
        const password = String(msg.password ?? '').slice(0, MAX_PASSWORD)
        if (ws.meta) leave(ws)
        const room = rooms.get(code) ?? new Map()
        const protectedBy = passwords.get(code)
        if (protectedBy) {
          const ok = timingSafeEqual(hashPassword(password, protectedBy.salt), protectedBy.hash)
          if (!ok) {
            fail(ws, 'bad_password')
            if (++ws.badPasswords >= MAX_BAD_PASSWORDS) ws.close(1008, 'too many attempts')
            return
          }
        }
        if (room.size >= MAX_MEMBERS) return fail(ws, 'room_full')
        if (!protectedBy && room.size === 0 && password) {
          const salt = randomBytes(16)
          passwords.set(code, { salt, hash: hashPassword(password, salt) })
        }
        const id = randomUUID()
        room.set(id, { id, name, phase: 'idle', endAt: 0, subject: '', ws })
        rooms.set(code, room)
        ws.meta = { code, id }
        ws.send(JSON.stringify({ type: 'joined', id, room: code }))
        broadcast(code)
        return
      }

      if (!ws.meta) return fail(ws, 'not_joined')

      if (msg.type === 'state') {
        if (!PHASES.has(msg.phase)) return fail(ws, 'bad_phase')
        const remaining = Number(msg.remainingSec)
        const member = rooms.get(ws.meta.code)?.get(ws.meta.id)
        if (!member) return
        member.phase = msg.phase
        member.endAt = msg.phase === 'idle' || !Number.isFinite(remaining) ? 0 : Date.now() + Math.min(Math.max(remaining, 0), 6 * 3600) * 1000
        member.subject = String(msg.subject ?? '').slice(0, 30)
        broadcast(ws.meta.code)
        return
      }

      if (msg.type === 'leave') return leave(ws)
      fail(ws, 'unknown_type')
    })

    ws.on('close', () => leave(ws))
  })

  // Drop dead connections so ghosts do not stay in rooms.
  const heartbeat = setInterval(() => {
    for (const ws of wss.clients) {
      if (!ws.alive) { ws.terminate(); continue }
      ws.alive = false
      ws.ping()
    }
  }, 30000)
  heartbeat.unref()

  return new Promise((resolve) => {
    httpServer.listen(port, () => {
      resolve({
        port: httpServer.address().port,
        roomCount: () => rooms.size,
        close: () => new Promise((r) => {
          clearInterval(heartbeat)
          for (const ws of wss.clients) ws.terminate()
          wss.close(() => httpServer.close(() => r()))
        }),
      })
    })
  })
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const port = Number(process.env.PORT ?? 8080)
  createRoomsServer({ port }).then((s) => console.log(`Focusly rooms server on :${s.port}`))
}
