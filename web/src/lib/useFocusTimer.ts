import { useCallback, useEffect, useRef, useState } from 'react'

export type Phase = 'idle' | 'focus' | 'break'

type Opts = {
  focusSec: number
  breakSec: number
  pomodoro: boolean
  onFocusEnd: (info: { seconds: number; distractions: number; completed: boolean }) => void
}

/** Timer based on timestamps so it stays accurate when the tab is throttled in background. */
export function useFocusTimer({ focusSec, breakSec, pomodoro, onFocusEnd }: Opts) {
  const [phase, setPhase] = useState<Phase>('idle')
  const [remaining, setRemaining] = useState(focusSec)
  const [distractions, setDistractions] = useState(0)
  const endAt = useRef(0)
  const startedAt = useRef(0)
  const cb = useRef(onFocusEnd)
  useEffect(() => {
    cb.current = onFocusEnd
  })
  const dist = useRef(0)

  const finishFocus = useCallback(
    (completed: boolean) => {
      const elapsed = Math.round((Date.now() - startedAt.current) / 1000)
      const seconds = completed ? focusSec : Math.min(elapsed, focusSec)
      cb.current({ seconds, distractions: dist.current, completed })
    },
    [focusSec],
  )

  useEffect(() => {
    if (phase === 'idle') return
    const id = setInterval(() => {
      const left = Math.max(0, Math.ceil((endAt.current - Date.now()) / 1000))
      setRemaining(left)
      if (left === 0) {
        if (phase === 'focus') {
          finishFocus(true)
          if (pomodoro) {
            endAt.current = Date.now() + breakSec * 1000
            setPhase('break')
            setRemaining(breakSec)
          } else {
            setPhase('idle')
          }
        } else {
          setPhase('idle')
          setRemaining(focusSec)
        }
      }
    }, 250)
    return () => clearInterval(id)
  }, [phase, pomodoro, breakSec, focusSec, finishFocus])

  // Web version of "app blocking": count every time the user leaves this tab during focus.
  useEffect(() => {
    if (phase !== 'focus') return
    const onHide = () => {
      if (document.hidden) {
        dist.current += 1
        setDistractions(dist.current)
      }
    }
    document.addEventListener('visibilitychange', onHide)
    return () => document.removeEventListener('visibilitychange', onHide)
  }, [phase])

  const start = () => {
    dist.current = 0
    setDistractions(0)
    startedAt.current = Date.now()
    endAt.current = Date.now() + focusSec * 1000
    setRemaining(focusSec)
    setPhase('focus')
  }

  const stop = () => {
    if (phase === 'focus') finishFocus(false)
    setPhase('idle')
    setRemaining(focusSec)
  }

  const shown = phase === 'idle' ? focusSec : remaining
  const total = phase === 'break' ? breakSec : focusSec
  return { phase, remaining: shown, total, distractions, start, stop }
}
