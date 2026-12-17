import test from 'node:test'
import assert from 'node:assert/strict'
import { WebSocket } from 'ws'
import { createRoomsServer } from './index.js'

const connect = (port) =>
  new Promise((resolve) => {
    const ws = new WebSocket(`ws://localhost:${port}`)
    const inbox = []
    const waiters = []
    ws.on('message', (d) => {
      const m = JSON.parse(d.toString())
      const i = waiters.findIndex((w) => w.pred(m))
      if (i >= 0) waiters.splice(i, 1)[0].resolve(m)
      else inbox.push(m)
    })
    ws.next = (pred = () => true) =>
      new Promise((res, rej) => {
        const i = inbox.findIndex(pred)
        if (i >= 0) return res(inbox.splice(i, 1)[0])
        const t = setTimeout(() => rej(new Error('timeout')), 2000)
        waiters.push({ pred, resolve: (m) => { clearTimeout(t); res(m) } })
      })
    ws.on('open', () => resolve(ws))
  })

test('members see each other, state updates, and leaving cleans up', async () => {
  const srv = await createRoomsServer()
  const a = await connect(srv.port)
  const b = await connect(srv.port)

  a.send(JSON.stringify({ type: 'join', room: 'math1', name: 'Asha' }))
  await a.next((m) => m.type === 'joined')
  b.send(JSON.stringify({ type: 'join', room: 'MATH1', name: 'Ravi' }))
  const both = await b.next((m) => m.type === 'room' && m.members.length === 2)
  assert.equal(both.room, 'MATH1')

  a.send(JSON.stringify({ type: 'state', phase: 'focus', remainingSec: 1500, subject: 'Maths' }))
  const upd = await b.next((m) => m.type === 'room' && m.members.some((x) => x.phase === 'focus'))
  const asha = upd.members.find((x) => x.name === 'Asha')
  assert.ok(asha.endAt - upd.serverNow > 1490_000 && asha.endAt - upd.serverNow <= 1500_000)

  a.close()
  await b.next((m) => m.type === 'room' && m.members.length === 1)
  b.close()
  await new Promise((r) => setTimeout(r, 100))
  assert.equal(srv.roomCount(), 0)
  await srv.close()
})

test('rejects bad input', async () => {
  const srv = await createRoomsServer()
  const a = await connect(srv.port)
  a.send(JSON.stringify({ type: 'join', room: '!', name: 'x' }))
  assert.equal((await a.next((m) => m.type === 'error')).error, 'bad_room')
  a.send(JSON.stringify({ type: 'join', room: 'ABC', name: '   ' }))
  assert.equal((await a.next((m) => m.type === 'error')).error, 'bad_name')
  a.send(JSON.stringify({ type: 'state', phase: 'focus', remainingSec: 5 }))
  assert.equal((await a.next((m) => m.type === 'error')).error, 'not_joined')
  a.send('not json')
  assert.equal((await a.next((m) => m.type === 'error')).error, 'bad_json')
  a.close()
  await srv.close()
})

test('room is limited to 20 members', async () => {
  const srv = await createRoomsServer()
  const socks = []
  for (let i = 0; i < 20; i++) {
    const s = await connect(srv.port)
    s.send(JSON.stringify({ type: 'join', room: 'FULL', name: `u${i}` }))
    await s.next((m) => m.type === 'joined')
    socks.push(s)
  }
  const extra = await connect(srv.port)
  extra.send(JSON.stringify({ type: 'join', room: 'FULL', name: 'late' }))
  assert.equal((await extra.next((m) => m.type === 'error')).error, 'room_full')
  for (const s of [...socks, extra]) s.close()
  await srv.close()
})
