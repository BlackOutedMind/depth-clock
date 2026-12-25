package com.halo.companion.island

/** Passes what the notification listener sees to the island. Main thread only. */
object LiveHub {
    private val notifications = LinkedHashMap<String, Live>()
    private var media = emptyList<Live>()
    private val hidden = HashSet<String>()

    var onChange: () -> Unit = {}

    fun current(): List<Live> = arrange(notifications.values + media, hidden)

    fun put(live: Live) {
        notifications[live.key] = live
        onChange()
    }

    fun remove(key: String) {
        hidden -= key
        if (notifications.remove(key) != null) onChange()
    }

    fun setMedia(sessions: List<Live>) {
        media = sessions
        hidden.removeAll { key -> key.startsWith("media:") && sessions.none { it.key == key } }
        onChange()
    }

    /** Swiped away: stays hidden until the app removes it. */
    fun hide(key: String) {
        hidden += key
        onChange()
    }

    fun clear() {
        notifications.clear()
        media = emptyList()
        hidden.clear()
        onChange()
    }
}
