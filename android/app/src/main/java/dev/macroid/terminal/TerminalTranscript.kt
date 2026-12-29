package dev.macroid.terminal

import dev.macroid.protocol.MAX_TERMINAL_UI_CHARS
import dev.macroid.protocol.TerminalStatus

/** Consecutive output from one stream. */
data class TerminalChunk(val text: String, val stderr: Boolean = false)

/** One command with what it printed and how it ended. */
data class TerminalBlock(
    val commandId: String,
    val command: String,
    val chunks: List<TerminalChunk> = emptyList(),
    /** A [TerminalStatus] state, or null when the connection dropped before the Mac said. */
    val status: String? = TerminalStatus.RUNNING,
    val exitCode: Int? = null,
    /** An escape sequence or carriage return cut in half by a chunk boundary. */
    val pending: String = "",
) {
    val output: String get() = chunks.joinToString("") { it.text }.trimEnd('\n')
    val size: Int get() = command.length + chunks.sumOf { it.text.length }
}

/** Everything on the terminal screen. Old output is dropped once it holds [maxChars]. */
data class TerminalTranscript(
    val blocks: List<TerminalBlock> = emptyList(),
    private val maxChars: Int = MAX_TERMINAL_UI_CHARS,
) {
    fun begin(commandId: String, command: String): TerminalTranscript =
        copy(blocks = blocks + TerminalBlock(commandId, command)).trimmed()

    fun append(text: String, stderr: Boolean = false): TerminalTranscript {
        val last = blocks.lastOrNull() ?: return this
        return copy(blocks = blocks.dropLast(1) + TerminalText.append(last, text, stderr)).trimmed()
    }

    /** Records how the running command ended. Later statuses do not rewrite a finished command. */
    fun finish(status: String?, exitCode: Int? = null): TerminalTranscript {
        val last = blocks.lastOrNull() ?: return this
        if (last.status != TerminalStatus.RUNNING || status == TerminalStatus.RUNNING) return this
        return copy(blocks = blocks.dropLast(1) + last.copy(status = status, exitCode = exitCode, pending = ""))
    }

    /** Forgets old output but keeps a command that is still running. */
    fun cleared(): TerminalTranscript = copy(
        blocks = blocks.filter { it.status == TerminalStatus.RUNNING }
            .map { it.copy(chunks = emptyList(), pending = "") }
    )

    private fun trimmed(): TerminalTranscript {
        var excess = blocks.sumOf { it.size } - maxChars
        if (excess <= 0) return this
        val kept = ArrayDeque(blocks)
        while (excess > 0 && kept.size > 1) excess -= kept.removeFirst().size
        if (excess > 0) {
            val block = kept.removeFirst()
            val chunks = ArrayDeque(block.chunks)
            while (excess > 0 && chunks.isNotEmpty()) {
                val chunk = chunks.removeFirst()
                if (chunk.text.length > excess) chunks.addFirst(chunk.copy(text = chunk.text.drop(excess)))
                excess -= chunk.text.length
            }
            kept.addFirst(block.copy(chunks = chunks.toList()))
        }
        return copy(blocks = kept.toList())
    }
}

/**
 * The Mac runs commands without a terminal, yet some tools still print colors, redraw a line with a
 * carriage return or overstrike with backspaces. This leaves the text those would have shown.
 */
internal object TerminalText {
    private const val ESC = '\u001B'
    private const val BEL = '\u0007'
    private const val MAX_PENDING = 256

    fun append(block: TerminalBlock, text: String, stderr: Boolean): TerminalBlock {
        val last = block.chunks.lastOrNull()
        val sameStream = last != null && last.stderr == stderr
        val out = StringBuilder(if (sameStream) last!!.text else "")
        val input = if (sameStream || last == null) block.pending + text else text
        val pending = feed(out, input)
        val head = if (sameStream) block.chunks.dropLast(1) else block.chunks
        val chunks = if (out.isEmpty()) head else head + TerminalChunk(out.toString(), stderr)
        return block.copy(chunks = chunks, pending = pending)
    }

    /** Adds the visible part of [input] to [out] and returns a trailing sequence that is not whole yet. */
    private fun feed(out: StringBuilder, input: String): String {
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when {
                c == ESC -> {
                    val end = escapeEnd(input, i)
                    if (end < 0) return if (input.length - i <= MAX_PENDING) input.substring(i) else ""
                    i = end
                    continue
                }
                c == '\r' -> {
                    if (i + 1 == input.length) return "\r"
                    if (input[i + 1] != '\n') out.setLength(out.lastIndexOf("\n") + 1)
                }
                c == '\b' -> if (out.isNotEmpty() && out.last() != '\n') out.setLength(out.length - 1)
                c == '\n' || c == '\t' || !c.isISOControl() -> out.append(c)
            }
            i++
        }
        return ""
    }

    /** Index just past the escape sequence starting at [start], or -1 when it is cut off. */
    private fun escapeEnd(input: String, start: Int): Int {
        val kind = input.getOrNull(start + 1) ?: return -1
        return when (kind) {
            '[' -> {
                val end = (start + 2 until input.length).firstOrNull { input[it] in '@'..'~' } ?: return -1
                end + 1
            }
            ']' -> {
                for (i in start + 2 until input.length) {
                    if (input[i] == BEL) return i + 1
                    if (input[i] == ESC && input.getOrNull(i + 1) == '\\') return i + 2
                }
                -1
            }
            '(', ')' -> if (start + 2 < input.length) start + 3 else -1
            else -> start + 2
        }
    }
}
