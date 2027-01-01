package app.applepatches.patches.applemusic

import app.morphe.patcher.PackageMetadata
import app.morphe.patcher.patch.ResourcePatchContext
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.dexbacked.DexBackedClassDef
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import java.util.WeakHashMap

/**
 * Zero-allocation DEX section pre-filters for full-APK `classDefForEach` scans.
 *
 * In the Android DEX specification both `string_ids` and `type_ids` are strictly
 * sorted in UTF-16 code-point order, so checking whether an unmutated
 * [DexBackedDexFile] shard can possibly reference an ASCII type descriptor or
 * identifier is an O(log N) binary search with negligible memory overhead.
 * Non-[DexBackedClassDef] classes (e.g. classes mutated by an earlier patch or
 * loaded from extensions) always return `true` so no match can ever be missed.
 */
internal object DexIndex {
    private val typeCache = WeakHashMap<DexBackedDexFile, HashMap<String, Boolean>>()
    private val stringCache = WeakHashMap<DexBackedDexFile, HashMap<String, Boolean>>()

    fun mayContainType(classDef: ClassDef, descriptor: String): Boolean {
        val dexFile = (classDef as? DexBackedClassDef)?.dexFile ?: return true
        return containsCached(typeCache, dexFile, dexFile.typeSection, descriptor)
    }

    fun mayContainAnyType(classDef: ClassDef, vararg descriptors: String): Boolean {
        val dexFile = (classDef as? DexBackedClassDef)?.dexFile ?: return true
        val section = dexFile.typeSection
        for (descriptor in descriptors) {
            if (containsCached(typeCache, dexFile, section, descriptor)) return true
        }
        return false
    }

    fun mayContainString(classDef: ClassDef, value: String): Boolean {
        val dexFile = (classDef as? DexBackedClassDef)?.dexFile ?: return true
        return containsCached(stringCache, dexFile, dexFile.stringSection, value)
    }

    fun mayContainAnyString(classDef: ClassDef, vararg values: String): Boolean {
        val dexFile = (classDef as? DexBackedClassDef)?.dexFile ?: return true
        val section = dexFile.stringSection
        for (value in values) {
            if (containsCached(stringCache, dexFile, section, value)) return true
        }
        return false
    }

    @Synchronized
    private fun containsCached(
        cache: WeakHashMap<DexBackedDexFile, HashMap<String, Boolean>>,
        dexFile: DexBackedDexFile,
        section: List<String>,
        target: String,
    ): Boolean {
        if (target.isEmpty() || !isPureAscii(target)) return true
        val map = cache.getOrPut(dexFile) { HashMap() }
        return map.getOrPut(target) { binarySearchAscii(section, target) }
    }

    private fun isPureAscii(value: String): Boolean {
        for (i in value.indices) {
            val ch = value[i].code
            if (ch == 0 || ch >= 0x80) return false
        }
        return true
    }

    private fun binarySearchAscii(section: List<String>, target: String): Boolean {
        var lo = 0
        var hi = section.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = section[mid].compareTo(target)
            when {
                cmp < 0 -> lo = mid + 1
                cmp > 0 -> hi = mid - 1
                else -> return true
            }
        }
        return false
    }
}

/**
 * Batches XML resource merges (such as `res/values/strings.xml` and
 * `res/values-ja/strings.xml`) so each large target XML file is parsed,
 * normalized, and serialized once per patching session instead of once per patch.
 */
internal object ResourceBatcher {
    private data class XmlMerge(val resourcePath: String, val tagName: String)

    private class Pending {
        val xmlMerges = LinkedHashMap<String, MutableList<XmlMerge>>()
        val stringEntries = LinkedHashMap<String, MutableList<Pair<String, String>>>()
    }

    private val sessions = WeakHashMap<PackageMetadata, Pending>()

    @Synchronized
    fun enqueueXml(
        session: PackageMetadata,
        targetPath: String,
        resourcePath: String,
        tagName: String = "string",
    ) {
        val pending = sessions.getOrPut(session) { Pending() }
        pending.xmlMerges.getOrPut(targetPath) { mutableListOf() }.add(XmlMerge(resourcePath, tagName))
    }

    @Synchronized
    fun enqueueStrings(
        session: PackageMetadata,
        targetPath: String,
        items: List<Pair<String, String>>,
    ) {
        if (items.isEmpty()) return
        val pending = sessions.getOrPut(session) { Pending() }
        pending.stringEntries.getOrPut(targetPath) { mutableListOf() }.addAll(items)
    }

    fun flush(context: ResourcePatchContext) {
        val pending = synchronized(this) { sessions.remove(context.packageMetadata) } ?: return
        val allPaths = LinkedHashSet<String>()
        allPaths.addAll(pending.xmlMerges.keys)
        allPaths.addAll(pending.stringEntries.keys)

        for (targetPath in allPaths) {
            val merges = pending.xmlMerges[targetPath].orEmpty()
            val strings = pending.stringEntries[targetPath].orEmpty()
            if (merges.isEmpty() && strings.isEmpty()) continue
            context.document(targetPath).use { target ->
                val root = target.documentElement
                for (merge in merges) {
                    checkNotNull(ResourceBatcher::class.java.getResourceAsStream(merge.resourcePath)) {
                        "Missing bundled resource XML ${merge.resourcePath}"
                    }.use { input ->
                        context.document(input).use { source ->
                            val entries = source.getElementsByTagName(merge.tagName)
                            for (index in 0 until entries.length) {
                                root.appendChild(target.importNode(entries.item(index), true))
                            }
                        }
                    }
                }
                for ((name, value) in strings) {
                    val elem = target.createElement("string")
                    elem.setAttribute("name", name)
                    elem.textContent = value
                    root.appendChild(elem)
                }
            }
        }
    }
}

internal val batchedResourcesFinalizer = resourcePatch {
    execute {
    }
    finalize {
        ResourceBatcher.flush(this)
    }
}
