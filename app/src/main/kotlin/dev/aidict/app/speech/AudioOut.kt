package dev.aidict.app.speech

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer

/** 播放：离线 TTS 生成的 PCM（AudioTrack），以及录音 / 在线 TTS 的音频文件或地址（MediaPlayer）。同一时间只放一个。 */
class AudioOut {
    private var track: AudioTrack? = null
    private var player: MediaPlayer? = null

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    @Synchronized
    fun playPcm(samples: FloatArray, sampleRate: Int) {
        stop()
        if (samples.isEmpty()) return
        val t = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 4)
            .build()
        t.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
        t.notificationMarkerPosition = samples.size
        t.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
            override fun onMarkerReached(track: AudioTrack) = release(track)
            override fun onPeriodicNotification(track: AudioTrack) {}
        })
        track = t
        t.play()
    }

    @Synchronized
    private fun release(t: AudioTrack) {
        if (track === t) track = null
        runCatching { t.stop() }
        t.release()
    }

    /** 播放地址或本地文件；出错时调用 [onError]（通常是换用 TTS）。 */
    @Synchronized
    fun playMedia(source: String, onError: () -> Unit) {
        stop()
        val mp = MediaPlayer()
        player = mp
        runCatching {
            mp.setAudioAttributes(attrs)
            mp.setDataSource(source)  // http(s) 地址或应用私有目录里的文件路径
            mp.setOnPreparedListener { it.start() }
            mp.setOnErrorListener { p, _, _ -> releasePlayer(p); onError(); true }
            mp.setOnCompletionListener { releasePlayer(it) }
            mp.prepareAsync()
        }.onFailure { releasePlayer(mp); onError() }
    }

    @Synchronized
    private fun releasePlayer(p: MediaPlayer) {
        if (player === p) player = null
        runCatching { p.release() }
    }

    @Synchronized
    fun stop() {
        track?.let { t -> track = null; runCatching { t.pause(); t.flush(); t.stop() }; t.release() }
        player?.let { p -> player = null; runCatching { p.stop() }; runCatching { p.release() } }
    }
}
