package com.fastios.keyboard.ime

import com.fastios.keyboard.theme.KeyLayoutStyle

enum class KeyType {
    CHAR,
    SHIFT,
    BACKSPACE,
    SYMBOLS,
    SYMBOLS_MORE,
    ALPHA,
    EMOJI,
    SPACE,
    ENTER
}

enum class ShiftState {
    OFF,
    SHIFTED,
    CAPS_LOCK
}

data class KeySpec(
    val label: String,
    val output: String = label,
    val type: KeyType = KeyType.CHAR,
    val weight: Float = 1f,
    val isNumberRow: Boolean = false
)

enum class LayoutMode {
    ALPHA,
    SYMBOLS_1,
    SYMBOLS_2
}

/**
 * Gboard US Keyboard Layout supporting all 4 selectable KeyLayoutStyles:
 * - CLASSIC (4 rows, 4.0 space, 1.0 punct)
 * - NUMBER_ROW (5 rows with permanent 1-0 number row on top)
 * - WIDE_SPACE (4.6 wide spacebar, 0.7 punct to avoid accidental periods)
 * - SOFT_PILL (4.3 spacebar, 0.85 punct, 11dp soft pill corners)
 */
object GboardUsLayout {

    fun rows(
        mode: LayoutMode,
        shiftState: ShiftState,
        style: KeyLayoutStyle = KeyLayoutStyle.CLASSIC
    ): List<List<KeySpec>> {
        val spaceW = when (style) {
            KeyLayoutStyle.WIDE_SPACE -> 4.6f
            KeyLayoutStyle.SOFT_PILL -> 4.3f
            else -> 4.0f
        }
        val punctW = when (style) {
            KeyLayoutStyle.WIDE_SPACE -> 0.7f
            KeyLayoutStyle.SOFT_PILL -> 0.85f
            else -> 1.0f
        }
        val numRow = if (style == KeyLayoutStyle.NUMBER_ROW && mode == LayoutMode.ALPHA) {
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0").map {
                KeySpec(it, it, KeyType.CHAR, 1f, isNumberRow = true)
            }
        } else null

        return when (mode) {
            LayoutMode.ALPHA -> {
                val upper = shiftState != ShiftState.OFF
                val shiftLabel = when (shiftState) {
                    ShiftState.OFF -> "⇧"
                    ShiftState.SHIFTED -> "⬆"
                    ShiftState.CAPS_LOCK -> "⇪"
                }
                fun k(c: String) = KeySpec(if (upper) c.uppercase() else c, if (upper) c.uppercase() else c)
                buildList {
                    if (numRow != null) add(numRow)
                    add(listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p").map(::k))
                    add(listOf("a", "s", "d", "f", "g", "h", "j", "k", "l").map(::k))
                    add(buildList {
                        add(KeySpec(shiftLabel, "", KeyType.SHIFT, 1.5f))
                        listOf("z", "x", "c", "v", "b", "n", "m").forEach { add(k(it)) }
                        add(KeySpec("⌫", "", KeyType.BACKSPACE, 1.5f))
                    })
                    add(listOf(
                        KeySpec("?123", "", KeyType.SYMBOLS, 1.5f),
                        KeySpec(",", ",", KeyType.CHAR, punctW),
                        KeySpec("☺", "", KeyType.EMOJI, 1.0f),
                        KeySpec("English • ID", " ", KeyType.SPACE, spaceW),
                        KeySpec(".", ".", KeyType.CHAR, punctW),
                        KeySpec("↵", "\n", KeyType.ENTER, 1.5f)
                    ))
                }
            }

            LayoutMode.SYMBOLS_1 -> listOf(
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0").map { KeySpec(it) },
                listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/").map { KeySpec(it) },
                buildList {
                    add(KeySpec("=\\<", "", KeyType.SYMBOLS_MORE, 1.5f))
                    listOf("*", "\"", "'", ":", ";", "!", "?").forEach { add(KeySpec(it)) }
                    add(KeySpec("⌫", "", KeyType.BACKSPACE, 1.5f))
                },
                listOf(
                    KeySpec("ABC", "", KeyType.ALPHA, 1.5f),
                    KeySpec(",", ",", KeyType.CHAR, punctW),
                    KeySpec("☺", "", KeyType.EMOJI, 1.0f),
                    KeySpec("English • ID", " ", KeyType.SPACE, spaceW),
                    KeySpec(".", ".", KeyType.CHAR, punctW),
                    KeySpec("↵", "\n", KeyType.ENTER, 1.5f)
                )
            )

            LayoutMode.SYMBOLS_2 -> listOf(
                listOf("~", "`", "|", "•", "√", "π", "÷", "×", "§", "Δ").map { KeySpec(it) },
                listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\").map { KeySpec(it) },
                buildList {
                    add(KeySpec("?123", "", KeyType.SYMBOLS, 1.5f))
                    listOf("%", "©", "®", "™", "✓", "[", "]").forEach { add(KeySpec(it)) }
                    add(KeySpec("⌫", "", KeyType.BACKSPACE, 1.5f))
                },
                listOf(
                    KeySpec("ABC", "", KeyType.ALPHA, 1.5f),
                    KeySpec("<", "<", KeyType.CHAR, punctW),
                    KeySpec("☺", "", KeyType.EMOJI, 1.0f),
                    KeySpec("English • ID", " ", KeyType.SPACE, spaceW),
                    KeySpec(">", ">", KeyType.CHAR, punctW),
                    KeySpec("↵", "\n", KeyType.ENTER, 1.5f)
                )
            )
        }
    }
}
