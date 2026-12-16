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
import com.pedro.library.util.streamclient.StreamClientListener
import com.pedro.library.util.streamclient.WhipStreamClient
import com.pedro.whip.WhipClient
import java.nio.ByteBuffer

/**
 * RootEncoder'ın WhipStream'inin aynısı, tek farkla: kodlayıcının SPS/PPS
 * (H.264 başlık) bilgisini saklar ve her bağlanma/yeniden bağlanma öncesi
 * WHIP istemcisine yeniden verir. Kodlayıcı bu bilgiyi yalnızca bir kez
 * ürettiği için, aksi halde "sps or pps is null" hatası oluşuyordu.
 */
class CpWhipStream(
    context: Context, connectChecker: ConnectChecker, videoSource: VideoSource, audioSource: AudioSource
) : StreamBase(context, videoSource, audioSource) {

    private val whipClient = WhipClient(connectChecker)
    private var sps: ByteBuffer? = null
    private var pps: ByteBuffer? = null
    private var vps: ByteBuffer? = null

    init { setAudioCodec(AudioCodec.OPUS) }

    private val listener = object : StreamClientListener {
        override fun onRequestKeyframe() {
            resendVideoInfo()
            requestKeyframe()
        }
    }

    override fun getStreamClient(): WhipStreamClient = WhipStreamClient(whipClient, listener)

    private fun resendVideoInfo() {
        val s = sps ?: return
        whipClient.setVideoInfo(s.duplicate(), pps?.duplicate(), vps?.duplicate())
    }

    override fun setVideoCodecImp(codec: VideoCodec) { whipClient.setVideoCodec(codec) }
    override fun setAudioCodecImp(codec: AudioCodec) { whipClient.setAudioCodec(codec) }
    override fun onAudioInfoImp(sampleRate: Int, isStereo: Boolean) { whipClient.setAudioInfo(sampleRate, isStereo) }

    override fun startStreamImp(endPoint: String) {
        resendVideoInfo()
        whipClient.connect(endPoint)
    }

    override fun stopStreamImp() { whipClient.disconnect() }

    override fun onVideoInfoImp(sps: ByteBuffer, pps: ByteBuffer?, vps: ByteBuffer?) {
        Log.i("CastPocket", "video bilgisi alındı (pps ${if (pps != null) "var" else "yok"})")
        this.sps = sps.duplicate(); this.pps = pps?.duplicate(); this.vps = vps?.duplicate()
        whipClient.setVideoInfo(sps, pps, vps)
    }

    override fun getVideoDataImp(videoBuffer: ByteBuffer, info: MediaCodec.BufferInfo) { whipClient.sendVideo(videoBuffer, info) }
    override fun getAudioDataImp(audioBuffer: ByteBuffer, info: MediaCodec.BufferInfo) { whipClient.sendAudio(audioBuffer, info) }
}
