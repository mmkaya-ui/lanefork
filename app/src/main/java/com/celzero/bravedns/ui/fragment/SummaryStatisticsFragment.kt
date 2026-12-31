// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.fragment

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.celzero.bravedns.service.LastSeen
import com.celzero.bravedns.service.LogActivityAggregator
import com.celzero.bravedns.ui.activity.AppInfoActivity
import com.celzero.bravedns.ui.activity.NetworkLogsActivity
import com.celzero.bravedns.ui.compose.simple.WhileVisible
import com.celzero.bravedns.ui.compose.statistics.ActivityActions
import com.celzero.bravedns.ui.compose.statistics.ActivityContent
import com.celzero.bravedns.ui.compose.statistics.ActivityState
import com.celzero.bravedns.ui.compose.statistics.barsOf
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.lifecycle.LiveData
import androidx.lifecycle.lifecycleScope
import androidx.paging.PagingData
import androidx.paging.CombinedLoadStates
import com.celzero.bravedns.R
import com.celzero.bravedns.adapter.SummaryStatisticsAdapter
import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.data.AppConnection
import com.celzero.bravedns.database.EventSource
import com.celzero.bravedns.database.EventType
import com.celzero.bravedns.database.Severity
import com.celzero.bravedns.service.EventLogger
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.VpnController
import com.celzero.bravedns.ui.activity.DetailedStatisticsActivity
import com.celzero.bravedns.ui.bottomsheet.SummaryStatsFilterBottomSheet
import com.celzero.bravedns.ui.compose.RethinkTheme
import com.celzero.bravedns.ui.compose.statistics.SummaryStatisticsScreen
import com.celzero.bravedns.ui.compose.statistics.SummaryStatisticsState
import com.celzero.bravedns.ui.stats.StatsViewMode
import com.celzero.bravedns.util.Constants
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_UI
import com.celzero.bravedns.util.Utilities.showToastUiCentered
import com.celzero.bravedns.viewmodel.SummaryStatisticsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

class SummaryStatisticsFragment : Fragment(), ActivityActions {
    private val counts by inject<LogActivityAggregator>()
    private var activity by mutableStateOf(ActivityState())
    /** all statistics in the place of the short overview */
    private var statistics by mutableStateOf(false)
    private var started = false
    private val viewModel: SummaryStatisticsViewModel by viewModel()
    private val appConfig by inject<AppConfig>()
    private val persistentState by inject<PersistentState>()
    private val eventLogger by inject<EventLogger>()
    private var isVpnActive = false
    private var loadMoreInitialized = false
    private var state = SummaryStatisticsState()
    private val detachListeners = mutableListOf<() -> Unit>()
    private val adaptersByType = mutableMapOf<SummaryStatisticsType, SummaryStatisticsAdapter>()
    enum class SummaryStatisticsType(val tid: Int) {
        MOST_CONNECTED_APPS(0),
        MOST_BLOCKED_APPS(1),
        MOST_CONNECTED_ASN(2),
        MOST_BLOCKED_ASN(3),
        MOST_CONTACTED_DOMAINS(4),
        MOST_CONTACTED_COUNTRIES(5),
        MOST_BLOCKED_DOMAINS(6),
        MOST_CONTACTED_IPS(7),
        MOST_BLOCKED_IPS(8),
        TOP_ACTIVE_CONNS(9),
        MOST_BLOCKED_BLOCKLISTS(10);

