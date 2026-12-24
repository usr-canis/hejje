package com.canis.hejje.ui.analyse

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.canis.hejje.AppContainer
import com.canis.hejje.data.QueryError
import com.canis.hejje.data.QueryResult
import com.canis.hejje.data.db.SavedViewEntity
import com.canis.hejje.data.db.TripWithTags
import com.canis.hejje.domain.AnalyseSql
import com.canis.hejje.domain.AnalyseView
import com.canis.hejje.domain.DriveFacts
import com.canis.hejje.domain.QueryText
import com.canis.hejje.domain.SavedView
import com.canis.hejje.domain.Spot
import com.canis.hejje.domain.SqlEdits
import com.canis.hejje.domain.SqlSpot
import com.canis.hejje.domain.SqlTrips
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What is known of the trips, for what the page adds around a query's answer. */
data class AnalyseState(
    val loading: Boolean = true,
    /** Trips still to be read, on the first visit. */
    val done: Int = 0,
    val of: Int = 0,
    val facts: List<DriveFacts> = emptyList(),
    val trips: Map<Long, TripWithTags> = emptyMap(),
    /** Trips whose recording could not be read. */
    val unread: Int = 0,
)

/** One question of the chat. */
class Asked(val id: Long, val sql: String)

sealed interface QueryState {
    data object Running : QueryState
    /** Stopped by the person. */
    data object Stopped : QueryState
    class Done(val sql: String, val result: QueryResult) : QueryState
    class Failed(val sql: String, val error: QueryError) : QueryState
}

/** The trips each row of [of] was made from. */
class RowTrips(val of: QueryState.Done, val ids: List<List<Long>>)

/** A pinned query and its text; null: it needs a newer Hejje. */
class Pinned(val e: SavedViewEntity, val sql: String?)

/** Shared by Ask Engine, its maps and what is pinned: they are one place to the person. */
class AnalyseViewModel(private val container: AppContainer, private val kept: SavedStateHandle, start: AnalyseView) : ViewModel() {
    /** The query being written. */
    val sql: StateFlow<String> = kept.getStateFlow(SQL, "")

    /** Undo and redo last as long as the page does, also over a visit to a trip. */
    val edits = SqlEdits()

    /** Raised when the text was replaced by a tap, not by typing. */
    val placed: StateFlow<Int> = kept.getStateFlow(PLACED, 0)

    /** The time and vehicle chosen in Insights, as a query to begin with. */
    val beginning: String = AnalyseSql.of(start, LocalDate.now(), live = true)

    /** The chat, the oldest first. It is never stored: leaving the page ends it, a visit to a trip does not. */
    private val _asked = MutableStateFlow<List<Asked>>(emptyList())
    val asked: StateFlow<List<Asked>> = _asked

    private val _state = MutableStateFlow(AnalyseState())
    val state: StateFlow<AnalyseState> = _state

    /** The answers there are now, by question. One let go to save memory is asked again when it is looked at. */
    private val _answers = MutableStateFlow<Map<Long, QueryState>>(emptyMap())
    val answers: StateFlow<Map<Long, QueryState>> = _answers
    private val _links = MutableStateFlow<Map<Long, RowTrips>>(emptyMap())
    val links: StateFlow<Map<Long, RowTrips>> = _links

    /** A question just sent is being answered. */
    private val _asking = MutableStateFlow(false)
    val asking: StateFlow<Boolean> = _asking

