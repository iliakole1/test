package com.iliakole.foldkeys.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import java.io.File

/**
 * A playable SFZ, either bundled in the APK or imported by the user.
 * `category`, `reverb` and `reverbTime` come from an optional header line,
 * `// foldkeys: category=Mellotron reverb=330 revtime=560`.
 */
data class RomProgram(
    val name: String,
    val path: String,
    val bundled: Boolean,
    val category: String = "Rompler",
    val reverb: Int? = null,
    val reverbTime: Int? = null,
)

private val META = Regex("""//\s*foldkeys:(.*)""")

/** Reads the `// foldkeys:` line from the first lines of an SFZ. */
private fun withMeta(p: RomProgram, head: String): RomProgram {
    val line = META.find(head)?.groupValues?.get(1) ?: return p
    val kv = line.trim().split(Regex("\\s+")).mapNotNull { it.split('=').takeIf { x -> x.size == 2 }?.let { x -> x[0] to x[1] } }.toMap()
    return p.copy(
        category = kv["category"]?.replace('_', ' ') ?: p.category,
        reverb = kv["reverb"]?.toIntOrNull(),
        reverbTime = kv["revtime"]?.toIntOrNull(),
    )
}

/**
 * Finds Rompler programs and imports user content.
 *
 *  - Bundled packs: assets/roms/<pack>/<name>.sfz  → path "asset:roms/…"
 *  - User packs:    filesDir/roms/<pack>/…/<name>.sfz (copied in from a folder
 *                   the user picks, samples and all, so paths inside the SFZ
 *                   keep working).
 *  - User samples:  filesDir/samples/<name>.wav
 */
class RomLibrary(private val context: Context) {
    private val userRoms = File(context.filesDir, "roms")
    private val userSamples = File(context.filesDir, "samples")

    fun scan(): List<RomProgram> {
        val out = mutableListOf<RomProgram>()
        val assets = context.assets
        assets.list("roms")?.sorted()?.forEach { pack ->
            assets.list("roms/$pack")?.filter { it.endsWith(".sfz", ignoreCase = true) }?.forEach { sfz ->
                val head = runCatching {
                    assets.open("roms/$pack/$sfz").bufferedReader().use { r -> buildString { repeat(4) { r.readLine()?.let { l -> append(l).append('\n') } } } }
                }.getOrDefault("")
                out += withMeta(RomProgram(pretty(sfz), "asset:roms/$pack/$sfz", bundled = true), head)
            }
        }
        if (userRoms.isDirectory) {
            userRoms.walkTopDown()
                .filter { it.isFile && it.extension.equals("sfz", ignoreCase = true) }
                .sortedBy { it.path }
                .forEach { f ->
                    val head = runCatching { f.bufferedReader().use { r -> buildString { repeat(4) { r.readLine()?.let { l -> append(l).append('\n') } } } } }.getOrDefault("")
                    out += withMeta(RomProgram(pretty(f.name), f.absolutePath, bundled = false), head)
                }
        }
        return out
    }

    /** Copies a picked folder tree into the library; returns the new programs. */
    fun importFolder(tree: Uri): List<RomProgram> {
        val root = DocumentFile.fromTreeUri(context, tree) ?: return emptyList()
        val dest = File(userRoms, safeName(root.name ?: "pack")).apply { mkdirs() }
        copyTree(root, dest)
        return dest.walkTopDown()
            .filter { it.isFile && it.extension.equals("sfz", ignoreCase = true) }
            .map { RomProgram(pretty(it.name), it.absolutePath, bundled = false) }
            .toList()
    }

    private fun copyTree(dir: DocumentFile, dest: File) {
        for (child in dir.listFiles()) {
            val name = child.name ?: continue
            if (child.isDirectory) {
                copyTree(child, File(dest, name).apply { mkdirs() })
            } else if (name.substringAfterLast('.').lowercase() in setOf("sfz", "wav", "txt")) {
                context.contentResolver.openInputStream(child.uri)?.use { input ->
                    File(dest, name).outputStream().use { input.copyTo(it) }
                }
            }
        }
    }

    /** Copies one picked audio file into app storage, where native code can open it. */
    fun importSample(uri: Uri): File? {
        userSamples.mkdirs()
        var name = "sample.wav"
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) name = c.getString(0) ?: name
        }
        val file = File(userSamples, safeName(name))
        val ok = context.contentResolver.openInputStream(uri)?.use { input ->
            file.outputStream().use { input.copyTo(it) }
            true
        } ?: false
        return if (ok) file else null
    }

    private fun pretty(fileName: String) =
        fileName.substringBeforeLast('.').replace('-', ' ').replace('_', ' ')
            .replaceFirstChar { it.uppercase() }

    private fun safeName(s: String) = s.replace(Regex("[^A-Za-z0-9 ._-]"), "_")
}
