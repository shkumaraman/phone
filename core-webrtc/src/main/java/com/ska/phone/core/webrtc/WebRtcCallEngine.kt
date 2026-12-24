package com.ska.phone.core.webrtc

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.AudioTrackSink
import org.webrtc.Camera1Enumerator
import org.webrtc.audio.JavaAudioDeviceModule
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Singleton

sealed interface WebRtcEngineEvent {
    data class LocalSdpReady(val type: String, val sdp: String, val video: Boolean) : WebRtcEngineEvent
    data class IceCandidateReady(val candidate: String, val sdpMid: String?, val sdpMLineIndex: Int) : WebRtcEngineEvent
    data object Connected : WebRtcEngineEvent
    data object Disconnected : WebRtcEngineEvent
    data class DataMessageReceived(val text: String) : WebRtcEngineEvent
    data class Error(val message: String) : WebRtcEngineEvent
}

interface WebRtcCallEngine {
    val events: SharedFlow<WebRtcEngineEvent>
    val localVideoTrack: StateFlow<VideoTrack?>
    val remoteVideoTrack: StateFlow<VideoTrack?>
    val isDataChannelOpen: StateFlow<Boolean>
    fun getEglBaseContext(): EglBase.Context?
    fun setIceServers(servers: List<PeerConnection.IceServer>)
    fun createOffer(withVideo: Boolean = false)
    fun handleRemoteOfferAndCreateAnswer(sdp: String, withVideo: Boolean = false)
    fun handleRemoteAnswer(sdp: String)
    fun addIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int)
    fun sendDataChannelMessage(text: String): Boolean
    fun setMuted(muted: Boolean)
    fun setSpeaker(enabled: Boolean)
    fun setHold(hold: Boolean)
    fun setCameraEnabled(enabled: Boolean)
    fun switchCamera()
    fun closeSession()
}

