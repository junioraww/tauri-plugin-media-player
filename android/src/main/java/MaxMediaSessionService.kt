package app.tauri.mediaplayer

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

@UnstableApi
class MaxMediaSessionService : MediaSessionService() {

    companion object {
        const val EXTRA_CHAT_ID = "max_media_chat_id"
        const val EXTRA_MESSAGE_ID = "max_media_message_id"

        @Volatile
        var instance: MaxMediaSessionService? = null

        var eventListener: MediaServiceListener? = null
    }

    interface MediaServiceListener {
        fun onAction(action: String, positionSec: Double? = null)
        fun onProgress(id: String, positionSec: Double, durationSec: Double, isPlaying: Boolean)
        fun onEnded(id: String)
    }

    private lateinit var exoPlayer: ExoPlayer
    private var mediaSession: MediaSession? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private var currentTrackId: String = ""
    private var currentChatId: String? = null
    private var currentMessageId: String? = null
    private var hasPrev: Boolean = false
    private var hasNext: Boolean = false
    private var metadataOnlyMode: Boolean = false
    private var virtualDurationMs: Long = 0L
    private var virtualPositionMs: Long = 0L
    private var virtualPlaying: Boolean = false

    private val progressRunnable = object : Runnable {
        override fun run() {
            if (!metadataOnlyMode && ::exoPlayer.isInitialized) {
                val playing = exoPlayer.isPlaying
                val posSec = (exoPlayer.currentPosition.coerceAtLeast(0L)) / 1000.0
                val rawDur = exoPlayer.duration
                val durSec = if (rawDur != C.TIME_UNSET && rawDur > 0) rawDur / 1000.0 else (virtualDurationMs / 1000.0)
                if (currentTrackId.isNotEmpty()) {
                    eventListener?.onProgress(currentTrackId, posSec, durSec, playing)
                }
                if (playing) {
                    mainHandler.postDelayed(this, 300L)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        exoPlayer = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                mainHandler.removeCallbacks(progressRunnable)
                if (!metadataOnlyMode && currentTrackId.isNotEmpty()) {
                    val posSec = (exoPlayer.currentPosition.coerceAtLeast(0L)) / 1000.0
                    val rawDur = exoPlayer.duration
                    val durSec = if (rawDur != C.TIME_UNSET && rawDur > 0) rawDur / 1000.0 else (virtualDurationMs / 1000.0)
                    eventListener?.onProgress(currentTrackId, posSec, durSec, isPlaying)
                    if (isPlaying) {
                        mainHandler.postDelayed(progressRunnable, 300L)
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && !metadataOnlyMode && currentTrackId.isNotEmpty()) {
                    mainHandler.removeCallbacks(progressRunnable)
                    eventListener?.onEnded(currentTrackId)
                }
            }
        })

        val forwardingPlayer = object : ForwardingPlayer(exoPlayer) {
            override fun getAvailableCommands(): Player.Commands {
                val base = super.getAvailableCommands().buildUpon()
                    .remove(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .remove(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .remove(Player.COMMAND_SEEK_TO_NEXT)
                    .remove(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                if (hasPrev) {
                    base.add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    base.add(Player.COMMAND_SEEK_TO_PREVIOUS)
                }
                if (hasNext) {
                    base.add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    base.add(Player.COMMAND_SEEK_TO_NEXT)
                }
                return base.build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> hasPrev
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> hasNext
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun seekToPrevious() {
                eventListener?.onAction("prev")
            }

            override fun seekToPreviousMediaItem() {
                eventListener?.onAction("prev")
            }

            override fun seekToNext() {
                eventListener?.onAction("next")
            }

            override fun seekToNextMediaItem() {
                eventListener?.onAction("next")
            }

            override fun play() {
                if (metadataOnlyMode) {
                    eventListener?.onAction("play")
                } else {
                    super.play()
                }
            }

            override fun pause() {
                if (metadataOnlyMode) {
                    eventListener?.onAction("pause")
                } else {
                    super.pause()
                }
            }

            override fun seekTo(positionMs: Long) {
                if (metadataOnlyMode) {
                    eventListener?.onAction("seek", positionMs / 1000.0)
                } else {
                    super.seekTo(positionMs)
                }
            }
        }

        val sessionBuilder = MediaSession.Builder(this, forwardingPlayer)
        buildLaunchPendingIntent()?.let { sessionBuilder.setSessionActivity(it) }
        mediaSession = sessionBuilder.build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(progressRunnable)
        ioExecutor.shutdownNow()
        instance = null
        mediaSession?.run {
            exoPlayer.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }

    private fun buildLaunchPendingIntent(): PendingIntent? {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        launchIntent.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        currentChatId?.let { launchIntent.putExtra(EXTRA_CHAT_ID, it) }
        currentMessageId?.let { launchIntent.putExtra(EXTRA_MESSAGE_ID, it) }
        return PendingIntent.getActivity(
            this,
            2304,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun refreshSessionActivity() {
        val session = mediaSession ?: return
        buildLaunchPendingIntent()?.let { session.setSessionActivity(it) }
    }

    fun loadAndPlay(
        id: String,
        url: String?,
        title: String,
        subtitle: String?,
        artworkUrl: String?,
        durationSec: Double?,
        speed: Float,
        hasPrev: Boolean,
        hasNext: Boolean,
        chatId: String?,
        messageId: String?,
        metadataOnly: Boolean
    ) {
        mainHandler.post {
            this.currentTrackId = id
            this.hasPrev = hasPrev
            this.hasNext = hasNext
            this.currentChatId = chatId
            this.currentMessageId = messageId
            this.metadataOnlyMode = metadataOnly
            this.virtualDurationMs = ((durationSec ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
            this.virtualPositionMs = 0L
            this.virtualPlaying = true

            refreshSessionActivity()

            val metaBuilder = MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(subtitle ?: "")
                .setDisplayTitle(title)
                .setSubtitle(subtitle ?: "")

            val fallbackBytes = generateInitialsPng(title)
            metaBuilder.setArtworkData(fallbackBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)

            if (!metadataOnly && !url.isNullOrBlank()) {
                val mediaItem = MediaItem.Builder()
                    .setMediaId(id)
                    .setUri(Uri.parse(url))
                    .setMediaMetadata(metaBuilder.build())
                    .build()

                exoPlayer.setMediaItem(mediaItem)
                exoPlayer.setPlaybackSpeed(speed.coerceIn(0.5f, 2.5f))
                exoPlayer.prepare()
                exoPlayer.play()
            } else {
                // metadataOnly: update current item metadata without audio output
                val current = exoPlayer.currentMediaItem
                val item = (current?.buildUpon() ?: MediaItem.Builder().setMediaId(id))
                    .setMediaMetadata(metaBuilder.build())
                    .build()
                exoPlayer.setMediaItem(item)
            }

            if (!artworkUrl.isNullOrBlank()) {
                fetchAndApplyArtwork(id, artworkUrl)
            }
        }
    }

    fun pausePlayback() {
        mainHandler.post {
            virtualPlaying = false
            if (!metadataOnlyMode) {
                exoPlayer.pause()
            }
        }
    }

    fun resumePlayback() {
        mainHandler.post {
            virtualPlaying = true
            if (!metadataOnlyMode) {
                exoPlayer.play()
            }
        }
    }

    fun stopPlayback() {
        mainHandler.post {
            mainHandler.removeCallbacks(progressRunnable)
            currentTrackId = ""
            virtualPlaying = false
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    fun seekToSec(positionSec: Double) {
        mainHandler.post {
            val ms = (positionSec * 1000.0).toLong().coerceAtLeast(0L)
            virtualPositionMs = ms
            if (!metadataOnlyMode) {
                exoPlayer.seekTo(ms)
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        mainHandler.post {
            if (!metadataOnlyMode) {
                exoPlayer.setPlaybackSpeed(speed.coerceIn(0.5f, 2.5f))
            }
        }
    }

    fun updateMetadata(
        id: String?,
        title: String?,
        subtitle: String?,
        artworkUrl: String?,
        hasPrev: Boolean?,
        hasNext: Boolean?
    ) {
        mainHandler.post {
            if (id != null && currentTrackId.isNotEmpty() && id != currentTrackId) return@post
            if (hasPrev != null) this.hasPrev = hasPrev
            if (hasNext != null) this.hasNext = hasNext

            val cur = exoPlayer.currentMediaItem ?: return@post
            val prevMeta = cur.mediaMetadata
            val builder = prevMeta.buildUpon()
            if (title != null) {
                builder.setTitle(title)
                builder.setDisplayTitle(title)
            }
            if (subtitle != null) {
                builder.setArtist(subtitle)
                builder.setSubtitle(subtitle)
            }
            val updated = cur.buildUpon().setMediaMetadata(builder.build()).build()
            exoPlayer.replaceMediaItem(0, updated)

            if (!artworkUrl.isNullOrBlank()) {
                fetchAndApplyArtwork(currentTrackId, artworkUrl)
            }
        }
    }

    private fun fetchAndApplyArtwork(trackId: String, artworkUrl: String) {
        ioExecutor.execute {
            val bytes = loadArtworkBytes(artworkUrl) ?: return@execute
            mainHandler.post {
                if (trackId != currentTrackId) return@post
                val cur = exoPlayer.currentMediaItem ?: return@post
                val newMeta = cur.mediaMetadata.buildUpon()
                    .setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                    .build()
                exoPlayer.replaceMediaItem(0, cur.buildUpon().setMediaMetadata(newMeta).build())
            }
        }
    }

    private fun loadArtworkBytes(urlStr: String): ByteArray? {
        return try {
            val bitmap: Bitmap? = when {
                urlStr.startsWith("file://") -> {
                    val path = Uri.parse(urlStr).path ?: return null
                    BitmapFactory.decodeFile(path)
                }
                urlStr.startsWith("/") -> {
                    BitmapFactory.decodeFile(urlStr)
                }
                urlStr.startsWith("http://") || urlStr.startsWith("https://") -> {
                    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 4000
                        readTimeout = 4000
                    }
                    conn.inputStream.use { BitmapFactory.decodeStream(it) }
                }
                else -> null
            }
            bitmap?.let {
                val out = ByteArrayOutputStream()
                it.compress(Bitmap.CompressFormat.PNG, 95, out)
                out.toByteArray()
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun generateInitialsPng(name: String): ByteArray {
        val size = 192
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val colors = intArrayOf(
            0xFFE17076.toInt(),
            0xFF7BC862.toInt(),
            0xFF65AADD.toInt(),
            0xFFA695E7.toInt(),
            0xFFEE7AAE.toInt(),
            0xFF6EC9CB.toInt()
        )
        val idx = (name.hashCode() and 0x7FFFFFFF) % colors.size
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors[idx]
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)

        val initials = name.trim().split(Regex("\\s+"))
            .take(2)
            .mapNotNull { it.firstOrNull()?.uppercaseChar() }
            .joinToString("")
            .ifEmpty { "M" }

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size / 2.3f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val bounds = Rect()
        textPaint.getTextBounds(initials, 0, initials.length, bounds)
        val y = (size / 2f) - bounds.exactCenterY()
        canvas.drawText(initials, size / 2f, y, textPaint)

        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
        return out.toByteArray()
    }
}
