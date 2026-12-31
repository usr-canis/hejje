package com.canis.hejje.domain

/** The check engine light ([lamp]) and the fault [codes] that were there on a drive and not on the one before it. */
data class NewFault(val lamp: Boolean, val codes: List<String>) {
    class Read(val lamp: Boolean, val codes: List<String>)

    companion object {
        /** [before] null: no earlier drive on which it was read. */
        fun of(now: Read, before: Read?): NewFault? {
            val codes = now.codes - before?.codes.orEmpty().toSet()
            val lamp = now.lamp && before?.lamp != true
            return if (lamp || codes.isNotEmpty()) NewFault(lamp, codes.ifEmpty { if (lamp) now.codes else codes }) else null
        }
    }
}
