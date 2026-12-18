import { useCallback, useEffect, useRef, useState } from 'react'

export type Member = { id: string; name: string; phase: 'idle' | 'focus' | 'break'; endAt: number; subject: string }
type Status = 'off' | 'connecting' | 'in' | 'reconnecting'

// Production builds use the hosted server; `npm run dev` talks to a local one (cd server && npm start).
export const ROOMS_URL: string =
  import.meta.env.VITE_ROOMS_URL ??
  (import.meta.env.PROD ? 'wss://focusly-rooms.onrender.com' : `ws://${location.hostname || 'localhost'}:8080`)

const ERRORS: Record<string, string> = {
  bad_room: 'Room code must be 3-12 letters or digits.',
  bad_name: 'Please enter your name.',
  room_full: 'This room is full (max 20).',
  bad_password: 'Wrong room password.',
}

const MAX_ATTEMPTS = 10
const backoffMs = (attempt: number) => Math.min(1000 * 2 ** attempt, 15000)

export function useRoom() {
  const [status, setStatus] = useState<Status>('off')
  const [members, setMembers] = useState<Member[]>([])
  const [roomCode, setRoomCode] = useState('')
  const [myId, setMyId] = useState('')
  const [error, setError] = useState('')
  const [offset, setOffset] = useState(0) // serverNow - clientNow

  const ws = useRef<WebSocket | null>(null)
  const target = useRef<{ room: string; name: string; password: string } | null>(null) // null = user is not in a room
  const everJoined = useRef(false)
  const attempt = useRef(0)
  const retryTimer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined)
  // endAt (not "remaining") so a state replayed after a reconnect is still correct.
  const last = useRef({ phase: 'idle', endAt: 0, subject: '' })
  const connectRef = useRef<() => void>(() => {})

  const stateMsg = () => {
    const { phase, endAt, subject } = last.current
    return JSON.stringify({ type: 'state', phase, remainingSec: Math.max(0, Math.round((endAt - Date.now()) / 1000)), subject })
  }

  const giveUp = useCallback((message: string) => {
    target.current = null
    clearTimeout(retryTimer.current)
    ws.current?.close()
    ws.current = null
    setStatus('off')
    setMembers([])
    setRoomCode('')
    setMyId('')
    setError(message)
  }, [])

  useEffect(() => {
    connectRef.current = () => {
      const t = target.current
      if (!t) return
      const sock = new WebSocket(ROOMS_URL)
      ws.current = sock
      sock.onopen = () => sock.send(JSON.stringify({ type: 'join', room: t.room, name: t.name, password: t.password }))
      sock.onmessage = (ev) => {
        const m = JSON.parse(ev.data)
        if (m.type === 'joined') {
          everJoined.current = true
          attempt.current = 0
          setError('')
          setMyId(m.id)
          setRoomCode(m.room)
          setStatus('in')
          if (last.current.phase !== 'idle') sock.send(stateMsg())
        } else if (m.type === 'room') {
          setMembers(m.members)
          setOffset(m.serverNow - Date.now())
        } else if (m.type === 'error' && m.error !== 'bad_json') {
          giveUp(ERRORS[m.error] ?? 'Something went wrong.')
        }
      }
      sock.onclose = () => {
        if (ws.current !== sock) return // closed on purpose (leave / new join)
        ws.current = null
        if (!target.current) return
        if (!everJoined.current) return giveUp('Cannot reach the rooms server.')
        if (attempt.current >= MAX_ATTEMPTS) return giveUp('Connection lost. Please join again.')
        setStatus('reconnecting')
        retryTimer.current = setTimeout(() => connectRef.current(), backoffMs(attempt.current++))
      }
    }
  })

  const join = useCallback((room: string, name: string, initial: { phase: string; remainingSec: number; subject: string }, password = '') => {
    clearTimeout(retryTimer.current)
    const old = ws.current
    ws.current = null
    old?.close()
    setError('')
    setStatus('connecting')
    last.current = { phase: initial.phase, endAt: Date.now() + initial.remainingSec * 1000, subject: initial.subject }
    target.current = { room, name, password }
    everJoined.current = false
    attempt.current = 0
    connectRef.current()
  }, [])

  const leave = useCallback(() => {
    target.current = null
    clearTimeout(retryTimer.current)
    const old = ws.current
    ws.current = null
    old?.close()
    setStatus('off')
    setMembers([])
    setRoomCode('')
    setMyId('')
  }, [])

  const sendState = useCallback((phase: string, remainingSec: number, subject: string) => {
    last.current = { phase, endAt: Date.now() + remainingSec * 1000, subject }
    if (ws.current?.readyState === WebSocket.OPEN) ws.current.send(stateMsg())
  }, [])

  useEffect(() => () => {
    target.current = null
    clearTimeout(retryTimer.current)
    ws.current?.close()
  }, [])

  return { status, members, roomCode, myId, error, offset, join, leave, sendState }
}
