package com.canis.hejje.domain

/**
 * Joins the saved views of two devices, each compared with what both had at the last sync ([base], as text
 * by uuid): whoever changed one is right, the newest edit when both did, and an edit is worth more than a deletion.
 */
class ViewJoin(mine: List<BackupView>, theirs: List<BackupView>, base: Map<String, String>) {
    /** What belongs on GitHub now. */
    val out: List<BackupView>
    /** To add here, or to put in place of what is here. */
    val bring: List<BackupView>
    /** Deleted on the other device: asked about before they go here too. */
    val gone: Map<String, String>
    /** Edited on both: the name, and whether the one from here stayed. */
    val lost: List<Pair<String, Boolean>>

    init {
        val m = mine.associateBy { it.uuid }
        val t = theirs.associateBy { it.uuid }
        val o = ArrayList<BackupView>()
        val b = ArrayList<BackupView>()
        val g = LinkedHashMap<String, String>()
        val l = ArrayList<Pair<String, Boolean>>()
        for (id in m.keys + t.keys) {
            val a = m[id]
            val c = t[id]
            val was = base[id]
            when {
                a != null && c != null -> {
                    val keepMine = when {
                        a == c -> true
                        text(c) == was -> true
                        text(a) == was -> false
                        else -> (a.editedAt > c.editedAt || a.editedAt == c.editedAt && text(a) > text(c)).also { l += (if (it) a else c).name to it }
                    }
                    o += if (keepMine) a else c
                    if (!keepMine) b += c
                }
                a != null -> if (was != null && was == text(a)) g[id] = a.name else o += a
                c != null -> if (was == null || was != text(c)) { o += c; b += c }
            }
        }
        out = o.sortedWith(compareBy({ it.createdAt }, { it.uuid }))
        bring = b
        gone = g
        lost = l
    }

    companion object {
        fun text(v: BackupView): String = HejjeJson.encodeToString(BackupView.serializer(), v)

        /** What to remember: whatever both sides have alike. The rest keeps its old state, so the next run still knows who changed it. */
        fun remember(mine: List<BackupView>, there: List<BackupView>, base: Map<String, String>): Map<String, String> {
            val m = mine.associate { it.uuid to text(it) }
            val t = there.associate { it.uuid to text(it) }
            return (m.keys + t.keys).mapNotNull { id -> (if (m[id] == t[id]) m[id] else base[id])?.let { id to it } }.toMap()
        }
    }
}
