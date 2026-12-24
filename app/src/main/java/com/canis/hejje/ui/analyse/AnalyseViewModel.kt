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
import com.canis.hejje.domain.Split
import com.canis.hejje.domain.Spot
import com.canis.hejje.domain.SqlEdits
import com.canis.hejje.domain.SqlSpot
import com.canis.hejje.domain.SqlTrips
import com.canis.hejje.domain.TimePick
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

sealed interface QueryState {
    data object None : QueryState
    data object Running : QueryState
    class Done(val sql: String, val result: QueryResult) : QueryState
    class Failed(val sql: String, val error: QueryError) : QueryState
}

/** The trips each row of [of] was made from. */
class RowTrips(val of: QueryState.Done, val ids: List<List<Long>>)

/** Shared by Analyse, its maps and what is saved: they are one place to the person. */
class AnalyseViewModel(private val container: AppContainer, private val kept: SavedStateHandle, start: AnalyseView) : ViewModel() {
    val sql: StateFlow<String> = kept.getStateFlow(SQL, "")

    /** The saved query that is open, also while it is changed, and its text as it was opened. */
    val opened: StateFlow<String?> = kept.getStateFlow(OPENED, null)
    val openedText: StateFlow<String> = kept.getStateFlow(OPENED_TEXT, "")

    /** Undo and redo last as long as the query does, also over a visit to a trip. */
    val edits = SqlEdits()

    /** Raised when the text was replaced by a tap, not by typing. */
    val placed: StateFlow<Int> = kept.getStateFlow(PLACED, 0)

    val saved: StateFlow<List<SavedViewEntity>> = container.db.savedViews().observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Run since the app was started, the last one first. Only in memory. */
    val recent: StateFlow<List<String>> = container.recentQueries

    private val _state = MutableStateFlow(AnalyseState())
    val state: StateFlow<AnalyseState> = _state
    private val _query = MutableStateFlow<QueryState>(QueryState.None)
    val query: StateFlow<QueryState> = _query
    private val _rowTrips = MutableStateFlow<RowTrips?>(null)
    val rowTrips: StateFlow<RowTrips?> = _rowTrips

    private var reading: Job? = null
    private var running: Job? = null
    private var zone = ZoneId.systemDefault()

    init {
        viewModelScope.launch {
            val zones = container.db.zones().observe()
            val settings = container.settings.data.map { listOf(it.vehicles, it.maxRpm) }.distinctUntilChanged()
            combine(container.trips.trips, zones, settings) { trips, _, _ -> trips }.collect { read(it) }
        }
        val ran = kept.get<String>(RAN)
        // Back after the phone had closed the app: the same page again.
        if (ran != null) run(ran, keep = false) else {
            run(AnalyseSql.of(start, LocalDate.now(), live = true), mine = false)
            viewModelScope.launch {
                // No drives in the time chosen in Insights: something to look at and change is a better beginning.
                val first = _query.first { it !is QueryState.Running }
                if (first is QueryState.Done && first.result.rows.isEmpty() && sql.value == first.sql) run(AnalyseSql.of(start.copy(time = TimePick(), split = Split.MONTH), LocalDate.now(), live = true), mine = false)
            }
        }
    }

