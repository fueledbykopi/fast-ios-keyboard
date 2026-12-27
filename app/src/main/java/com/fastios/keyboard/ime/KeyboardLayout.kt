package com.fastios.keyboard.ime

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

data class KeySpec(
    val label: String,
    val output: String = label,
    val type: KeyType = KeyType.CHAR,
    val weight: Float = 1f
)

enum class LayoutMode {
    ALPHA,
    SYMBOLS_1,
    SYMBOLS_2
}

/**
 * Exact Gboard US Keyboard Layout:
 * Row 1: q w e r t y u i o p
 * Row 2: a s d f g h j k l (centered)
 * Row 3: Shift z x c v b n m Backspace
 * Row 4: ?123  ,  Emoji  [ Space ]  .  Enter
 */
object GboardUsLayout {

    fun rows(mode: LayoutMode, shifted: Boolean): List<List<KeySpec>> = when (mode) {
        LayoutMode.ALPHA -> {
            fun k(c: String) = KeySpec(if (shifted) c.uppercase() else c, if (shifted) c.uppercase() else c)
            listOf(
                listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p").map(::k),
                listOf("a", "s", "d", "f", "g", "h", "j", "k", "l").map(::k),
                buildList {
                    add(KeySpec(if (shifted) "⬆" else "⇧", "", KeyType.SHIFT, 1.48f))
                    listOf("z", "x", "c", "v", "b", "n", "m").forEach { add(k(it)) }
                    add(KeySpec("⌫", "", KeyType.BACKSPACE, 1.48f))
                },
                listOf(
                    KeySpec("?123", "", KeyType.SYMBOLS, 1.45f),
                    KeySpec(",", ",", KeyType.CHAR, 1.0f),
                    KeySpec("☺", "", KeyType.EMOJI, 1.0f),
                    KeySpec("English • ID", " ", KeyType.SPACE, 4.1f),
                    KeySpec(".", ".", KeyType.CHAR, 1.0f),
                    KeySpec("↵", "\n", KeyType.ENTER, 1.45f)
                )
            )
        }

        LayoutMode.SYMBOLS_1 -> listOf(
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0").map { KeySpec(it) },
            listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/").map { KeySpec(it) },
            buildList {
                add(KeySpec("=\\<", "", KeyType.SYMBOLS_MORE, 1.48f))
                listOf("*", "\"", "'", ":", ";", "!", "?").forEach { add(KeySpec(it)) }
                add(KeySpec("⌫", "", KeyType.BACKSPACE, 1.48f))
            },
            listOf(
                KeySpec("ABC", "", KeyType.ALPHA, 1.45f),
                KeySpec(",", ",", KeyType.CHAR, 1.0f),
                KeySpec("☺", "", KeyType.EMOJI, 1.0f),
                KeySpec("English • ID", " ", KeyType.SPACE, 4.1f),
                KeySpec(".", ".", KeyType.CHAR, 1.0f),
                KeySpec("↵", "\n", KeyType.ENTER, 1.45f)
            )
        )

        LayoutMode.SYMBOLS_2 -> listOf(
            listOf("~", "`", "|", "•", "√", "π", "÷", "×", "§", "Δ").map { KeySpec(it) },
            listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\").map { KeySpec(it) },
            buildList {
                add(KeySpec("?123", "", KeyType.SYMBOLS, 1.48f))
                listOf("%", "©", "®", "™", "✓", "[", "]").forEach { add(KeySpec(it)) }
                add(KeySpec("⌫", "", KeyType.BACKSPACE, 1.48f))
            },
            listOf(
                KeySpec("ABC", "", KeyType.ALPHA, 1.45f),
                KeySpec("<", "<", KeyType.CHAR, 1.0f),
                KeySpec("☺", "", KeyType.EMOJI, 1.0f),
                KeySpec("English • ID", " ", KeyType.SPACE, 4.1f),
                KeySpec(">", ">", KeyType.CHAR, 1.0f),
                KeySpec("↵", "\n", KeyType.ENTER, 1.45f)
            )
        )
    }
}