        companion object {
            fun getType(t: Int): SummaryStatisticsType {
                return entries.find { it.tid == t } ?: MOST_CONNECTED_APPS
            }
        }
    }


    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        state = SummaryStatisticsState()
        return ComposeView(inflater.context).apply {
            id = R.id.summary_statistics_compose
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                RethinkTheme {
                    if (statistics) {
                        BackHandler { show(false) }
                        SummaryStatisticsScreen(state) { show(false) }
                    } else {
                        WhileVisible { look() }
                        ActivityContent(activity, this@SummaryStatisticsFragment)
                    }
                }
            }
        }
    }
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        observeAppStart()
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // nobody has done it yet while the VPN is off
                withContext(Dispatchers.IO) { counts.restoreFromDatabase() }
                counts.activity.collect { activity = activity.copy(blocked = counts.blockedCount24h(), bars = barsOf(it)) }
            }
        }
        started = false
        show(savedInstanceState?.getBoolean(KEY_STATISTICS) ?: statistics)
    }

    /** The counts of all statistics are only made once somebody wants to see them. */
    private fun show(all: Boolean) {
        statistics = all
        if (!all || started) return
        started = true
        initView()
        initFilterChips()
        readUsage()
    }

    private suspend fun look() {
        val which = activity.which
        val seen = if (persistentState.logsEnabled) LastSeen.read(which) else emptyList()
        // another choice may have been made in the meantime
        if (which == activity.which) activity = activity.copy(seen = seen, logsOn = persistentState.logsEnabled)
    }

    override fun choose(which: LastSeen.Which) {
        if (which == activity.which) return
        activity = activity.copy(which = which, seen = null)
        viewLifecycleOwner.lifecycleScope.launch { look() }
    }

    override fun openApp(uid: Int) = startActivity(Intent(requireContext(), AppInfoActivity::class.java).putExtra(Constants.INTENT_UID, uid))

    override fun openStatistics() = show(true)

    override fun openLogs() = startActivity(Intent(requireContext(), NetworkLogsActivity::class.java))

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_STATISTICS, statistics)
    }
    private fun initView() {
        state.mode = StatsViewMode.fromId(persistentState.statsViewMode)
        state.dnsActive = appConfig.getBraveMode().isDnsActive()
        state.firewallActive = appConfig.getBraveMode().isFirewallActive()
        state.onMode = { mode ->
            if (mode != state.mode) {
                state.mode = mode
                persistentState.statsViewMode = mode.id
                if (mode == StatsViewMode.INSIGHTS) refreshInsightsTraffic()
            }
        }
        state.onTimeCategory = { selectTimeCategory(it) }
        state.onFilter = { showStatsFilterSheet() }
        state.onDetail = { openDetailedStatsUi(it) }
        state.onClose = { state.closeDialog = true }
        state.onConfirmClose = {
            VpnController.closeConnectionsIfNeeded(Constants.UID_EVERYBODY, "summ-stats-manual-close")
            Logger.i(LOG_TAG_UI, "closed connection for all apps")
            showToastUiCentered(requireContext(), getString(R.string.config_add_success_toast), Toast.LENGTH_LONG)
            logEvent("close connections", "Closed active connections for all apps from stats screen")
        }
        if (state.mode == StatsViewMode.INSIGHTS) refreshInsightsTraffic()
        setupSummary(SummaryStatisticsType.TOP_ACTIVE_CONNS, viewModel.getTopActiveConns)
        setupSummary(SummaryStatisticsType.MOST_CONNECTED_APPS, viewModel.getAllowedAppNetworkActivity)
        setupSummary(SummaryStatisticsType.MOST_BLOCKED_APPS, viewModel.getBlockedAppNetworkActivity)
        initLazySections()
        if (appConfig.getBraveMode().isDnsActive()) {
            val type = SummaryStatisticsType.MOST_BLOCKED_BLOCKLISTS
            val adapter = newPresenter(type)
            viewModel.mostBlockedBlocklists.observe(viewLifecycleOwner) { items ->
                adapter.submitData(viewLifecycleOwner.lifecycle, PagingData.from(items))
                state.sections.getValue(type).visible = items.isNotEmpty()
            }
        }
    }
    private fun initLazySections() {
        if (!loadMoreInitialized) {
            loadMoreInitialized = true
            // Prime exactly once per Fragment, before first observation of these switchMaps.
            viewModel.setLoadMoreClicked(true)
        }
        // A recreated view reattaches to the existing cached sources without reprime queries.
        if (appConfig.getBraveMode().isDnsActive()) {
            setupSummary(SummaryStatisticsType.MOST_CONTACTED_DOMAINS, viewModel.mcd).setTimeCategory(viewModel.getTimeCategory())
            setupSummary(SummaryStatisticsType.MOST_BLOCKED_DOMAINS, viewModel.mbd).setTimeCategory(viewModel.getTimeCategory())
        }
        if (appConfig.getBraveMode().isFirewallActive()) {
            setupSummary(SummaryStatisticsType.MOST_CONTACTED_IPS, viewModel.getMostContactedIps).setTimeCategory(viewModel.getTimeCategory())
            setupSummary(SummaryStatisticsType.MOST_BLOCKED_IPS, viewModel.getMostBlockedIps).setTimeCategory(viewModel.getTimeCategory())
            setupSummary(SummaryStatisticsType.MOST_CONTACTED_COUNTRIES, viewModel.getMostContactedCountries).setTimeCategory(viewModel.getTimeCategory())
        }
    }
    private fun newPresenter(type: SummaryStatisticsType): SummaryStatisticsAdapter {
        val adapter = SummaryStatisticsAdapter(requireContext(), persistentState, appConfig, type)
        adaptersByType[type] = adapter
        val section = state.sections.getValue(type)
        section.presenter = adapter
        val snapshot: () -> Unit = { section.items = adapter.snapshot().items }
        adapter.addSnapshotListener(snapshot)
        detachListeners += { adapter.removeSnapshotListener(snapshot) }
        return adapter
    }
    private fun setupSummary(type: SummaryStatisticsType, data: LiveData<PagingData<AppConnection>>): SummaryStatisticsAdapter {
        val adapter = newPresenter(type)
        data.observe(viewLifecycleOwner) { adapter.submitData(viewLifecycleOwner.lifecycle, it) }
        val section = state.sections.getValue(type)
        val loads: (CombinedLoadStates) -> Unit = { section.visible = !it.append.endOfPaginationReached || adapter.itemCount > 0 }
        adapter.addLoadStateListener(loads)
        detachListeners += { adapter.removeLoadStateListener(loads) }
        return adapter
    }
    override fun onResume() {
        super.onResume()
        if (started) readUsage()
    }
    private fun readUsage() {
        val tc = viewModel.getTimeCategory()
        if (state.timeCategory != tc) selectTimeCategory(tc)
        handleTotalUsagesUi()
        if (state.mode == StatsViewMode.INSIGHTS) refreshInsightsTraffic()
    }
    private fun selectTimeCategory(timeCategory: SummaryStatisticsViewModel.TimeCategory) {
        if (timeCategory == state.timeCategory) return
        state.timeCategory = timeCategory
        viewModel.timeCategoryChanged(timeCategory)
        handleTotalUsagesUi()
        adaptersByType.values.forEach { it.setTimeCategory(timeCategory) }
        if (state.mode == StatsViewMode.INSIGHTS) refreshInsightsTraffic()
    }
    private fun handleTotalUsagesUi() {
        val vm = viewModel
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val usage = vm.totalUsage()
            withContext(Dispatchers.Main) { if (isAdded && view != null) state.listUsage = usage }
        }
    }
    private fun refreshInsightsTraffic() {
        val vm = viewModel
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val usage = vm.totalUsage()
            withContext(Dispatchers.Main) { if (isAdded && view != null) state.insightUsage = usage }
        }
    }
    private fun initFilterChips() {
        if (SummaryStatsFilterBottomSheet.filters.value == null) SummaryStatsFilterBottomSheet.filters.value = SummaryStatsFilterBottomSheet.SectionFilter.entries.toSet()
        SummaryStatsFilterBottomSheet.filters.observe(viewLifecycleOwner) { state.filters = it }
        state.filters = SummaryStatsFilterBottomSheet.filters.value.orEmpty()
    }
    private fun showStatsFilterSheet() {
        Logger.v(LOG_TAG_UI, "show summary stats filter sheet")
        SummaryStatsFilterBottomSheet().show(childFragmentManager, SummaryStatsFilterBottomSheet::class.java.simpleName)
    }
    private fun openDetailedStatsUi(type: SummaryStatisticsType) {
        val timeCategory = state.timeCategory.value
        val intent = Intent(requireContext(), DetailedStatisticsActivity::class.java)
        intent.putExtra(DetailedStatisticsActivity.INTENT_TYPE, type.tid)
        intent.putExtra(DetailedStatisticsActivity.INTENT_TIME_CATEGORY, timeCategory)
        intent.putExtra(DetailedStatisticsActivity.INTENT_START_TIME, viewModel.getStartTime())
        startActivity(intent)
    }
    private fun observeAppStart() {
        persistentState.vpnEnabledLiveData.observe(viewLifecycleOwner) { isVpnActive = it }
    }
    override fun onDestroyView() {
        detachListeners.forEach { it() }; detachListeners.clear(); adaptersByType.clear()
        super.onDestroyView()
    }
    private fun logEvent(msg: String, details: String) {
        eventLogger.log(EventType.FW_RULE_MODIFIED, Severity.LOW, msg, EventSource.UI, true, details)
    }
    companion object {
        private const val KEY_STATISTICS = "statistics"
        fun newInstance() = SummaryStatisticsFragment()
    }
}
