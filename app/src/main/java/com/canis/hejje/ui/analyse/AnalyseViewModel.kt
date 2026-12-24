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
import com.canis.hejje.domain.Analyse
import com.canis.hejje.domain.AnalyseResult
import com.canis.hejje.domain.AnalyseSql
import com.canis.hejje.domain.AnalyseView
import com.canis.hejje.domain.DriveFacts
import com.canis.hejje.domain.SavedView
import com.canis.hejje.domain.Spot
import java.time.LocalDate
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AnalyseState(
    val loading: Boolean = true,
    /** Trips still to be read, on the first visit. */
    val done: Int = 0,
    val of: Int = 0,
    val failed: Boolean = false,
    val facts: List<DriveFacts> = emptyList(),
    val trips: Map<Long, TripWithTags> = emptyMap(),
    val result: AnalyseResult? = null,
    val today: LocalDate = LocalDate.now(),
    /** Trips whose recording could not be read. */
    val unread: Int = 0,
)

/** What the query page shows. */
sealed interface QueryState {
    data object None : QueryState
    data object Running : QueryState
    class Done(val sql: String, val result: QueryResult) : QueryState
    class Failed(val error: QueryError) : QueryState
}

/** Shared by Analyse, its map, the saved views and the query page: they are one place to the person. */
class AnalyseViewModel(private val container: AppContainer, private val kept: SavedStateHandle, start: AnalyseView) : ViewModel() {
    private val _view = MutableStateFlow(kept.get<String>(VIEW)?.let(SavedView::decode) ?: start)
    val view: StateFlow<AnalyseView> = _view

    /** The saved view that is open, also while it is changed. */
    val opened: StateFlow<String?> = kept.getStateFlow(OPENED, null)
    val openedQuery: StateFlow<String?> = kept.getStateFlow(OPENED_QUERY, null)
    val sql: StateFlow<String> = kept.getStateFlow(SQL, "")

    val saved: StateFlow<List<SavedViewEntity>> = container.db.savedViews().observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _state = MutableStateFlow(AnalyseState())
    val state: StateFlow<AnalyseState> = _state
    private val _query = MutableStateFlow<QueryState>(QueryState.None)
    val query: StateFlow<QueryState> = _query

    private var near: Pair<Spot, Map<Long, DriveFacts>>? = null
    private var reading: Job? = null
    private var computing: Job? = null
    private var running: Job? = null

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
                container.analyse.refresh { done, of -> _state.update { it.copy(done = done, of = of) } }
                val facts = container.analyse.facts()
                near = null
                _state.update { it.copy(loading = false, failed = false, unread = container.analyse.unread, facts = facts, trips = trips.associateBy { t -> t.trip.id }) }
                compute()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(loading = false, failed = true) }
            }
        }
    }

    private var zone = java.time.ZoneId.systemDefault()

    /** Seen again, maybe the next day or in another country: "this week" is another one then. */
    fun resumed() {
        val s = _state.value
        if (s.loading) return
        val z = java.time.ZoneId.systemDefault()
        if (z != zone) { zone = z; read(s.trips.values.toList()) } else if (s.today != LocalDate.now()) compute()
    }

    fun retry() {
        _state.update { it.copy(loading = true, failed = false) }
        viewModelScope.launch { read(_state.value.trips.values.toList().ifEmpty { container.db.trips().allWithTags() }) }
    }

    /** Works the figures out again; the ones before stay on the page until then. */
    private fun compute() {
        computing?.cancel()
        computing = viewModelScope.launch {
            val v = _view.value
            val facts = _state.value.facts
            if (_state.value.loading) return@launch
            try {
                val spot = v.only.spot
                if (spot != null && near?.first?.let { it.lat == spot.lat && it.lon == spot.lon && it.radiusM == spot.radiusM } != true) {
                    near = spot to container.analyse.near(spot, facts)
                }
                val today = LocalDate.now()
                val r = withContext(Dispatchers.Default) { Analyse.compute(v, facts, if (spot != null) near?.second else null, today) }
                _state.update { it.copy(result = r, today = today, failed = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(failed = true) }
            }
        }
    }

    fun change(f: (AnalyseView) -> AnalyseView) = set(f(_view.value).fitting())

    private fun set(v: AnalyseView) {
        if (v == _view.value) return
        _view.value = v
        kept[VIEW] = SavedView.encode(v)
        compute()
    }

    /** How many of the trips chosen passed [spot]. */
    suspend fun passed(spot: Spot): Int {
        val facts = _state.value.facts
        val ids = container.analyse.near(spot, facts).keys
        return Analyse.picks(_view.value, facts, LocalDate.now()).count { it.id in ids }
    }

    suspend fun waits() = container.analyse.waits()
    suspend fun roads(trips: List<TripWithTags>) = container.roadLines.roads(trips, trips.mapTo(HashSet()) { it.trip.id })

    // ---- Saved views and queries ----

    fun open(e: SavedViewEntity): Boolean {
        if (e.kind == SavedView.QUERY) {
            kept[OPENED_QUERY] = e.uuid
            run(e.body)
            return true
        }
        val v = SavedView.decode(e.body) ?: return false
        kept[OPENED] = e.uuid
        set(v)
        return true
    }

    fun openReady(v: AnalyseView) {
        kept[OPENED] = null
        set(v)
    }

    /** Keeps the view (or with [query] the query) under [name]: over the one that is open, or as a new one. */
    fun save(name: String, query: Boolean, asNew: Boolean) {
        val key = if (query) OPENED_QUERY else OPENED
        val body = if (query) sql.value else SavedView.encode(_view.value)
        val now = System.currentTimeMillis()
        val old = if (asNew) null else saved.value.firstOrNull { it.uuid == kept.get<String>(key) }
        val e = old?.copy(name = name, body = body, editedAt = now)
            ?: SavedViewEntity(0, UUID.randomUUID().toString(), if (query) SavedView.QUERY else SavedView.VIEW, name, body, now, now)
        kept[key] = e.uuid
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

    // ---- Queries ----

    fun type(text: String) { kept[SQL] = text }

    /** What Analyse shows, as a query. */
    fun asQuery() {
        kept[OPENED_QUERY] = null
        val mixed = _state.value.result?.trips?.mapNotNull { it.fuelUnit }?.distinct().orEmpty().size > 1
        run(AnalyseSql.of(_view.value, LocalDate.now(), mixed))
    }

    fun example(text: String) {
        kept[OPENED_QUERY] = null
        run(text)
    }

    /** @param keep false: what is typed by now stays in the field */
    fun run(text: String = sql.value, keep: Boolean = true) {
        if (keep) kept[SQL] = text
        running?.cancel()
        _query.value = QueryState.Running
        running = viewModelScope.launch {
            _query.value = try {
                container.analyse.refresh()
                QueryState.Done(text, container.analyse.query(text))
            } catch (e: CancellationException) {
                throw e
            } catch (e: QueryError) {
                QueryState.Failed(e)
            } catch (e: Exception) {
                QueryState.Failed(QueryError(QueryError.Kind.OTHER, e.message.orEmpty()))
            }
        }
    }

    fun stop() {
        running?.cancel()
        _query.value = QueryState.None
    }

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
        const val VIEW = "view"
        const val OPENED = "opened"
        const val OPENED_QUERY = "openedQuery"
        const val SQL = "sql"
    }
}
