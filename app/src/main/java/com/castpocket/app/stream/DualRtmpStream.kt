package com.castpocket.app.stream

import android.content.Context
import android.media.MediaCodec
import android.util.Log
import com.pedro.common.AudioCodec
import com.pedro.common.ConnectChecker
import com.pedro.common.VideoCodec
import com.pedro.encoder.input.sources.audio.AudioSource
import com.pedro.encoder.input.sources.video.VideoSource
import com.pedro.library.base.StreamBase
import com.pedro.library.util.streamclient.RtmpStreamClient
import com.pedro.library.util.streamclient.StreamClientListener
import com.pedro.rtmp.rtmp.RtmpClient
import java.nio.ByteBuffer

/**
 * Tek kodlama, iki RTMP hedefi (ör. Twitch + YouTube). Ana hedef servisin
 * bağlantı olaylarını yönetir; ek hedef koparsa kendi kendine yeniden dener,
 * ana yayını durdurmaz.
 */
class DualRtmpStream(
    context: Context, connectChecker: ConnectChecker, videoSource: VideoSource,
    audioSource: AudioSource, private val extraUrl: String
) : StreamBase(context, videoSource, audioSource) {

    private val main = RtmpClient(connectChecker)
    private val extra: RtmpClient = RtmpClient(object : ConnectChecker {
        override fun onConnectionStarted(url: String) { Log.i(TAG, "ek platform bağlanıyor") }
        override fun onConnectionSuccess() { Log.i(TAG, "ek platform bağlandı") }
        override fun onNewBitrate(bitrate: Long) {}
        override fun onConnectionFailed(reason: String) {
            Log.w(TAG, "ek platform hatası: $reason")
            if (extraClient.shouldRetry(reason)) extraClient.reConnect(5000)
        }
        override fun onDisconnect() { Log.i(TAG, "ek platform ayrıldı") }
        override fun onAuthError() { Log.w(TAG, "ek platform anahtar hatası") }
        override fun onAuthSuccess() {}
    })
    private val extraClient get() = extra

    private val listener = object : StreamClientListener {
        override fun onRequestKeyframe() { requestKeyframe() }
    }

    init { extra.setReTries(10) }

    override fun getStreamClient(): RtmpStreamClient = RtmpStreamClient(main, listener)

    override fun setVideoCodecImp(codec: VideoCodec) { main.setVideoCodec(codec); extra.setVideoCodec(codec) }
    override fun setAudioCodecImp(codec: AudioCodec) { main.setAudioCodec(codec); extra.setAudioCodec(codec) }
    override fun onAudioInfoImp(sampleRate: Int, isStereo: Boolean) {
        main.setAudioInfo(sampleRate, isStereo); extra.setAudioInfo(sampleRate, isStereo)
    }

    override fun startStreamImp(endPoint: String) {
        val r = super.getVideoResolution()
        for (c in listOf(main, extra)) { c.setVideoResolution(r.width, r.height); c.setFps(super.getVideoFps()) }
        main.connect(endPoint)
        extra.connect(extraUrl)
    }

    override fun stopStreamImp() { main.disconnect(); extra.disconnect() }

    override fun onVideoInfoImp(sps: ByteBuffer, pps: ByteBuffer?, vps: ByteBuffer?) {
        main.setVideoInfo(sps.duplicate(), pps?.duplicate(), vps?.duplicate())
        extra.setVideoInfo(sps.duplicate(), pps?.duplicate(), vps?.duplicate())
    }

    override fun getVideoDataImp(videoBuffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        main.sendVideo(videoBuffer.duplicate(), info)
        extra.sendVideo(videoBuffer.duplicate(), info)
    }

    override fun getAudioDataImp(audioBuffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        main.sendAudio(audioBuffer.duplicate(), info)
        extra.sendAudio(audioBuffer.duplicate(), info)
    }

    private companion object { const val TAG = "CastPocket" }
}
