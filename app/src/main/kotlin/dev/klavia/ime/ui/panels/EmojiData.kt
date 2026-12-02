package dev.klavia.ime.ui.panels

object EmojiData {
    /**
     * Minimal fallback emoji list used only before Noto3dEmojiPack finishes its sub-millisecond cold init
     * or inside pure previews/tests without APK assets. Live runtime uses all 1,721 Unicode 18.0 emojis
     * from `assets/emojis/noto3d.kemo`.
     */
    val fallbackEmojis: List<String> = listOf(
        "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂",
        "🙂", "🙃", "😉", "😊", "😇", "🥰", "😍", "🤩",
        "😘", "😋", "😛", "😜", "🤪", "🤔", "🤗", "😎",
        "🥳", "😭", "😡", "🤯", "👍", "👎", "🙏", "❤️",
        "🔥", "✨", "🎉", "💯",
    )
}
