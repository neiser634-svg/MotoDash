package com.nvtech.motodash

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class MediaListenerService : NotificationListenerService() {

    companion object {
        var onMediaUpdate: ((title: String, artist: String, art: Bitmap?) -> Unit)? = null
        var currentTitle: String = "Sin reproducción"
        var currentArtist: String = "Toca Play para iniciar"
        var currentArt: Bitmap? = null
        var instance: MediaListenerService? = null

        fun refreshNow(context: Context) {
            instance?.readFromActiveSessions(context)
        }
    }

    private var activeController: MediaController? = null

    private val mediaCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            updateFromMetadata(metadata)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        readFromActiveSessions(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (!pkg.contains("spotify") && !pkg.contains("music") && !pkg.contains("youtube")) return

        val extras = sbn.notification.extras
        val token = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(
                Notification.EXTRA_MEDIA_SESSION,
                android.media.session.MediaSession.Token::class.java
            )
        } else {
            @Suppress("DEPRECATION")
            extras.getParcelable(Notification.EXTRA_MEDIA_SESSION)
        }

        if (token != null) {
            attachController(MediaController(this, token))
        } else {
            readFromActiveSessions(this)
        }
    }

    private fun readFromActiveSessions(context: Context) {
        try {
            val mgr = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val component = ComponentName(context, MediaListenerService::class.java)
            val controllers = mgr.getActiveSessions(component)
            if (controllers.isNotEmpty()) {
                val spotify = controllers.firstOrNull { it.packageName.contains("spotify") } ?: controllers[0]
                attachController(spotify)
            }
        } catch (_: SecurityException) {
            // Permiso de acceso a notificaciones aún no concedido
        }
    }

    private fun attachController(controller: MediaController) {
        if (activeController?.sessionToken != controller.sessionToken) {
            activeController?.unregisterCallback(mediaCallback)
            activeController = controller
            activeController?.registerCallback(mediaCallback)
        }
        updateFromMetadata(controller.metadata)
    }

    private fun updateFromMetadata(metadata: MediaMetadata?) {
        if (metadata == null) return
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return
        val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: ""
        val art = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

        currentTitle = title
        currentArtist = artist
        if (art != null) currentArt = art
        onMediaUpdate?.invoke(currentTitle, currentArtist, currentArt)
    }

    override fun onDestroy() {
        super.onDestroy()
        activeController?.unregisterCallback(mediaCallback)
        if (instance == this) instance = null
    }
}
