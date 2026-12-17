import { useEffect, useState } from 'react'

export type Session = {
  id: string
  subject: string
  startedAt: number
  seconds: number
  distractions: number
  completed: boolean
}

export type Settings = {
  focusMin: number
  breakMin: number
  pomodoro: boolean
  sound: boolean
  subjects: string[]
}

export const defaultSettings: Settings = {
  focusMin: 25,
  breakMin: 5,
  pomodoro: true,
  sound: false,
  subjects: ['Maths', 'Physics', 'Chemistry', 'Other'],
}

function usePersisted<T>(key: string, initial: T) {
  const [value, setValue] = useState<T>(() => {
    try {
      const raw = localStorage.getItem(key)
      return raw ? ({ ...initial, ...(JSON.parse(raw) as T) } as T) : initial
    } catch {
      return initial
    }
  })
  useEffect(() => {
    localStorage.setItem(key, JSON.stringify(value))
  }, [key, value])
  return [value, setValue] as const
}

export const useSessions = () => usePersisted<Session[]>('focusly.sessions', [])
export const useSettings = () => usePersisted<Settings>('focusly.settings', defaultSettings)

export const dayKey = (t: number) => new Date(t).toLocaleDateString('en-CA')

export function totalsByDay(sessions: Session[], days: number) {
  const out: { day: string; label: string; minutes: number }[] = []
  for (let i = days - 1; i >= 0; i--) {
    const d = new Date()
    d.setDate(d.getDate() - i)
    const key = d.toLocaleDateString('en-CA')
    const minutes = sessions
      .filter((s) => dayKey(s.startedAt) === key)
      .reduce((a, s) => a + s.seconds / 60, 0)
    out.push({ day: key, label: d.toLocaleDateString('en', { weekday: 'short' }), minutes: Math.round(minutes) })
  }
  return out
}

export function totalsBySubject(sessions: Session[]) {
  const map = new Map<string, number>()
  sessions.forEach((s) => map.set(s.subject, (map.get(s.subject) ?? 0) + s.seconds / 60))
  return [...map.entries()].map(([subject, minutes]) => ({ subject, minutes: Math.round(minutes) })).sort((a, b) => b.minutes - a.minutes)
}

export function streak(sessions: Session[]) {
  const days = new Set(sessions.filter((s) => s.seconds >= 60).map((s) => dayKey(s.startedAt)))
  let n = 0
  const d = new Date()
  if (!days.has(d.toLocaleDateString('en-CA'))) d.setDate(d.getDate() - 1)
  while (days.has(d.toLocaleDateString('en-CA'))) {
    n++
    d.setDate(d.getDate() - 1)
  }
  return n
}

export const fmt = (sec: number) => {
  const m = Math.floor(sec / 60)
  const s = sec % 60
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
}

export const fmtHM = (min: number) => (min >= 60 ? `${Math.floor(min / 60)}h ${Math.round(min % 60)}m` : `${Math.round(min)}m`)
