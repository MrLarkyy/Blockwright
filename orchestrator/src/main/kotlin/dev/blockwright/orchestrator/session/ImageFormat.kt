package dev.blockwright.orchestrator.session

/** The image encodings a screenshot can be answered in. */
enum class ImageFormat(val wire: String, val contentType: String) {
    PNG("png", "image/png"),
    WEBP("webp", "image/webp"),
    ;

    companion object {
        /** The format named [name] (png when absent); an unknown name is an [IllegalArgumentException]. */
        fun parse(name: String?): ImageFormat {
            val wanted = name ?: PNG.wire
            return entries.firstOrNull { it.wire == wanted } ?: throw IllegalArgumentException("format must be one of ${entries.joinToString { it.wire }}")
        }
    }
}
