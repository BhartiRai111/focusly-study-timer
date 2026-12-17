import { useEffect, useState } from 'react'
import { useFocusTimer } from './lib/useFocusTimer'
import { useRoom, type Member } from './lib/useRoom'
import { beep, startNoise, stopNoise } from './lib/sound'
import { fmt, fmtHM, streak, totalsByDay, totalsBySubject, useSessions, useSettings, dayKey } from './lib/store'
import './index.css'

type Tab = 'timer' | 'rooms' | 'stats' | 'settings'

export default function App() {
  const [tab, setTab] = useState<Tab>('timer')
  const [sessions, setSessions] = useSessions()
  const [settings, setSettings] = useSettings()
  const [subject, setSubject] = useState(settings.subjects[0] ?? 'Other')

  const timer = useFocusTimer({
    focusSec: settings.focusMin * 60,
    breakSec: settings.breakMin * 60,
    pomodoro: settings.pomodoro,
    onFocusEnd: ({ seconds, distractions, completed }) => {
      if (completed) beep()
      if (seconds < 5) return
      setSessions((prev) => [
        { id: crypto.randomUUID(), subject, startedAt: Date.now() - seconds * 1000, seconds, distractions, completed },
        ...prev,
      ])
    },
  })

  useEffect(() => {
    if (timer.phase === 'focus' && settings.sound) startNoise()
    else stopNoise()
    return stopNoise
  }, [timer.phase, settings.sound])

  const room = useRoom()
  const { sendState } = room
  useEffect(() => {
    // Share only phase changes; other members count down from the end time we send.
    sendState(timer.phase, timer.remaining, subject)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [timer.phase, subject, sendState])

  useEffect(() => {
    document.title = timer.phase === 'idle' ? 'Focusly' : `${fmt(timer.remaining)} · ${timer.phase === 'focus' ? 'Focus' : 'Break'}`
  }, [timer.phase, timer.remaining])

  const locked = timer.phase !== 'idle'

  return (
    <div className="app">
      <header>
        <h1>Focusly</h1>
        <nav>
          {(['timer', 'rooms', 'stats', 'settings'] as Tab[]).map((t) => (
            <button key={t} className={tab === t ? 'on' : ''} onClick={() => setTab(t)}>
              {t}
            </button>
          ))}
        </nav>
      </header>

      {tab === 'timer' && (
        <section className="card center">
          <div className="phase">{timer.phase === 'idle' ? 'Ready' : timer.phase === 'focus' ? 'Focus' : 'Break'}</div>
          <Ring value={timer.total ? 1 - timer.remaining / timer.total : 0} label={fmt(timer.remaining)} />
          <select value={subject} disabled={locked} onChange={(e) => setSubject(e.target.value)} aria-label="Subject">
            {settings.subjects.map((s) => (
              <option key={s}>{s}</option>
            ))}
          </select>
          {timer.phase === 'idle' ? (
            <button className="primary" onClick={timer.start}>Start focus</button>
          ) : (
            <button className="danger" onClick={timer.stop}>{timer.phase === 'focus' ? 'Give up' : 'Skip break'}</button>
          )}
          {timer.phase === 'focus' && (
            <p className="hint">Tab switches this session: <b>{timer.distractions}</b>. Stay on this tab to keep your streak clean.</p>
          )}
        </section>
      )}

      {tab === 'rooms' && (
        <RoomsTab room={room} current={{ phase: timer.phase, remainingSec: timer.remaining, subject }} />
      )}

      {tab === 'stats' && <Stats sessions={sessions} onClear={() => setSessions([])} />}

      {tab === 'settings' && (
        <section className="card">
          <label>Focus minutes
            <input type="number" min={1} max={180} value={settings.focusMin} disabled={locked}
              onChange={(e) => setSettings({ ...settings, focusMin: Math.max(1, +e.target.value || 1) })} />
          </label>
          <label>Break minutes
            <input type="number" min={1} max={60} value={settings.breakMin} disabled={locked}
              onChange={(e) => setSettings({ ...settings, breakMin: Math.max(1, +e.target.value || 1) })} />
          </label>
          <label className="row">
            <input type="checkbox" checked={settings.pomodoro} onChange={(e) => setSettings({ ...settings, pomodoro: e.target.checked })} />
            Pomodoro (auto break after focus)
          </label>
          <label className="row">
            <input type="checkbox" checked={settings.sound} onChange={(e) => setSettings({ ...settings, sound: e.target.checked })} />
            Focus sound (soft noise) and a beep when time is up
          </label>
          <SubjectEditor subjects={settings.subjects} onChange={(subjects) => setSettings({ ...settings, subjects })} />
        </section>
      )}
    </div>
  )
}

function Ring({ value, label }: { value: number; label: string }) {
  const r = 90
  const c = 2 * Math.PI * r
  return (
    <svg viewBox="0 0 220 220" className="ring" role="img" aria-label={`Timer ${label}`}>
      <circle cx="110" cy="110" r={r} className="track" />
      <circle cx="110" cy="110" r={r} className="bar" strokeDasharray={c} strokeDashoffset={c * (1 - value)} transform="rotate(-90 110 110)" />
      <text x="110" y="122" textAnchor="middle" className="time">{label}</text>
    </svg>
  )
}

function Stats({ sessions, onClear }: { sessions: ReturnType<typeof useSessions>[0]; onClear: () => void }) {
  const [now] = useState(() => Date.now())
  const week = totalsByDay(sessions, 7)
  const max = Math.max(60, ...week.map((d) => d.minutes))
  const today = sessions.filter((s) => dayKey(s.startedAt) === dayKey(now)).reduce((a, s) => a + s.seconds / 60, 0)
  const subjects = totalsBySubject(sessions)
  return (
    <>
      <section className="card tiles">
        <div><b>{fmtHM(today)}</b><span>today</span></div>
        <div><b>{streak(sessions)}</b><span>day streak</span></div>
        <div><b>{sessions.length}</b><span>sessions</span></div>
      </section>
      <section className="card">
        <h2>Last 7 days</h2>
        <div className="bars">
          {week.map((d) => (
            <div key={d.day} className="col" title={`${d.minutes} min`}>
              <div className="fill" style={{ height: `${(d.minutes / max) * 100}%` }} />
              <span>{d.label}</span>
            </div>
          ))}
        </div>
      </section>
      <section className="card">
        <h2>By subject</h2>
        {subjects.length === 0 && <p className="hint">No sessions yet.</p>}
        {subjects.map((s) => (
          <div key={s.subject} className="li"><span>{s.subject}</span><b>{fmtHM(s.minutes)}</b></div>
        ))}
      </section>
      <section className="card">
        <h2>History</h2>
        {sessions.slice(0, 15).map((s) => (
          <div key={s.id} className="li">
            <span>{s.subject} · {new Date(s.startedAt).toLocaleString('en', { dateStyle: 'medium', timeStyle: 'short' })}</span>
            <b>{fmtHM(s.seconds / 60)}{s.completed ? '' : ' (stopped)'}</b>
          </div>
        ))}
        {sessions.length > 0 && <button className="link" onClick={() => confirm('Delete all history?') && onClear()}>Clear history</button>}
      </section>
    </>
  )
}

function SubjectEditor({ subjects, onChange }: { subjects: string[]; onChange: (s: string[]) => void }) {
  const [name, setName] = useState('')
  const add = () => {
    const n = name.trim()
    if (n && !subjects.includes(n)) onChange([...subjects, n])
    setName('')
  }
  return (
    <div>
      <h2>Subjects</h2>
      <div className="chips">
        {subjects.map((s) => (
          <button key={s} className="chip" disabled={subjects.length === 1} onClick={() => onChange(subjects.filter((x) => x !== s))}>{s} ✕</button>
        ))}
      </div>
      <div className="row">
        <input value={name} placeholder="New subject" onChange={(e) => setName(e.target.value)} onKeyDown={(e) => e.key === 'Enter' && add()} />
        <button onClick={add}>Add</button>
      </div>
    </div>
  )
}

function RoomsTab({ room, current }: { room: ReturnType<typeof useRoom>; current: { phase: string; remainingSec: number; subject: string } }) {
  const [name, setName] = useState(() => localStorage.getItem('focusly.name') ?? '')
  const [code, setCode] = useState('')
  const [password, setPassword] = useState('')
  const [clock, setClock] = useState(() => Date.now())
  useEffect(() => {
    const id = setInterval(() => setClock(Date.now()), 1000)
    return () => clearInterval(id)
  }, [])

  const doJoin = () => {
    localStorage.setItem('focusly.name', name.trim())
    room.join(code.trim().toUpperCase(), name, current, password)
  }

  if (room.status === 'off' || room.status === 'connecting') {
    return (
      <section className="card">
        <h2>Study room</h2>
        <p className="hint">Share a room code with friends. Everyone sees who is focusing right now.</p>
        <label>Your name
          <input value={name} maxLength={20} onChange={(e) => setName(e.target.value)} />
        </label>
        <label>Room code
          <input value={code} maxLength={12} placeholder="e.g. MATH42" onChange={(e) => setCode(e.target.value)}
            onKeyDown={(e) => e.key === 'Enter' && doJoin()} />
        </label>
        <label>Password (optional)
          <input type="password" value={password} maxLength={64} autoComplete="off" placeholder="Set one if you create the room"
            onChange={(e) => setPassword(e.target.value)} onKeyDown={(e) => e.key === 'Enter' && doJoin()} />
        </label>
        <button className="primary" disabled={room.status === 'connecting' || !name.trim() || !code.trim()} onClick={doJoin}>
          {room.status === 'connecting' ? 'Connecting…' : 'Join room'}
        </button>
        {room.error && <p className="hint err">{room.error}</p>}
      </section>
    )
  }

  const now = clock + room.offset
  const left = (m: Member) => Math.max(0, Math.round((m.endAt - now) / 1000))
  return (
    <section className="card">
      <div className="li"><h2>Room {room.roomCode}</h2><button className="link" onClick={room.leave}>Leave</button></div>
      {room.status === 'reconnecting' && <p className="hint err">Connection lost. Reconnecting…</p>}
      {room.members.map((m) => (
        <div key={m.id} className="li">
          <span>{m.name}{m.id === room.myId ? ' (you)' : ''}{m.subject && m.phase === 'focus' ? ` · ${m.subject}` : ''}</span>
          <b className={m.phase}>{m.phase === 'idle' ? 'idle' : `${m.phase} ${fmt(left(m))}`}</b>
        </div>
      ))}
    </section>
  )
}
