package dev.tidebox.app.data.files

import java.io.File
import java.io.IOException

/**
 * Every server-provided id or name that becomes part of a local path goes
 * through here: ids must look like ids, names lose separators and dot-names,
 * and the final path must stay inside the intended base directory.
 */
object LocalPaths {
    private val ID = Regex("^[A-Za-z0-9-]{1,64}$")

    /** True for a UUID-like id (letters, digits, hyphens). */
    fun isSafeId(id: String?): Boolean = id != null && ID.matches(id)

    /** The id itself when safe, else an [IOException] (never used in a path). */
    fun safeId(id: String): String {
        if (!isSafeId(id)) throw IOException("Unexpected item id")
        return id
    }

    /**
     * A file name that is a single, harmless path segment: no separators, no
     * NUL/control characters, never "", "." or "..", at most 200 characters.
     */
    fun safeName(name: String?): String {
        val cleaned = (name ?: "")
            .map { c -> if (c == '/' || c == '\\' || c.code < 0x20 || c.code == 0x7f) '_' else c }
            .joinToString("")
            .trim()
            .take(200)
        return when (cleaned) {
            "", ".", ".." -> "file"
            else -> if (cleaned.all { it == '.' }) "file" else cleaned
        }
    }

    /**
     * [base]/[segments...] after checking the canonical result stays strictly
     * inside [base]. Segments must already be sanitised; this is the last line.
     */
    fun inside(base: File, vararg segments: String): File {
        var f = base
        for (s in segments) f = File(f, s)
        val baseCanon = base.canonicalFile
        val canon = f.canonicalFile
        if (!canon.path.startsWith(baseCanon.path + File.separator)) {
            throw IOException("Path escapes its directory")
        }
        return f
    }

    /** Directory for an item id under [base] (validated id, canonical check). */
    fun itemDir(base: File, id: String): File = inside(base, safeId(id))

    /** File [base]/<id>/<safe name>. */
    fun itemFile(base: File, id: String, name: String?): File = inside(base, safeId(id), safeName(name))
}
