let ctx: AudioContext | null = null
let noise: AudioBufferSourceNode | null = null

const audio = () => (ctx ??= new AudioContext())

/** Two short beeps when a phase ends. */
export function beep() {
  try {
    const c = audio()
    for (const [i, freq] of [660, 880].entries()) {
      const osc = c.createOscillator()
      const gain = c.createGain()
      osc.frequency.value = freq
      gain.gain.setValueAtTime(0.0001, c.currentTime + i * 0.25)
      gain.gain.exponentialRampToValueAtTime(0.2, c.currentTime + i * 0.25 + 0.02)
      gain.gain.exponentialRampToValueAtTime(0.0001, c.currentTime + i * 0.25 + 0.2)
      osc.connect(gain).connect(c.destination)
      osc.start(c.currentTime + i * 0.25)
      osc.stop(c.currentTime + i * 0.25 + 0.22)
    }
    navigator.vibrate?.([200, 100, 200])
  } catch {
    /* audio not available */
  }
}

/** Soft brown noise, generated in the browser (no audio file). */
export function startNoise() {
  if (noise) return
  try {
    const c = audio()
    void c.resume()
    const buf = c.createBuffer(1, c.sampleRate * 4, c.sampleRate)
    const data = buf.getChannelData(0)
    let last = 0
    for (let i = 0; i < data.length; i++) {
      last = (last + 0.02 * (Math.random() * 2 - 1)) / 1.02
      data[i] = last * 3.5
    }
    const src = c.createBufferSource()
    const gain = c.createGain()
    gain.gain.value = 0.35
    src.buffer = buf
    src.loop = true
    src.connect(gain).connect(c.destination)
    src.start()
    noise = src
  } catch {
    /* audio not available */
  }
}

export function stopNoise() {
  try {
    noise?.stop()
  } catch {
    /* already stopped */
  }
  noise = null
}
