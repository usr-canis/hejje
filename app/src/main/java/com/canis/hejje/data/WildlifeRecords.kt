package com.canis.hejje.data

import com.canis.hejje.domain.Wildlife
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * Animals people recorded, from iNaturalist and GBIF (free, no key), kept on the phone once asked for.
 * Only a square some 22 km across and three months of the year are sent. Records without a licence to
 * use them, without a date or without a good enough place are left out.
 */
class WildlifeRecords(
    private val http: OkHttpClient, private val dir: File,
    private val inat: String = "https://api.inaturalist.org/v2/observations", private val gbif: String = "https://api.gbif.org/v1/occurrence/search",
    private val waitMs: Long = 1_100,
) {
    private val gate = Mutex()
    private var last = 0L
    private val json = Json { ignoreUnknownKeys = true }

    private fun file(c: Wildlife.Cell, month: Int) = File(dir, "${c.row}_${c.col}-$month.json")

    /** The records of square [c] around [month]; null when they cannot be had now. */
    suspend fun of(c: Wildlife.Cell, month: Int): List<Wildlife.Record>? = withContext(Dispatchers.IO) {
        val f = file(c, month)
        runCatching { json.decodeFromString(ListSerializer(Wildlife.Record.serializer()), f.readText()) }.getOrNull()?.let { return@withContext it }
        try {
            val out = fromInat(c, month, "Mammalia,Reptilia", 2) + fromInat(c, month, "Aves", 1) + fromGbif(c, month)
            dir.mkdirs()
            val tmp = File.createTempFile("wild", ".tmp", dir)
            tmp.writeText(json.encodeToString(ListSerializer(Wildlife.Record.serializer()), out))
            tmp.renameTo(f)
            out
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    fun clear() { dir.listFiles()?.forEach { it.delete() } }

    private fun n(v: Double) = String.format(Locale.US, "%.1f", v)

    private suspend fun fromInat(c: Wildlife.Cell, month: Int, groups: String, pages: Int): List<Wildlife.Record> {
        val out = ArrayList<Wildlife.Record>()
        for (page in 1..pages) {
            val url = inat.toHttpUrl().newBuilder()
                .addQueryParameter("quality_grade", "research").addQueryParameter("captive", "false").addQueryParameter("iconic_taxa", groups)
                .addQueryParameter("swlat", n(c.south)).addQueryParameter("swlng", n(c.west)).addQueryParameter("nelat", n(c.north)).addQueryParameter("nelng", n(c.east))
                .addQueryParameter("month", Wildlife.months(month).joinToString(",")).addQueryParameter("per_page", "$PAGE").addQueryParameter("page", "$page")
                .addQueryParameter("fields", FIELDS).build()
            val body = get(url)
            val list = body["results"]?.jsonArray ?: throw IOException("No results")
            list.mapNotNullTo(out) { inatRecord(it.jsonObject) }
            if (list.size < PAGE) break
        }
        return out
    }

    private suspend fun fromGbif(c: Wildlife.Cell, month: Int): List<Wildlife.Record> {
        val url = gbif.toHttpUrl().newBuilder()
            .addQueryParameter("decimalLatitude", n(c.south) + "," + n(c.north)).addQueryParameter("decimalLongitude", n(c.west) + "," + n(c.east))
            .addQueryParameter("classKey", "359").addQueryParameter("hasGeospatialIssue", "false").addQueryParameter("coordinateUncertaintyInMeters", "0,$ACCURATE_M")
            .addQueryParameter("occurrenceStatus", "PRESENT").addQueryParameter("limit", "$PAGE")
            .apply { Wildlife.months(month).forEach { addQueryParameter("month", "$it") } }.build()
        return get(url)["results"]?.jsonArray.orEmpty().mapNotNull { gbifRecord(it.jsonObject) }
    }

    /** One request at a time, about a second apart, as both services ask of apps. */
    private suspend fun get(url: okhttp3.HttpUrl): JsonObject = gate.withLock {
        val wait = last + waitMs - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        last = System.currentTimeMillis()
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            json.parseToJsonElement(r.body!!.string()).jsonObject
        }
    }

    internal companion object {
        const val PAGE = 200
        const val ACCURATE_M = 1_000
        private const val FIELDS = "(location:!t,public_positional_accuracy:!t,obscured:!t,license_code:!t,observed_on:!t,taxon:(name:!t,preferred_common_name:!t,iconic_taxon_name:!t))"
        /** iNaturalist's records in GBIF: already had from iNaturalist itself. */
        private const val INAT_IN_GBIF = "50c9509d-22c7-4a22-a47d-8c48425ef4a7"

        private fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull

        /** Genus and species, without the subspecies; null when only the genus or less is known. */
        private fun species(name: String?): String? = name?.split(' ')?.takeIf { it.size >= 2 && it[1].firstOrNull()?.isLowerCase() == true }?.take(2)?.joinToString(" ")?.takeUnless(Wildlife::domestic)

        fun inatRecord(o: JsonObject): Wildlife.Record? {
            val taxon = o["taxon"] as? JsonObject ?: return null
            val full = taxon.text("name")
            val sci = species(full) ?: return null
            if (o.text("license_code") == null) return null
            val (lat, lon) = o.text("location")?.split(',')?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 2 } ?: return null
            val year = o.text("observed_on")?.take(4)?.toIntOrNull() ?: return null
            val hidden = o["obscured"]?.jsonPrimitive?.booleanOrNull == true
            val accuracy = o["public_positional_accuracy"]?.let { (it as? JsonPrimitive)?.doubleOrNull }
            if (!hidden && (accuracy == null || accuracy > ACCURATE_M)) return null
            val group = when (taxon.text("iconic_taxon_name")) { "Aves" -> 'A'; "Reptilia" -> 'R'; else -> 'M' }
            // A subspecies' own name ("Mainland Asian Elephant") is not the animal's.
            return Wildlife.Record(if (full == sci) taxon.text("preferred_common_name") ?: sci else sci, sci, group, lat, lon, hidden, year)
        }

        fun gbifRecord(o: JsonObject): Wildlife.Record? {
            if (o.text("datasetKey") == INAT_IN_GBIF || o.text("license")?.startsWith("http") != true) return null
            if (o.text("basisOfRecord") in listOf("FOSSIL_SPECIMEN", "LIVING_SPECIMEN")) return null
            val sci = species(o.text("species")) ?: return null
            val lat = o["decimalLatitude"]?.jsonPrimitive?.doubleOrNull ?: return null
            val lon = o["decimalLongitude"]?.jsonPrimitive?.doubleOrNull ?: return null
            val accuracy = o["coordinateUncertaintyInMeters"]?.jsonPrimitive?.doubleOrNull ?: return null
            val year = o["year"]?.jsonPrimitive?.doubleOrNull?.toInt() ?: return null
            if (accuracy > ACCURATE_M) return null
            // Blurred by whoever published it: treated as a hidden place.
            val hidden = o.text("dataGeneralizations") != null || o.text("informationWithheld") != null
            return Wildlife.Record(sci, sci, 'M', lat, lon, hidden, year)
        }

        private fun JsonArray?.orEmpty() = this ?: JsonArray(emptyList())
    }
}
