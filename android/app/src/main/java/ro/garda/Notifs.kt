package ro.garda

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** O notificare scurtă, ca s-o arătăm sub numele aplicației în listă. */
class NotifItem(val key: String, val title: String, val text: String, val intent: PendingIntent?, val time: Long)

/**
 * Notificările și muzica, comune pentru launcher. Le primim prin [GardaNotificationListener]
 * (Android cere permisiunea „Acces la notificări”, dată o singură dată).
 */
object Notifs {
    /** pachet -> notificări (cele mai noi primele) */
    @Volatile var byPackage: Map<String, List<NotifItem>> = emptyMap()
        private set

    @Volatile var media: MediaController? = null
        private set

    private val listeners = mutableListOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun changed() { main.post { listeners.toList().forEach { it() } } }

    fun hasAccess(ctx: Context): Boolean {
        val s = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
        return s.contains(ComponentName(ctx, GardaNotificationListener::class.java).flattenToString())
    }

    fun accessIntent() = android.content.Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)

    internal fun update(all: Array<StatusBarNotification>?) {
        val m = HashMap<String, MutableList<NotifItem>>()
        for (sbn in all.orEmpty()) {
            val n = sbn.notification
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
            if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) continue // muzică, descărcări etc.
            // notificările playerelor (și pe pauză): muzica are butonul și cardul ei
            if (n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) || n.category == Notification.CATEGORY_TRANSPORT) continue
            val ex = n.extras
            val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
            if (title.isBlank() && text.isBlank()) continue
            m.getOrPut(sbn.packageName) { mutableListOf() } += NotifItem(sbn.key, title, text, n.contentIntent, sbn.postTime)
        }
        byPackage = m.mapValues { (_, v) -> v.sortedByDescending { it.time } }
        changed()
    }

    // ------------------------------------------------------------ muzică

    private var mediaManager: MediaSessionManager? = null
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { pickMedia(it) }
    private val mediaCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = changed()
        override fun onMetadataChanged(metadata: MediaMetadata?) = changed()
        override fun onSessionDestroyed() { media = null; changed() }
    }

    fun startMedia(ctx: Context) {
        if (mediaManager != null || !hasAccess(ctx)) return
        val mm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val cn = ComponentName(ctx, GardaNotificationListener::class.java)
        runCatching {
            mm.addOnActiveSessionsChangedListener(sessionsListener, cn, main)
            mediaManager = mm
            pickMedia(mm.getActiveSessions(cn))
        }
    }

    private fun pickMedia(list: List<MediaController>?) {
        media?.unregisterCallback(mediaCallback)
        // întâi sesiunea care cântă, altfel prima
        val c = list.orEmpty().firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.orEmpty().firstOrNull()
        media = c
        c?.registerCallback(mediaCallback, main)
        changed()
    }

    class MediaInfo(val title: String, val artist: String, val art: Bitmap?, val playing: Boolean, val app: String)

    fun mediaInfo(): MediaInfo? {
        val c = media ?: return null
        val md = c.metadata
        // unele aplicații (YouTube, browsere) nu dau titlu imediat: sesiunea contează oricum
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: ""
        if (md == null && c.playbackState == null) return null
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        val art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        return MediaInfo(title, artist, art, c.playbackState?.state == PlaybackState.STATE_PLAYING, c.packageName)
    }
}

/** Serviciul prin care Android ne dă notificările și sesiunile media. */
class GardaNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        Notifs.update(runCatching { activeNotifications }.getOrNull())
        Notifs.startMedia(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = Notifs.update(runCatching { activeNotifications }.getOrNull())
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = Notifs.update(runCatching { activeNotifications }.getOrNull())
}
