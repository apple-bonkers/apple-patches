package app.applepatches.patches.applemusic

import app.morphe.patcher.PackageMetadata
import java.io.File
import java.util.Properties
import java.util.WeakHashMap

// Both contexts share the same identity-based metadata object in Patcher 2.1.
// Weak keys also release aborted runs which never reach resource finalization.
internal object AppliedPatches {
    private val sessions = WeakHashMap<PackageMetadata, MutableSet<String>>()

    @Synchronized fun start(session: PackageMetadata) {
        sessions[session] = sortedSetOf()
    }

    @Synchronized fun record(session: PackageMetadata, name: String) {
        sessions[session]?.add(name)
    }

    @Synchronized fun write(session: PackageMetadata, destination: File) {
        try {
            val info = Properties()
            checkNotNull(javaClass.getResourceAsStream("/applemusic/settings/build-info.properties"))
                .bufferedReader().use { info.load(it) }
            val version = quote(info.getProperty("patchVersion"))
            val commit = quote(info.getProperty("gitCommit"))
            val names = sessions[session].orEmpty().joinToString(transform = ::quote)
            destination.parentFile.mkdirs()
            destination.writeText("""{"patchVersion":$version,"gitCommit":$commit,"appliedPatches":[$names]}""")
        } finally {
            sessions.remove(session)
        }
    }

    private fun quote(value: String) = buildString {
        append('"')
        for (c in value) when {
            c == '"' || c == '\\' -> append('\\').append(c)
            c < ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
        append('"')
    }
}
