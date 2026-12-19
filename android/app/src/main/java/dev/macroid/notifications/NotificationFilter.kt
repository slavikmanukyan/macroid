package dev.macroid.notifications

/**
 * Drops noise that should never leave the phone: Macroid's own notifications
 * and ongoing / foreground-service posts.
 */
object NotificationFilter {
    fun shouldMirror(snapshot: NotificationSnapshot, ownPackage: String): Boolean {
        if (snapshot.key.isBlank()) return false
        if (snapshot.packageName.isBlank()) return false
        if (isOwnPackage(snapshot.packageName, ownPackage)) return false
        if (snapshot.ongoing || snapshot.foregroundService) return false
        return true
    }

    fun isOwnPackage(packageName: String, ownPackage: String): Boolean {
        if (packageName == ownPackage) return true
        // Debug builds use applicationIdSuffix ".debug".
        if (ownPackage.endsWith(".debug") && packageName == ownPackage.removeSuffix(".debug")) {
            return true
        }
        if (packageName.endsWith(".debug") && ownPackage == packageName.removeSuffix(".debug")) {
            return true
        }
        return false
    }
}
