package com.nvtech.motodash

import android.app.Notification
import android.graphics.Bitmap
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class MediaListenerService : NotificationListenerService() {

    companion object {
        var onMediaUpdate: ((title: String, artist: String, art: Bitmap?) -> Unit)? = null
        var currentTitle: String = "Sin reproducción"
        var currentArtist: String = "Abre Spotify para escuchar"
        var currentArt: Bitmap? = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        // Prioriza Spotify, pero también funciona con YouTube Music u otros reproductores
        if (!pkg.contains("spotify") && !pkg.contains("music")) return

        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val artist = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""

        val artBitmap = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            sbn.notification.getLargeIcon()?.loadDrawable(this)?.let { drawable ->
                if (drawable is android.graphics.drawable.BitmapDrawable) drawable.bitmap else null
            }
        } else {
            @Suppress("DEPRECATION")
            extras.getParcelable(Notification.EXTRA_LARGE_ICON)
        }

        currentTitle = title
        currentArtist = artist
        if (artBitmap != null) currentArt = artBitmap

        onMediaUpdate?.invoke(currentTitle, currentArtist, currentArt)
    }
}