    val pinned: StateFlow<List<Pinned>> = combine(container.db.savedViews().observe(), _state.map { s -> s.facts.mapNotNull { it.fuelUnit }.distinct().size > 1 }.distinctUntilChanged()) { l, mixed ->
        l.map { Pinned(it, textOf(it, mixed)) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The answer that is open on a page of its own, or on the map. */
    val shown: StateFlow<Long> = kept.getStateFlow(SHOWN, -1L)

    /** The pinned query a question came from, to offer keeping a change in its place. */
    private val from = HashMap<Long, String>()

    private var reading: Job? = null
    private var sending: Job? = null
    private var sent: Long? = null
    private var last = 0L
    private val loading = HashMap<Long, Job>()
    private var zone = ZoneId.systemDefault()

    init {
        viewModelScope.launch {
            val zones = container.db.zones().observe()
            val settings = container.settings.data.map { listOf(it.vehicles, it.maxRpm) }.distinctUntilChanged()
            combine(container.trips.trips, zones, settings) { trips, _, _ -> trips }.collect { read(it) }
        }
    }

    private fun read(trips: List<TripWithTags>) {
        reading?.cancel()
        reading = viewModelScope.launch {
            try {
                container.analyse.refresh(::progress)
                val facts = container.analyse.facts()
                _state.update { it.copy(loading = false, unread = container.analyse.unread, facts = facts, trips = trips.associateBy { t -> t.trip.id }) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The query says what is wrong; the trips can still be opened.
                _state.update { it.copy(loading = false, trips = trips.associateBy { t -> t.trip.id }) }
            }
        }
    }

    private fun progress(done: Int, of: Int) = _state.update { it.copy(done = done, of = of) }

    /** Seen again, maybe in another country: the hours of the trips are read by its clock then. */
    fun resumed() {
        val s = _state.value
        val z = ZoneId.systemDefault()
        if (s.loading || z == zone) return
        zone = z
        read(s.trips.values.toList())
        // Those in sight are asked again.
        loading.values.forEach { it.cancel() }
        loading.clear()
        _answers.update { a -> a.filterKeys { it == sent && _asking.value } }
        _links.value = emptyMap()
    }

    // ---- Writing and asking ----

    fun type(text: String) { kept[SQL] = text }

    /** Puts [text] into the field; [pin]: the pinned query it is. */
    fun place(text: String, pin: String? = null) {
        kept[SQL] = text
        kept[OPENED] = pin
        kept[PLACED] = placed.value + 1
    }

    /** A question that was asked before, to change and send again. */
    fun edit(a: Asked) = place(a.sql, from[a.id])

    fun send(text: String = sql.value) {
        if (text.isBlank() || _asking.value) return
        _asking.value = true
        val pin = kept.get<String>(OPENED)
        // Loose ends of the text are not part of the question.
        val question = text.trim()
        place("")
        val id = ++last
        sent = id
        if (pin != null) from[id] = pin
        _answers.update { it + (id to QueryState.Running) }
        _asked.update { it + Asked(id, question) }
        sending = viewModelScope.launch {
            try { answer(id, question) } finally { if (sent == id) { _asking.value = false; sent = null } }
        }
    }

    fun stop() {
        val id = sent ?: return
        sending?.cancel()
        _answers.update { it + (id to QueryState.Stopped) }
        _asking.value = false
        sent = null
    }

    /** A question without its answer has come into sight. */
    fun load(id: Long) {
        if (id < 0 || _answers.value[id] != null || loading[id]?.isActive == true) return
        loading[id] = viewModelScope.launch {
            // What was just sent goes first.
            _asking.first { !it }
            if (_answers.value[id] != null) return@launch
            val a = _asked.value.firstOrNull { it.id == id } ?: return@launch
            answer(id, a.sql)
        }
    }

    private suspend fun answer(id: Long, text: String) {
        fun say(s: QueryState) = _answers.update { fit(it - id + (id to s)) }
        say(QueryState.Running)
        try {
            container.analyse.refresh(::progress)
            val done = QueryState.Done(text, container.analyse.query(text))
            say(done)
            link(id, done)
        } catch (e: CancellationException) {
            if (_answers.value[id] is QueryState.Running) _answers.update { it - id }
            throw e
        } catch (e: QueryError) {
            say(QueryState.Failed(text, e))
        } catch (e: Exception) {
            say(QueryState.Failed(text, QueryError(QueryError.Kind.OTHER, e.message.orEmpty())))
        }
    }

    /** Long answers take memory: the ones worked out first are let go, never the last few. */
    private fun fit(all: Map<Long, QueryState>): Map<Long, QueryState> {
        fun cells(s: QueryState) = if (s is QueryState.Done) s.result.rows.size * s.result.columns.size else 0
        var sum = all.values.sumOf(::cells)
        if (sum <= CELLS) return all
        val gone = HashSet<Long>()
        for ((id, s) in all.entries.take((all.size - 4).coerceAtLeast(0))) {
            if (sum <= CELLS) break
            if (id == shown.value) continue
            sum -= cells(s)
            gone += id
        }
        _links.update { it - gone }
        return all - gone
    }

    /** Asks which trips are behind each row, when the rows do not say so themselves. Without an answer nothing is offered. */
    private suspend fun link(id: Long, done: QueryState.Done) {
        val r = done.result
        if (r.rows.isEmpty() || r.columns.any { QueryText.isId(it) }) return
        val ask = SqlTrips.ask(done.sql) ?: return
        val ids = try {
            val got = container.analyse.query(ask)
            withContext(Dispatchers.Default) { SqlTrips.ids(r.rows, got.rows) }
        } catch (_: QueryError) { null }
        if (ids != null) _links.update { it + (id to RowTrips(done, ids)) }
    }

    fun show(id: Long) { kept[SHOWN] = id }

    /** Empties the chat; what it returns puts it back. */
    fun clear(): () -> Unit {
        stop()
        val was = _asked.value
        _asked.value = emptyList()
        return { _asked.update { now -> was + now } }
    }

    // ---- Near a spot ----

    /** How many drives passed [spot], without those as a passenger, as in [askSpot]. */
    suspend fun passed(spot: Spot): Int = container.analyse.near(spot, _state.value.facts).values.count { !it.passenger }
    suspend fun waits() = container.analyse.waits()
    suspend fun roads(trips: List<TripWithTags>) = container.roadLines.roads(trips, trips.mapTo(HashSet()) { it.trip.id })

    /** The query being written, or else the last one asked. */
    private fun current(): String = sql.value.ifBlank { _asked.value.lastOrNull()?.sql.orEmpty() }

    /** Whether that query can be kept to a spot. */
    fun takesSpot(): Boolean = current().isNotBlank() && SqlSpot.add(current(), Spot(0.0, 0.0)) != null

    fun addSpot(spot: Spot) { SqlSpot.add(current(), spot)?.let { place(it, kept.get<String>(OPENED)) } }
    fun askSpot(spot: Spot) = place(SqlSpot.query(spot))

    // ---- Pinned ----

    /**
     * The query a pinned one stands for. Views chosen from lists in Hejje 1.47.0 are kept as they are, for
     * other devices that still have it, and are written as a query here. Null: from a newer Hejje.
     */
    private fun textOf(e: SavedViewEntity, mixed: Boolean): String? =
        if (e.kind == SavedView.QUERY) e.body else SavedView.decode(e.body)?.let { AnalyseSql.of(it, LocalDate.now(), mixed = mixed, live = true) }

    /** The pinned query that says the same as [a]. */
    fun pinOf(a: Asked, pins: List<Pinned>): Pinned? = pins.firstOrNull { it.sql?.trim() == a.sql }

    /** The pinned query [a] was changed from, if it is still there. */
    fun cameFrom(a: Asked, pins: List<Pinned>): SavedViewEntity? = from[a.id]?.let { u -> pins.firstOrNull { it.e.uuid == u }?.e }

    /** Pins [a] under [name]: in place of [over], or as a new one. */
    fun pin(a: Asked, name: String, over: SavedViewEntity?) {
        val now = System.currentTimeMillis()
        val e = over?.copy(kind = SavedView.QUERY, name = name, body = a.sql, editedAt = now) ?: SavedViewEntity(0, UUID.randomUUID().toString(), SavedView.QUERY, name, a.sql, now, now)
        container.scope.launch { container.db.savedViews().upsert(e) }
    }

    fun rename(e: SavedViewEntity, name: String) {
        container.scope.launch { container.db.savedViews().upsert(e.copy(name = name, editedAt = System.currentTimeMillis())) }
    }

    fun unpin(e: SavedViewEntity) {
        container.scope.launch { container.db.savedViews().delete(e.uuid) }
    }

    /** Takes that back: the same one again. */
    suspend fun putBack(e: SavedViewEntity) = withContext(NonCancellable) { container.db.savedViews().upsert(e) }

    /** Writes [text] to the file the person chose. */
    fun write(uri: Uri, text: () -> String, done: (Boolean) -> Unit) {
        container.scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { container.app.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text().toByteArray()) } }.isSuccess
            }
            withContext(Dispatchers.Main) { done(ok) }
        }
    }

    private companion object {
        const val CELLS = 150_000
        const val OPENED = "opened"
        const val SQL = "sql"
        const val PLACED = "placed"
        const val SHOWN = "shown"
    }
}
