package app.tauri.mediaplayer

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.webkit.WebView
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.tauri.annotation.Command
import app.tauri.annotation.InvokeArg
import app.tauri.annotation.TauriPlugin
import app.tauri.plugin.Invoke
import app.tauri.plugin.JSObject
import app.tauri.plugin.Plugin
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors

@InvokeArg
class LoadAndPlayArgs {
    var id: String = ""
    var url: String? = null
    var title: String = ""
    var subtitle: String? = null
    var artworkUrl: String? = null
    var durationSec: Double? = null
    var speed: Double? = null
    var hasPrev: Boolean? = null
    var hasNext: Boolean? = null
    var chatId: String? = null
    var messageId: String? = null
    var mode: String? = null
}

@InvokeArg
class SeekArgs {
    var positionSec: Double = 0.0
}

@InvokeArg
class SetSpeedArgs {
    var speed: Double = 1.0
}

@InvokeArg
class UpdateMetadataArgs {
    var id: String? = null
    var title: String? = null
    var subtitle: String? = null
    var artworkUrl: String? = null
    var durationSec: Double? = null
    var hasPrev: Boolean? = null
    var hasNext: Boolean? = null
}

@InvokeArg
class SyncStateArgs {
    var id: String? = null
    var isPlaying: Boolean = false
    var positionSec: Double = 0.0
    var durationSec: Double? = null
    var speed: Double? = null
}

@UnstableApi
@TauriPlugin
class MediaPlayerPlugin(private val activity: Activity) : Plugin(activity) {

    private var controllerFuture: ListenableFuture<MediaController>? = null

    override fun load(webView: WebView) {
        super.load(webView)
        MaxMediaSessionService.eventListener = object : MaxMediaSessionService.MediaServiceListener {
            override fun onAction(action: String, positionSec: Double?) {
                val obj = JSObject()
                obj.put("action", action)
                if (positionSec != null) obj.put("positionSec", positionSec)
                trigger("action", obj)
            }

            override fun onProgress(id: String, positionSec: Double, durationSec: Double, isPlaying: Boolean) {
                val obj = JSObject()
                obj.put("id", id)
                obj.put("positionSec", positionSec)
                obj.put("durationSec", durationSec)
                obj.put("isPlaying", isPlaying)
                trigger("progress", obj)
            }

            override fun onEnded(id: String) {
                val obj = JSObject()
                obj.put("id", id)
                trigger("ended", obj)
            }
        }
        handleDeepLinkIntent(activity.intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        val chatId = intent?.getStringExtra(MaxMediaSessionService.EXTRA_CHAT_ID) ?: return
        val messageId = intent.getStringExtra(MaxMediaSessionService.EXTRA_MESSAGE_ID)
        intent.removeExtra(MaxMediaSessionService.EXTRA_CHAT_ID)
        intent.removeExtra(MaxMediaSessionService.EXTRA_MESSAGE_ID)

        val obj = JSObject()
        obj.put("chatId", chatId)
        if (messageId != null) obj.put("messageId", messageId)
        trigger("openMessage", obj)
    }

    private fun ensureServiceAndRun(block: (MaxMediaSessionService) -> Unit) {
        val existing = MaxMediaSessionService.instance
        if (existing != null) {
            block(existing)
            return
        }

        val intent = Intent(activity, MaxMediaSessionService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activity.startForegroundService(intent)
        } else {
            activity.startService(intent)
        }

        val token = SessionToken(activity, ComponentName(activity, MaxMediaSessionService::class.java))
        val future = MediaController.Builder(activity, token).buildAsync()
        controllerFuture = future
        future.addListener({
            MaxMediaSessionService.instance?.let(block)
        }, MoreExecutors.directExecutor())
    }

    @Command
    fun loadAndPlay(invoke: Invoke) {
        val args = invoke.parseArgs(LoadAndPlayArgs::class.java)
        val metadataOnly = args.mode == "metadataOnly"
        ensureServiceAndRun { service ->
            service.loadAndPlay(
                id = args.id,
                url = args.url,
                title = args.title,
                subtitle = args.subtitle,
                artworkUrl = args.artworkUrl,
                durationSec = args.durationSec,
                speed = (args.speed ?: 1.0).toFloat(),
                hasPrev = args.hasPrev ?: false,
                hasNext = args.hasNext ?: false,
                chatId = args.chatId,
                messageId = args.messageId,
                metadataOnly = metadataOnly
            )
        }
        val ret = JSObject()
        ret.put("ok", true)
        invoke.resolve(ret)
    }

    @Command
    fun pause(invoke: Invoke) {
        MaxMediaSessionService.instance?.pausePlayback()
        val ret = JSObject()
        ret.put("ok", true)
        invoke.resolve(ret)
    }

    @Command
    fun resume(invoke: Invoke) {
        MaxMediaSessionService.instance?.resumePlayback()
        val ret = JSObject()
        ret.put("ok", true)
        invoke.resolve(ret)
    }

    @Command
    fun stop(invoke: Invoke) {
        MaxMediaSessionService.instance?.stopPlayback()
        val ret = JSObject()
        ret.put("ok", true)
        invoke.resolve(ret)
    }

    @Command
    fun seek(invoke: Invoke) {
        val args = invoke.parseArgs(SeekArgs::class.java)
        MaxMediaSessionService.instance?.seekToSec(args.positionSec)
        val ret = JSObject()
        ret.put("ok", true)
        invoke.resolve(ret)
    }

    @Command
    fun setSpeed(invoke: Invoke) {
        val args = invoke.parseArgs(SetSpeedArgs::class.java)
        MaxMediaSessionService.instance?.setPlaybackSpeed(args.speed.toFloat())
        val ret = JSObject()
        ret.put("ok", true)
        invoke.resolve(ret)
    }

    @Command
    fun updateMetadata(invoke: Invoke) {
        val args = invoke.parseArgs(UpdateMetadataArgs::class.java)
        MaxMediaSessionService.instance?.updateMetadata(
            id = args.id,
            title = args.title,
            subtitle = args.subtitle,
            artworkUrl = args.artworkUrl,
            hasPrev = args.hasPrev,
            hasNext = args.hasNext
        )
        val ret = JSObject()
        ret.put("ok", true)
        invoke.resolve(ret)
    }

    @Command
    fun syncState(invoke: Invoke) {
        val ret = JSObject()
        ret.put("ok", true)
        invoke.resolve(ret)
    }
}
