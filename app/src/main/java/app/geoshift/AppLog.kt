package app.geoshift

import timber.log.Timber

/** A private tree keeps the same Logcat tag without modifying a host process's Timber forest. */
internal object AppLog : Timber.DebugTree() {
    override fun createStackElementTag(element: StackTraceElement): String = "Geoshift"
}