@Singleton
class StreamWebRtcCallEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val callRecordingManager: CallRecordingManager
) : WebRtcCallEngine {
    private val _events = MutableSharedFlow<WebRtcEngineEvent>(extraBufferCapacity = 32)
    override val events: SharedFlow<WebRtcEngineEvent> = _events.asSharedFlow()

    private val _localVideoTrack = MutableStateFlow<VideoTrack?>(null)
    override val localVideoTrack: StateFlow<VideoTrack?> = _localVideoTrack.asStateFlow()

    private val _remoteVideoTrack = MutableStateFlow<VideoTrack?>(null)
    override val remoteVideoTrack: StateFlow<VideoTrack?> = _remoteVideoTrack.asStateFlow()

    private val _isDataChannelOpen = MutableStateFlow(false)
    override val isDataChannelOpen: StateFlow<Boolean> = _isDataChannelOpen.asStateFlow()

    private val audioManager: AudioManager?
        get() = context.getSystemService(AudioManager::class.java)

    private val sessionLock = Any()
    private val sessionGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private val isClosing = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile
    private var sessionActive: Boolean = false
    private val sessionExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "WebRtcSessionExec").apply { isDaemon = true }
    }

    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var audioDeviceModule: JavaAudioDeviceModule? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var remoteAudioTrack: AudioTrack? = null
    private val remoteAudioSink = AudioTrackSink { audioData, bitsPerSample, sampleRate, channels, _, _ ->
        if (!sessionActive || isClosing.get()) return@AudioTrackSink
        callRecordingManager.pushRemotePcm(audioData, bitsPerSample, sampleRate, channels)
    }
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var videoCapturer: VideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var dataChannel: DataChannel? = null
    private var currentWithVideo: Boolean = false
    private var configuredIceServers: List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
    )

    override fun getEglBaseContext(): EglBase.Context? {
        synchronized(sessionLock) {
            if (eglBase == null) {
                eglBase = runCatching { EglBase.create() }.getOrNull()
            }
            return eglBase?.eglBaseContext
        }
    }

    override fun setIceServers(servers: List<PeerConnection.IceServer>) {
        if (servers.isNotEmpty()) {
            configuredIceServers = servers
        }
    }

    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun ensureFactory(): PeerConnectionFactory? {
        factory?.let { return it }
        val eglCtx = getEglBaseContext()
        return try {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context)
                    .createInitializationOptions()
            )
            val adm = JavaAudioDeviceModule.builder(context)
                .setSamplesReadyCallback { samples ->
                    if (!sessionActive || isClosing.get()) return@setSamplesReadyCallback
                    callRecordingManager.pushLocalPcm(
                        pcm16Le = samples.data,
                        sampleRate = samples.sampleRate,
                        channels = samples.channelCount
                    )
                }
                .createAudioDeviceModule()
            audioDeviceModule = adm
            val builder = PeerConnectionFactory.builder()
                .setAudioDeviceModule(adm)
            if (eglCtx != null) {
                builder.setVideoEncoderFactory(DefaultVideoEncoderFactory(eglCtx, true, true))
                builder.setVideoDecoderFactory(DefaultVideoDecoderFactory(eglCtx))
            }
            builder.createPeerConnectionFactory().also { factory = it }
        } catch (_: Throwable) {
            null
        }
    }

    private fun ensurePeerConnection(
        withVideo: Boolean,
        observerGen: Long,
        createDataChannel: Boolean
    ): PeerConnection? {
        currentWithVideo = withVideo
        peerConnection?.let {
            if (withVideo && videoTrack == null && hasCameraPermission()) {
                attachLocalVideoTrack(it)
            }
            return it
        }
        val pcf = ensureFactory() ?: run {
            _events.tryEmit(WebRtcEngineEvent.Error("Unable to initialize WebRTC engine on this device."))
            return null
        }
        val iceServers = configuredIceServers.ifEmpty {
            listOf(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
        }
        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        val pc = pcf.createPeerConnection(
            config,
            object : PeerConnection.Observer {
                override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                    if (!sessionActive || isClosing.get() || observerGen != sessionGeneration.get()) {
                        return
                    }
                    when (state) {
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED -> {
                            _events.tryEmit(WebRtcEngineEvent.Connected)
                        }
                        PeerConnection.IceConnectionState.FAILED -> {
                            _events.tryEmit(WebRtcEngineEvent.Error("Call connection failed. Check your network or server TURN setup."))
                            _events.tryEmit(WebRtcEngineEvent.Disconnected)
                        }
                        PeerConnection.IceConnectionState.CLOSED -> {
                            _events.tryEmit(WebRtcEngineEvent.Disconnected)
                        }
                        else -> Unit
                    }
                }
                override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
                override fun onIceCandidate(candidate: IceCandidate?) {
                    if (!sessionActive || isClosing.get() || observerGen != sessionGeneration.get()) return
                    candidate?.let {
                        _events.tryEmit(
                            WebRtcEngineEvent.IceCandidateReady(
                                candidate = it.sdp,
                                sdpMid = it.sdpMid,
                                sdpMLineIndex = it.sdpMLineIndex
                            )
                        )
                    }
                }
                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
                override fun onAddStream(stream: MediaStream?) = Unit
                override fun onRemoveStream(stream: MediaStream?) = Unit
                override fun onDataChannel(channel: DataChannel?) {
                    if (!sessionActive || isClosing.get() || observerGen != sessionGeneration.get()) return
                    channel?.let { attachDataChannel(it, observerGen) }
                }
                override fun onRenegotiationNeeded() = Unit
                override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                    if (!sessionActive || isClosing.get() || observerGen != sessionGeneration.get()) return
                    val track = receiver?.track()
                    synchronized(sessionLock) {
                        if (!sessionActive || isClosing.get() || observerGen != sessionGeneration.get()) return
                        when (track) {
                            is VideoTrack -> _remoteVideoTrack.value = track
                            is AudioTrack -> {
                                runCatching { remoteAudioTrack?.removeSink(remoteAudioSink) }
                                remoteAudioTrack = track
                                runCatching { track.addSink(remoteAudioSink) }
                            }
                        }
                    }
                }
            }
        ) ?: return null

        val source = pcf.createAudioSource(MediaConstraints())
        val track = pcf.createAudioTrack("phone_audio_track", source)
        track.setEnabled(true)
        pc.addTrack(track, listOf("phone_stream"))

        synchronized(sessionLock) {
            audioSource = source
            audioTrack = track
            peerConnection = pc
        }

        if (withVideo && hasCameraPermission()) {
            attachLocalVideoTrack(pc)
        }

        if (createDataChannel) {
            val channel = pc.createDataChannel("phone_chat", DataChannel.Init())
            if (channel != null) {
                attachDataChannel(channel, observerGen)
            }
        }

        return pc
    }

    private fun attachLocalVideoTrack(pc: PeerConnection) {
        val pcf = factory ?: return
        val eglCtx = getEglBaseContext() ?: return
        val capturer = createCameraCapturer() ?: return
        val helper = SurfaceTextureHelper.create("PhoneCaptureThread", eglCtx)
        val source = pcf.createVideoSource(capturer.isScreencast)
        capturer.initialize(helper, context, source.capturerObserver)
        runCatching { capturer.startCapture(640, 480, 30) }

        val track = pcf.createVideoTrack("phone_video_track", source)
        track.setEnabled(true)
        runCatching { pc.addTrack(track, listOf("phone_stream")) }

        synchronized(sessionLock) {
            surfaceTextureHelper = helper
            videoCapturer = capturer
            videoSource = source
            videoTrack = track
        }
        _localVideoTrack.value = track
    }

    private fun createCameraCapturer(): VideoCapturer? {
        val enumerator = if (Camera2Enumerator.isSupported(context)) {
            Camera2Enumerator(context)
        } else {
            Camera1Enumerator(true)
        }
        val deviceNames = enumerator.deviceNames
        val front = deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
        if (front != null) {
            return enumerator.createCapturer(front, null)
        }
        val other = deviceNames.firstOrNull { !enumerator.isFrontFacing(it) }
        return if (other != null) enumerator.createCapturer(other, null) else null
    }

    private fun attachDataChannel(channel: DataChannel, observerGen: Long) {
        synchronized(sessionLock) {
            dataChannel = channel
        }
        _isDataChannelOpen.value = channel.state() == DataChannel.State.OPEN
        channel.registerObserver(
            object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) = Unit
                override fun onStateChange() {
                    val isOpen = sessionActive && !isClosing.get() &&
                        observerGen == sessionGeneration.get() &&
                        channel.state() == DataChannel.State.OPEN
                    _isDataChannelOpen.value = isOpen
                }
                override fun onMessage(buffer: DataChannel.Buffer?) {
                    if (!sessionActive || isClosing.get() || observerGen != sessionGeneration.get()) return
                    val data = buffer?.data ?: return
                    val bytes = ByteArray(data.remaining())
                    data.get(bytes)
                    _events.tryEmit(WebRtcEngineEvent.DataMessageReceived(String(bytes, Charsets.UTF_8)))
                }
            }
        )
    }

    override fun createOffer(withVideo: Boolean) {
        if (!hasAudioPermission()) {
            _events.tryEmit(WebRtcEngineEvent.Error("Microphone permission is required for VoIP calls."))
            _events.tryEmit(WebRtcEngineEvent.Disconnected)
            return
        }
        val gen = sessionGeneration.incrementAndGet()
        isClosing.set(false)
        sessionActive = true
        sessionExecutor.execute {
            if (!sessionActive || gen != sessionGeneration.get()) return@execute
            val pc = ensurePeerConnection(withVideo, gen, createDataChannel = true) ?: run {
                if (gen == sessionGeneration.get()) {
                    _events.tryEmit(WebRtcEngineEvent.Error("Could not start WebRTC session."))
                    _events.tryEmit(WebRtcEngineEvent.Disconnected)
                }
                return@execute
            }
            runCatching {
                audioManager?.mode = AudioManager.MODE_IN_COMMUNICATION
                @Suppress("DEPRECATION")
                if (withVideo) audioManager?.isSpeakerphoneOn = true
            }
            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (withVideo) "true" else "false"))
            }
            runCatching {
                pc.createOffer(
                    object : SimpleSdpObserver() {
                        override fun onCreateSuccess(desc: SessionDescription?) {
                            if (desc == null || !sessionActive || gen != sessionGeneration.get()) return
                            runCatching {
                                pc.setLocalDescription(
                                    object : SimpleSdpObserver() {
                                        override fun onSetFailure(error: String?) {
                                            if (gen == sessionGeneration.get()) {
                                                _events.tryEmit(WebRtcEngineEvent.Error(error ?: "Failed to apply local offer."))
                                            }
                                        }
                                    },
                                    desc
                                )
                            }
                            _events.tryEmit(WebRtcEngineEvent.LocalSdpReady("offer", desc.description, withVideo))
                        }

                        override fun onCreateFailure(error: String?) {
                            if (gen == sessionGeneration.get()) {
                                _events.tryEmit(WebRtcEngineEvent.Error(error ?: "Failed to create call offer."))
                                _events.tryEmit(WebRtcEngineEvent.Disconnected)
                            }
                        }
                    },
                    constraints
                )
            }
        }
    }

    override fun handleRemoteOfferAndCreateAnswer(sdp: String, withVideo: Boolean) {
        if (!hasAudioPermission()) {
            _events.tryEmit(WebRtcEngineEvent.Error("Microphone permission is required to answer VoIP calls."))
            _events.tryEmit(WebRtcEngineEvent.Disconnected)
            return
        }
        val gen = sessionGeneration.incrementAndGet()
        isClosing.set(false)
        sessionActive = true
        sessionExecutor.execute {
            if (!sessionActive || gen != sessionGeneration.get()) return@execute
            val pc = ensurePeerConnection(withVideo, gen, createDataChannel = false) ?: run {
                if (gen == sessionGeneration.get()) {
                    _events.tryEmit(WebRtcEngineEvent.Error("Could not answer WebRTC session."))
                    _events.tryEmit(WebRtcEngineEvent.Disconnected)
                }
                return@execute
            }
            runCatching {
                audioManager?.mode = AudioManager.MODE_IN_COMMUNICATION
                @Suppress("DEPRECATION")
                if (withVideo) audioManager?.isSpeakerphoneOn = true
            }
            val remoteDesc = SessionDescription(SessionDescription.Type.OFFER, sdp)
            runCatching {
                pc.setRemoteDescription(
                    object : SimpleSdpObserver() {
                        override fun onSetSuccess() {
                            if (!sessionActive || gen != sessionGeneration.get()) return
                            runCatching {
                                pc.createAnswer(
                                    object : SimpleSdpObserver() {
                                        override fun onCreateSuccess(desc: SessionDescription?) {
                                            if (desc == null || !sessionActive || gen != sessionGeneration.get()) return
                                            runCatching {
                                                pc.setLocalDescription(
                                                    object : SimpleSdpObserver() {
                                                        override fun onSetFailure(error: String?) {
                                                            if (gen == sessionGeneration.get()) {
                                                                _events.tryEmit(WebRtcEngineEvent.Error(error ?: "Failed to apply local answer."))
                                                            }
                                                        }
                                                    },
                                                    desc
                                                )
                                            }
                                            _events.tryEmit(WebRtcEngineEvent.LocalSdpReady("answer", desc.description, withVideo))
                                        }

                                        override fun onCreateFailure(error: String?) {
                                            if (gen == sessionGeneration.get()) {
                                                _events.tryEmit(WebRtcEngineEvent.Error(error ?: "Failed to create call answer."))
                                                _events.tryEmit(WebRtcEngineEvent.Disconnected)
                                            }
                                        }
                                    },
                                    MediaConstraints()
                                )
                            }
                        }

                        override fun onSetFailure(error: String?) {
                            if (gen == sessionGeneration.get()) {
                                _events.tryEmit(WebRtcEngineEvent.Error(error ?: "Invalid incoming call offer."))
                                _events.tryEmit(WebRtcEngineEvent.Disconnected)
                            }
                        }
                    },
                    remoteDesc
                )
            }
        }
    }

    override fun handleRemoteAnswer(sdp: String) {
        if (!sessionActive || isClosing.get()) return
        val gen = sessionGeneration.get()
        sessionExecutor.execute {
            if (!sessionActive || isClosing.get() || gen != sessionGeneration.get()) return@execute
            val pc = synchronized(sessionLock) { peerConnection } ?: return@execute
            val remoteDesc = SessionDescription(SessionDescription.Type.ANSWER, sdp)
            runCatching { pc.setRemoteDescription(SimpleSdpObserver(), remoteDesc) }
        }
    }

    override fun addIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
        if (!sessionActive || isClosing.get()) return
        val gen = sessionGeneration.get()
        sessionExecutor.execute {
            if (!sessionActive || isClosing.get() || gen != sessionGeneration.get()) return@execute
            val pc = synchronized(sessionLock) { peerConnection } ?: return@execute
            runCatching { pc.addIceCandidate(IceCandidate(sdpMid, sdpMLineIndex, candidate)) }
        }
    }

    override fun sendDataChannelMessage(text: String): Boolean {
        if (!sessionActive || isClosing.get()) return false
        return synchronized(sessionLock) {
            val channel = dataChannel ?: return@synchronized false
            if (channel.state() != DataChannel.State.OPEN) return@synchronized false
            val buffer = ByteBuffer.wrap(text.toByteArray(Charsets.UTF_8))
            runCatching { channel.send(DataChannel.Buffer(buffer, false)) }.getOrDefault(false)
        }
    }

    override fun setMuted(muted: Boolean) {
        if (!sessionActive || isClosing.get()) return
        sessionExecutor.execute {
            if (!sessionActive || isClosing.get()) return@execute
            synchronized(sessionLock) { runCatching { audioTrack?.setEnabled(!muted) } }
            runCatching { audioManager?.isMicrophoneMute = muted }
        }
    }

    override fun setSpeaker(enabled: Boolean) {
        if (!sessionActive || isClosing.get()) return
        @Suppress("DEPRECATION")
        runCatching { audioManager?.isSpeakerphoneOn = enabled }
    }

    override fun setHold(hold: Boolean) {
        if (!sessionActive || isClosing.get()) return
        sessionExecutor.execute {
            if (!sessionActive || isClosing.get()) return@execute
            synchronized(sessionLock) {
                runCatching { audioTrack?.setEnabled(!hold) }
                if (currentWithVideo) {
                    runCatching { videoTrack?.setEnabled(!hold) }
                }
            }
        }
    }

    override fun setCameraEnabled(enabled: Boolean) {
        if (!sessionActive || isClosing.get()) return
        sessionExecutor.execute {
            if (!sessionActive || isClosing.get()) return@execute
            val pc = synchronized(sessionLock) { peerConnection }
            if (enabled && synchronized(sessionLock) { videoTrack == null } && pc != null && hasCameraPermission()) {
                attachLocalVideoTrack(pc)
            }
            synchronized(sessionLock) { runCatching { videoTrack?.setEnabled(enabled) } }
            currentWithVideo = enabled || currentWithVideo
        }
    }

    override fun switchCamera() {
        if (!sessionActive || isClosing.get()) return
        val cam = synchronized(sessionLock) { videoCapturer as? CameraVideoCapturer } ?: return
        runCatching { cam.switchCamera(null) }
    }

    override fun closeSession() {
        if (!isClosing.compareAndSet(false, true)) return
        sessionActive = false
        sessionGeneration.incrementAndGet()
        val hadVideo = _localVideoTrack.value != null || _remoteVideoTrack.value != null
        // Clear UI video flows immediately so Compose renderers detach before native disposal
        _isDataChannelOpen.value = false
        _localVideoTrack.value = null
        _remoteVideoTrack.value = null

        sessionExecutor.execute {
            closeSessionInternal(hadVideo)
        }
    }

    private fun closeSessionInternal(hadVideo: Boolean) {
        val vCapturer: VideoCapturer?
        val vTrack: VideoTrack?
        val vSource: VideoSource?
        val sHelper: SurfaceTextureHelper?
        val dc: DataChannel?
        val rAudioTrack: AudioTrack?
        val lAudioTrack: AudioTrack?
        val lAudioSource: AudioSource?
        val pc: PeerConnection?

        synchronized(sessionLock) {
            vCapturer = videoCapturer; videoCapturer = null
            vTrack = videoTrack; videoTrack = null
            vSource = videoSource; videoSource = null
            sHelper = surfaceTextureHelper; surfaceTextureHelper = null
            dc = dataChannel; dataChannel = null
            rAudioTrack = remoteAudioTrack; remoteAudioTrack = null
            lAudioTrack = audioTrack; audioTrack = null
            lAudioSource = audioSource; audioSource = null
            pc = peerConnection; peerConnection = null
            currentWithVideo = false
        }

        try {
            // 1. Stop capturing and silence tracks
            runCatching { lAudioTrack?.setEnabled(false) }
            runCatching { vTrack?.setEnabled(false) }
            runCatching { vCapturer?.stopCapture() }
            runCatching { vCapturer?.dispose() }

            // 2. Detach remote audio sink & close DataChannel cleanly
            runCatching { rAudioTrack?.removeSink(remoteAudioSink) }
            runCatching { dc?.unregisterObserver() }
            runCatching { dc?.close() }

            // 3. Give Compose SurfaceViewRenderers a brief moment to detach video sinks safely
            if (hadVideo) {
                runCatching { Thread.sleep(120L) }
            }

            // 4. Close & dispose PeerConnection BEFORE freeing owned tracks/sources/dataChannel
            runCatching { pc?.close() }
            runCatching { pc?.dispose() }

            // 5. Dispose owned native objects safely afterwards
            runCatching { dc?.dispose() }
            runCatching { lAudioTrack?.dispose() }
            runCatching { lAudioSource?.dispose() }
            runCatching { vTrack?.dispose() }
            runCatching { vSource?.dispose() }
            runCatching { sHelper?.dispose() }

            // 6. Restore AudioManager cleanly
            runCatching {
                audioManager?.isMicrophoneMute = false
                @Suppress("DEPRECATION")
                audioManager?.isSpeakerphoneOn = false
                audioManager?.mode = AudioManager.MODE_NORMAL
            }
        } finally {
            isClosing.set(false)
        }
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetFailure(error: String?) = Unit
    }
}
