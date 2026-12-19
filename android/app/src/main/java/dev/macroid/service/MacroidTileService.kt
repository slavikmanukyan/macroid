package dev.macroid.service

/**
 * Manifest-compatible alias for [ClipboardPushTileService]. The skeleton on
 * main registered this class name; keeping it avoids a missing tile if a
 * parallel change still points here.
 */
class MacroidTileService : ClipboardPushTileService()