    private fun read(trips: List<TripWithTags>) {
        reading?.cancel()
        reading = viewModelScope.launch {
            try {
                container.analyse.refresh { done, of -> _state.update { it.copy(done = done, of = of) } }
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

    /** Seen again, maybe in another country: the hours of the trips are read by its clock then. */
    fun resumed() {
        val s = _state.value
        val z = ZoneId.systemDefault()
        if (s.loading || z == zone) return
        zone = z
        read(s.trips.values.toList())
        (query.value as? QueryState.Done)?.let { run(it.sql, keep = false) }
    }

    // ---- The query ----

    fun type(text: String) { kept[SQL] = text }

    private fun place(text: String) {
        kept[SQL] = text
        kept[PLACED] = placed.value + 1
    }

    /**
     * @param keep false: what is typed by now stays in the field
     * @param mine false: Hejje's own beginning, not one to find again
     */
    fun run(text: String = sql.value, keep: Boolean = true, mine: Boolean = true) {
        if (keep && text != sql.value) place(text)
        kept[RAN] = text
        running?.cancel()
        _query.value = QueryState.Running
        _rowTrips.value = null
        running = viewModelScope.launch {
            try {
                container.analyse.refresh { done, of -> _state.update { it.copy(done = done, of = of) } }
                val done = QueryState.Done(text, container.analyse.query(text))
                _query.value = done
                if (mine) container.recentQueries.update { l -> (listOf(text) + (l - text)).take(RECENT) }
                link(done)
            } catch (e: CancellationException) {
                throw e
            } catch (e: QueryError) {
                _query.value = QueryState.Failed(text, e)
            } catch (e: Exception) {
                _query.value = QueryState.Failed(text, QueryError(QueryError.Kind.OTHER, e.message.orEmpty()))
            }
        }
    }

    /** Asks which trips are behind each row, when the rows do not say so themselves. Without an answer nothing is offered. */
    private suspend fun link(done: QueryState.Done) {
        val r = done.result
        if (r.rows.isEmpty() || r.columns.any { QueryText.isId(it) }) return
        val ask = SqlTrips.ask(done.sql) ?: return
        val ids = try {
            val got = container.analyse.query(ask)
            withContext(Dispatchers.Default) { SqlTrips.ids(r.rows, got.rows) }
        } catch (_: QueryError) { null }
        if (ids != null) _rowTrips.value = RowTrips(done, ids)
    }

    fun stop() {
        running?.cancel()
        _query.value = QueryState.None
    }

    /** An example, one run before, or an empty page: not one of the saved ones. */
    fun open(text: String) {
        kept[OPENED] = null
        kept[OPENED_TEXT] = ""
        if (text.isBlank()) { running?.cancel(); place(""); _query.value = QueryState.None } else run(text)
    }

    // ---- Near a spot ----

    /** How many drives passed [spot], without those as a passenger, as in [askSpot]. */
    suspend fun passed(spot: Spot): Int = container.analyse.near(spot, _state.value.facts).values.count { !it.passenger }
    suspend fun waits() = container.analyse.waits()
    suspend fun roads(trips: List<TripWithTags>) = container.roadLines.roads(trips, trips.mapTo(HashSet()) { it.trip.id })

    /** Whether the query being written can be kept to a spot. */
    fun takesSpot(): Boolean = SqlSpot.add(sql.value, Spot(0.0, 0.0)) != null

    fun addSpot(spot: Spot) { SqlSpot.add(sql.value, spot)?.let(::run) }
    fun askSpot(spot: Spot) = open(SqlSpot.query(spot))

    // ---- Saved ----

    /**
     * The query a saved one stands for. Views chosen from lists in Hejje 1.47.0 are kept as they are, for
     * other devices that still have it, and are written as a query when they are opened. Null: from a newer Hejje.
     */
    private suspend fun textOf(e: SavedViewEntity): String? {
        if (e.kind == SavedView.QUERY) return e.body
        val v = SavedView.decode(e.body) ?: return null
        val facts = _state.first { !it.loading }.facts
        return AnalyseSql.of(v, LocalDate.now(), mixed = facts.mapNotNull { it.fuelUnit }.distinct().size > 1, live = true)
    }

    fun open(e: SavedViewEntity) {
        viewModelScope.launch {
            val text = textOf(e) ?: return@launch
            kept[OPENED] = e.uuid
            kept[OPENED_TEXT] = text
            run(text)
        }
    }

    /** Keeps the query under [name]: over the one that is open, or as a new one. */
    fun save(name: String, asNew: Boolean) {
        val text = sql.value
        val now = System.currentTimeMillis()
        val old = if (asNew) null else saved.value.firstOrNull { it.uuid == opened.value }
        val e = when {
            old == null -> SavedViewEntity(0, UUID.randomUUID().toString(), SavedView.QUERY, name, text, now, now)
            text == openedText.value -> old.copy(name = name, editedAt = now)
            else -> old.copy(kind = SavedView.QUERY, name = name, body = text, editedAt = now)
        }
        kept[OPENED] = e.uuid
        kept[OPENED_TEXT] = text
        container.scope.launch { container.db.savedViews().upsert(e) }
    }

    fun rename(e: SavedViewEntity, name: String) {
        container.scope.launch { container.db.savedViews().upsert(e.copy(name = name, editedAt = System.currentTimeMillis())) }
    }

    fun delete(e: SavedViewEntity) {
        container.scope.launch { container.db.savedViews().delete(e.uuid) }
    }

    /** Takes a deletion back: the same one again. */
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

    /** What was being written is not lost by leaving the page. */
    override fun onCleared() {
        val text = sql.value
        if (text.isNotBlank() && text != kept.get<String>(RAN) && text != openedText.value) container.recentQueries.update { l -> (listOf(text) + (l - text)).take(RECENT) }
    }

    private companion object {
        const val OPENED = "opened"
        const val OPENED_TEXT = "openedText"
        const val SQL = "sql"
        const val RAN = "ran"
        const val PLACED = "placed"
        const val RECENT = 10
    }
}
