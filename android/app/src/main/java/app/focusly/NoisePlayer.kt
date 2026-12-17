package app.focusly

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

/** Generates soft brown noise on the fly (no audio files needed) to play while focusing. */
class NoisePlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            val rate = 22050
            val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(maxOf(minBuf, 8192))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.setVolume(0.35f)
            track.play()
            val buf = ShortArray(2048)
            var last = 0.0
            try {
                while (isActive) {
                    for (i in buf.indices) {
                        last = (last + 0.02 * (Random.nextDouble() * 2 - 1)) / 1.02
                        buf[i] = (last * 3.5 * Short.MAX_VALUE).toInt().coerceIn(-32000, 32000).toShort()
                    }
                    track.write(buf, 0, buf.size)
                }
            } finally {
                track.stop()
                track.release()
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}
