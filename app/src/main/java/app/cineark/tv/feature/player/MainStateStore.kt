package app.cineark.tv.feature.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 原子化主状态仓库：维护 7 个按领域拆分的独立只读 [StateFlow] 与兼容全量 [uiState] 投影。
 * 每次 `update` 在单把锁内原子比较各切片，仅向发生实质变化的领域流发送新值，避免跨页无关重组。
 */
internal class MainStateStore(initial: MainUiState = MainUiState()) {
    private val lock = Any()

    private val _uiState = MutableStateFlow(initial)
    private val _accountState = MutableStateFlow(initial.toAccountState())
    private val _homeState = MutableStateFlow(initial.toHomeState())
    private val _personalState = MutableStateFlow(initial.toPersonalState())
    private val _detailsState = MutableStateFlow(initial.toDetailsState())
    private val _libraryState = MutableStateFlow(initial.toLibraryState())
    private val _searchState = MutableStateFlow(initial.toSearchState())
    private val _maintenanceState = MutableStateFlow(initial.toMaintenanceState())

    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()
    val accountState: StateFlow<AccountUiState> = _accountState.asStateFlow()
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()
    val personalState: StateFlow<PersonalShelfUiState> = _personalState.asStateFlow()
    val detailsState: StateFlow<DetailsUiState> = _detailsState.asStateFlow()
    val libraryState: StateFlow<LibraryUiState> = _libraryState.asStateFlow()
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()
    val maintenanceState: StateFlow<MaintenanceUiState> = _maintenanceState.asStateFlow()

    val value: MainUiState get() = _uiState.value

    fun update(transform: (MainUiState) -> MainUiState) {
        synchronized(lock) {
            val prev = _uiState.value
            val next = transform(prev)
            if (next == prev) return
            _uiState.value = next

            val nextAccount = next.toAccountState()
            if (nextAccount != _accountState.value) _accountState.value = nextAccount

            val nextHome = next.toHomeState()
            if (nextHome != _homeState.value) _homeState.value = nextHome

            val nextPersonal = next.toPersonalState()
            if (nextPersonal != _personalState.value) _personalState.value = nextPersonal

            val nextDetails = next.toDetailsState()
            if (nextDetails != _detailsState.value) _detailsState.value = nextDetails

            val nextLibrary = next.toLibraryState()
            if (nextLibrary != _libraryState.value) _libraryState.value = nextLibrary

            val nextSearch = next.toSearchState()
            if (nextSearch != _searchState.value) _searchState.value = nextSearch

            val nextMaintenance = next.toMaintenanceState()
            if (nextMaintenance != _maintenanceState.value) _maintenanceState.value = nextMaintenance
        }
    }

    fun replace(next: MainUiState) = update { next }
}
