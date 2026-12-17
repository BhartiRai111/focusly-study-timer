import { useCallback, useEffect, useRef, useState } from 'react'

export type Member = { id: string; name: string; phase: 'idle' | 'focus' | 'break'; endAt: number; subject: string }
type Status = 'off' | 'connecting' | 'in'

export const ROOMS_URL: string =
  import.meta.env.VITE_ROOMS_URL ?? `ws://${location.hostname || 'localhost'}:8080`

const ERRORS: Record<string, string> = {
  bad_room: 'Room code must be 3-12 letters or digits.',
  bad_name: 'Please enter your name.',
  room_full: 'This room is full (max 20).',
}

export function useRoom() {
  const [status, setStatus] = useState<Status>('off')
  const [members, setMembers] = useState<Member[]>([])
  const [roomCode, setRoomCode] = useState('')
  const [myId, setMyId] = useState('')
  const [error, setError] = useState('')
  const [offset, setOffset] = useState(0) // serverNow - clientNow
  const ws = useRef<WebSocket | null>(null)
  const last = useRef<{ phase: string; remainingSec: number; subject: string }>({ phase: 'idle', remainingSec: 0, subject: '' })

  const sendRaw = (obj: unknown) => {
    if (ws.current?.readyState === WebSocket.OPEN) ws.current.send(JSON.stringify(obj))
  }

  const leave = useCallback(() => {
    ws.current?.close()
    ws.current = null
    setStatus('off')
    setMembers([])
    setRoomCode('')
    setMyId('')
  }, [])

  const join = useCallback((room: string, name: string, initial: { phase: string; remainingSec: number; subject: string }) => {
    ws.current?.close()
    setError('')
    setStatus('connecting')
    last.current = initial
    const sock = new WebSocket(ROOMS_URL)
    ws.current = sock
    sock.onopen = () => sock.send(JSON.stringify({ type: 'join', room, name }))
    sock.onmessage = (ev) => {
      const m = JSON.parse(ev.data)
      if (m.type === 'joined') {
        setMyId(m.id)
        setRoomCode(m.room)
        setStatus('in')
        if (last.current.phase !== 'idle') sock.send(JSON.stringify({ type: 'state', ...last.current }))
      } else if (m.type === 'room') {
        setMembers(m.members)
        setOffset(m.serverNow - Date.now())
      } else if (m.type === 'error') {
        setError(ERRORS[m.error] ?? 'Something went wrong.')
        if (m.error !== 'bad_json') {
          sock.close()
          setStatus('off')
        }
      }
    }
    sock.onerror = () => setError('Cannot reach the rooms server.')
    sock.onclose = () => {
      if (ws.current === sock) {
        ws.current = null
        setStatus('off')
        setMembers([])
      }
    }
  }, [])

  const sendState = useCallback((phase: string, remainingSec: number, subject: string) => {
    last.current = { phase, remainingSec, subject }
    sendRaw({ type: 'state', phase, remainingSec, subject })
  }, [])

  useEffect(() => () => ws.current?.close(), [])

  return { status, members, roomCode, myId, error, offset, join, leave, sendState }
}
