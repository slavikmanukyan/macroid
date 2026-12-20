package dev.macroid.terminal

object TerminalCommandMatch {
    fun applies(messageCommandId: String?, currentCommandId: String?): Boolean {
        if (messageCommandId.isNullOrEmpty()) return true
        return messageCommandId == currentCommandId
    }
}
