package com.walkman.tv.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.walkman.tv.App
import com.walkman.tv.MainActivity

/**
 * Publishes the shared ExoPlayer as a MediaSession so the TV remote / system media controls
 * (play/pause/next/prev) and background audio work. The player itself is owned by
 * [PlaybackController]; this service only wraps it in a session.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        runCatching {
            val player = App.container.playbackController.player
            val sessionActivity = PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            session = MediaSession.Builder(
                this,
                QueueAwarePlayer(player, App.container.playbackController),
            )
                .setSessionActivity(sessionActivity)
                .build()
                .also { addSession(it) }
        }.onFailure {
            android.util.Log.e("PlaybackService", "MediaSession init failed", it)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /**
     * Not sticky: MediaSessionService defaults to START_STICKY, so when the process died with the
     * service started (退出 kills the process) the system recreated it ~2s later, App startup
     * restored the last session as "was playing" and the old song came back with the app closed.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        // Do not release the player here — it is app-owned by PlaybackController.
        session?.release()
        session = null
        running = false
        super.onDestroy()
    }

    companion object {
        /** True while the service instance exists. The system may stop it (idle after a long
         *  pause, task removed…); [PlaybackController] checks this to start it again. */
        @Volatile
        var running = false
            private set
    }
}

/**
 * ExoPlayer only ever holds the current track (URLs are resolved lazily per track), so its
 * timeline has a single item and the session never advertises skip-to-next. System UIs then grey
 * out the "next" button even though [PlaybackController] has a full queue. Report the real queue
 * capabilities and route the commands to the controller.
 */
private class QueueAwarePlayer(
    player: Player,
    private val controller: PlaybackController,
) : ForwardingPlayer(player) {

    private fun hasNext(): Boolean {
        val s = controller.state.value
        if (s.queue.isEmpty()) return false
        return (s.shuffle && s.queue.size > 1) ||
            s.index + 1 < s.queue.size ||
            s.repeatMode != RepeatMode.OFF
    }

    private fun hasPrevious(): Boolean {
        val s = controller.state.value
        if (s.queue.isEmpty()) return false
        return (s.shuffle && s.queue.size > 1) ||
            s.index > 0 ||
            s.repeatMode != RepeatMode.OFF
    }

    override fun getAvailableCommands(): Player.Commands {
        val builder = Player.Commands.Builder().addAll(super.getAvailableCommands())
        if (hasNext()) {
            builder.add(Player.COMMAND_SEEK_TO_NEXT)
            builder.add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        }
        if (hasPrevious()) {
            builder.add(Player.COMMAND_SEEK_TO_PREVIOUS)
            builder.add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        }
        return builder.build()
    }

    override fun hasNextMediaItem(): Boolean = hasNext()

    override fun hasPreviousMediaItem(): Boolean = hasPrevious()

    override fun seekToNext(): Unit = controller.next()

    override fun seekToNextMediaItem(): Unit = controller.next()

    override fun seekToPrevious(): Unit {
        if (hasPrevious()) controller.prev() else super.seekToPrevious()
    }

    override fun seekToPreviousMediaItem(): Unit {
        if (hasPrevious()) controller.prev()
    }
}
