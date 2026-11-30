package live.collog.app.features.timeline.viewmodels

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import live.collog.app.config.AppEnvironment
import live.collog.app.features.health.models.LifeRecord
import live.collog.app.features.home.models.FamilyContact
import live.collog.app.features.report.models.MonthlyReport
import live.collog.app.features.report.models.SafetyNotice
import live.collog.app.features.report.models.WeeklyReport
import live.collog.app.features.report.models.fromDto
import live.collog.app.features.report.models.safetyNotices
import live.collog.app.features.report.models.withCallStats
import live.collog.app.features.timeline.models.CallAnalysisBundle
import live.collog.app.features.timeline.models.CallTimelineEntry
import live.collog.app.features.timeline.models.MonthlyReportPage
import live.collog.app.features.timeline.models.RecentCalls
import live.collog.app.features.timeline.models.RecentCallsState
import live.collog.app.features.timeline.models.ReportPeriod
import live.collog.app.features.timeline.models.TimelineWeekPage
import live.collog.app.features.timeline.models.WeekBounds
import live.collog.app.features.timeline.models.WeeklySpeechHistory
import live.collog.app.features.timeline.models.fromBundle
import live.collog.app.features.timeline.models.observedDate
import live.collog.app.shared.models.NoteCategory
import live.collog.app.shared.components.chart.TrendSeries
import live.collog.app.shared.components.chart.from
import live.collog.app.shared.services.AppEventCode
import live.collog.app.shared.services.AppEvents
import live.collog.app.shared.services.api.ApiError
import live.collog.app.shared.services.api.BaselineDto
import live.collog.app.shared.services.api.CallSummaryDto
import live.collog.app.shared.services.api.CollogApi
import live.collog.app.shared.services.api.SymptomNoteDto

/** iOS `TimelineViewModel`: 주 단위 페이지(리포트와 통화 기록)를 가족 구성원별로(나도 포함) 불러온다. */
class TimelineViewModel(selectedTabIndex: Int = 1) {
    var selectedTabIndex by mutableIntStateOf(selectedTabIndex)

    var pages by mutableStateOf<Map<Int, TimelineWeekPage>>(emptyMap())
        private set
    var selectedMember by mutableStateOf("가족")
        private set
    var selectedContactId by mutableStateOf<String?>(null)
        private set
    var selectedRelation by mutableStateOf<String?>(null)
        private set
    var weekOffset by mutableIntStateOf(0)
        private set

    /** 리포트 탭의 「주간 | 월간」. 마지막 선택은 기억하지 않는다(처음엔 주간). */
    var reportPeriod by mutableStateOf(ReportPeriod.Weekly)
        private set
    var monthOffset by mutableIntStateOf(0)
        private set
    var months by mutableStateOf<Map<Int, MonthlyReportPage>>(emptyMap())
        private set

    /** 무료로 잠긴 타임라인 탭의 「최근 통화」(11-28 용진 결정). */
    var recentCalls by mutableStateOf<RecentCallsState>(RecentCallsState.Loading)
        private set

    /** 서버가 직접 기록을 안다. 옛 서버(404)면 false 라 「직접 기록」 버튼을 숨긴다. */
    var notesSupported by mutableStateOf(true)
        private set

    /** 무료로 잠긴 리포트 탭 맨 위의 응급 안내(최근 14일). 없거나 못 받으면 빈 목록이라 그리지 않는다. */
    var lockedSafetyNotices by mutableStateOf<List<SafetyNotice>>(emptyList())
        private set

    /** 칩에서 "나"를 직접 골랐는지. 가족이 없어 대신 고른 "나"는 가족 목록이 오면 첫 가족으로 돌아간다. */
    private var pickedSelf = false

    /** 리포트에 들어왔지만 볼 사람이 아직 정해지지 않아 남기지 못한 `report_view` 의 code. */
    private var pendingReportView: String? = null

    private val baselineCache = mutableMapOf<String, Map<String, BaselineDto>>()
    private val historyCache = mutableMapOf<String, WeeklySpeechHistory>()
    private val usualMinutesCache = mutableMapOf<String, Int?>()
    private val loading = mutableSetOf<Int>()
    private val loadingMonths = mutableSetOf<Int>()
    private var contentGeneration = 0

    val title: String get() = if (this.selectedTabIndex == 0) "리포트" else "타임라인"

    val isSelfSelected: Boolean get() = selectedContactId == SelfContactId

    /** iOS `ReportTimelineView.displayTitle`: 누구의 기록인지 제목에 적는다. 고른 사람이 없으면 탭 이름만. */
    val displayTitle: String
        get() = when {
            isSelfSelected -> "나의 $title"
            selectedContactId == null -> title
            else -> "${selectedMember}님의 $title"
        }

    val canGoForward: Boolean get() = weekOffset < 0

    val week: TimelineWeekPage get() = page(weekOffset)

    fun page(offset: Int): TimelineWeekPage = pages[offset] ?: TimelineWeekPage(offset)

    fun setWeek(offset: Int) {
        if (offset > 0) return
        weekOffset = offset
    }

    /** 이번 달보다 뒤로는 못 간다. */
    val canGoForwardMonth: Boolean get() = monthOffset < 0

    val month: MonthlyReportPage get() = months[monthOffset] ?: MonthlyReportPage(monthOffset)

    fun selectPeriod(period: ReportPeriod) {
        reportPeriod = period
    }

    fun setMonth(offset: Int) {
        if (offset > 0) return
        monthOffset = offset
    }

    /** 리포트·타임라인에서 고를 사람: 가족(지금 순서) 뒤에 "나". 통화 상대(`FamilyStore.contacts`)에는 넣지 않는다. */
    fun subjects(environment: AppEnvironment): List<FamilyContact> =
        environment.family.contacts + listOfNotNull(self(environment))

    fun selectMember(contact: FamilyContact) {
        if (selectedContactId == contact.id) return
        selectedContactId = contact.id
        pickedSelf = contact.id == SelfContactId
        selectedMember = contact.name
        selectedRelation = contact.relation
        weekOffset = 0
        pages = emptyMap()
        monthOffset = 0
        clearMonths()
        clearLockedContent()
        loading.clear()
        contentGeneration += 1
    }

    /**
     * 무료로 잠긴 탭에서도 보이는 것: 리포트 탭은 응급 안내(`/safety-notices`), 타임라인 탭은 「최근 통화」(`/calls` 한 번).
     * 잠긴 탭의 다른 불러오기([refresh]·[loadPage])는 건너뛴다.
     */
    suspend fun loadLockedContent(environment: AppEnvironment) {
        if (environment.settings.isGuestMode) return
        resolveSelection(environment)
        val parentId = selectedContact(environment)?.userId ?: return
        val generation = contentGeneration
        val api = environment.api
        if (selectedTabIndex == 0) {
            // 옛 서버(404)·오류·공유 꺼짐(403)이면 조용히 그리지 않는다
            val notices = orNull { safetyNotices(api.safetyNotices(parentId)) } ?: emptyList()
            if (generation == contentGeneration) lockedSafetyNotices = notices
            return
        }
        val state = try {
            // 날짜 없이 받아 앱에서 최근 20건만
            RecentCallsState.Loaded(RecentCalls.rows(api.calls(parentId), environment.session.user?.id))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.isNotShared) RecentCallsState.NotShared else RecentCallsState.Failed(e.message ?: "요청을 처리하지 못했어요")
        }
        if (generation == contentGeneration) recentCalls = state
    }

    private fun clearLockedContent() {
        recentCalls = RecentCallsState.Loading
        lockedSafetyNotices = emptyList()
    }

    private fun clearMonths() {
        months = emptyMap()
        loadingMonths.clear()
    }

    /**
     * 이용 기록 `report_view`: 사람이 리포트 화면에 들어왔거나 보는 사람을 바꿨다([code] = DIRECT·NOTIFICATION).
     * 자동 새로 고침·주 넘기기·당겨서 새로 고침은 부르지 않는다. 타임라인 탭은 남기지 않는다.
     */
    fun recordReportView(environment: AppEnvironment, code: String) {
        if (selectedTabIndex != 0) return
        // 잠긴 탭(무료)은 리포트를 본 것이 아니다
        if (environment.billing.isLocked) {
            pendingReportView = null
            return
        }
        // 가족 목록을 기다리는 알림 열람(NOTIFICATION)은 그사이 사람을 바꿔도 DIRECT 로 덮지 않는다
        pendingReportView = if (pendingReportView == AppEventCode.NOTIFICATION) AppEventCode.NOTIFICATION else code
        recordPendingReportView(environment)
    }

    /** 가족 목록을 받기 전에 잠깐 고른 "나"로 남기지 않게, 목록을 받은 뒤(가족이 없으면 바로) 보고 있는 사람으로 남긴다. */
    fun recordPendingReportView(environment: AppEnvironment) {
        val code = pendingReportView ?: return
        if (environment.billing.isLocked) {
            pendingReportView = null
            return
        }
        if (!environment.family.isLoaded) return
        val subjectId = selectedContact(environment)?.userId ?: return
        pendingReportView = null
        environment.events.record(AppEvents.REPORT_VIEW, code = code, subjectId = subjectId)
    }

    suspend fun refresh(environment: AppEnvironment, forceReload: Boolean = false) {
        resolveSelection(environment)
        // 잠긴 탭(결제가 켜져 있고 무료)은 불러오지 않는다. 요금제를 모르면 그대로 불러 리포트의 402 로 잠금을 안다.
        // 잠금이 풀리면 화면이 다시 부른다
        if (environment.billing.isLocked) return
        // 리포트 「월간」을 보고 있으면 그 달만 불러온다(주는 「주간」으로 돌아올 때 이 함수가 다시 부른다)
        if (selectedTabIndex == 0 && reportPeriod == ReportPeriod.Monthly) {
            loadMonth(environment, forceReload)
            return
        }
        val generation = contentGeneration

        if (environment.settings.isGuestMode) {
            val anchor = weekOffset
            listOf(anchor, anchor - 1, anchor + 1).filter { it <= 0 }.forEach(::loadGuestPage)
            return
        }

        val context = loadContext(environment)
        if (context == null) {
            if (generation != contentGeneration) return
            setLoadFailure(weekOffset, environment)
            return
        }
        if (generation != contentGeneration) return

        val anchor = weekOffset
        // 강제 새로고침은 지금 주만 다시 받는다. 다른 주는 공유를 다시 켠 뒤처럼 낡았을 수 있어 버리고, 보일 때 다시 받는다
        if (forceReload) pages = pages.filterKeys { it == anchor }
        val offsets = if (forceReload) listOf(anchor) else listOf(anchor, anchor - 1, anchor + 1)
        for (offset in offsets) {
            if (offset > 0) continue
            load(offset, context, generation, forceReload)
        }
    }

    /**
     * 앱으로 돌아왔을 때: 그사이 가족이 공유를 껐거나 다시 켰으면 불러 둔 주를 모두 버리고 다시 읽는다(공유는 주마다가 아니라 사람마다 꺼진다).
     * 바뀌지 않았으면 화면을 건드리지 않게, 지금 주의 리포트와 통화 목록이 열리는지만 조용히 묻는다.
     */
    suspend fun revalidateSharing(environment: AppEnvironment) {
        if (environment.settings.isGuestMode || environment.billing.isLocked) return
        val contact = selectedContact(environment)
        val parentId = contact?.userId ?: return
        if (contact.id == SelfContactId) return
        val offset = weekOffset
        val page = pages[offset]?.takeIf { it.isLoaded } ?: return
        val generation = contentGeneration
        val api = environment.api
        val bounds = TimelineWeekPage.bounds(offset)

        val report = ApiError.accessCheck { api.report(parentId, date = TimelineWeekPage.isoDate.format(bounds.anchor)) }
        val calls = ApiError.accessCheck {
            api.calls(
                parentId,
                from = TimelineWeekPage.isoDate.format(bounds.start),
                to = TimelineWeekPage.isoDate.format(bounds.end),
            )
        }
        if (generation != contentGeneration) return
        val reportChanged = report != null && report.first != page.reportNotShared
        val timelineChanged = calls != null && calls.first != page.timelineNotShared
        if (!reportChanged && !timelineChanged) return

        pages = emptyMap()
        clearMonths()
        loading.clear()
        contentGeneration += 1
        refresh(environment)
    }

    /**
     * 리포트 「월간」의 지금 달([monthOffset]): `period=MONTHLY`, 날짜는 그 달 1일. 잠긴 탭(무료)은 건너뛴다.
     * 무료(402)·공유 꺼짐(403)·실패는 주와 같은 칸에 적는다.
     */
    suspend fun loadMonth(environment: AppEnvironment, forceReload: Boolean = false) {
        resolveSelection(environment)
        if (environment.billing.isLocked) return
        val offset = monthOffset
        if (offset > 0 || offset in loadingMonths) return
        if (!forceReload && months[offset]?.isLoaded == true) return
        if (forceReload) months = months.filterKeys { it == offset }
        val month = MonthlyReportPage.month(offset)
        val today = TimelineWeekPage.today()

        if (environment.settings.isGuestMode) {
            val sample = MonthlyReport.sample(selectedRelation, selectedMember, month, today)
            months = months + (offset to MonthlyReportPage(offset, sample, isLoaded = true))
            return
        }

        val generation = contentGeneration
        val contact = selectedContact(environment)
        val parentId = contact?.userId
        if (contact == null || parentId == null) {
            months = months + (offset to MonthlyReportPage(offset, isLoaded = true, reportError = environment.family.loadError))
            return
        }
        loadingMonths += offset
        try {
            months = months + (offset to (months[offset] ?: MonthlyReportPage(offset)).copy(isLoaded = false))
            val api = environment.api
            val page = try {
                val dto = api.report(parentId, period = "MONTHLY", date = TimelineWeekPage.isoDate.format(month.atDay(1)))
                // 음향 추세는 그 달 통화마다의 말씀 속도
                val trend = dto.acousticTrends.firstOrNull { it.metric == "SPEECH_RATE" }
                    ?.takeIf { dto.analyzedCallCount > 0 }
                    ?.let { TrendSeries.from(it, baselines(api, parentId)["SPEECH_RATE"]) }
                val report = MonthlyReport.fromDto(dto, month, contact.name, contact.id == SelfContactId, trend, today)
                MonthlyReportPage(offset, report, isLoaded = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                when {
                    e.isNotShared -> MonthlyReportPage(offset, isLoaded = true, reportNotShared = true)
                    e is ApiError && e.isPremiumRequired -> MonthlyReportPage(offset, isLoaded = true, reportPremiumRequired = true)
                    else -> MonthlyReportPage(offset, isLoaded = true, reportError = e.message)
                }
            }
            if (generation != contentGeneration) return
            months = months + (offset to page)
        } finally {
            if (generation == contentGeneration) loadingMonths -= offset
        }
    }

    suspend fun loadPage(offset: Int, environment: AppEnvironment, forceReload: Boolean = false) {
        resolveSelection(environment)
        if (environment.billing.isLocked) return
        val generation = contentGeneration

        if (environment.settings.isGuestMode) {
            loadGuestPage(offset)
            return
        }

        if (offset > 0) return
        val context = loadContext(environment)
        if (context == null) {
            if (generation != contentGeneration) return
            setLoadFailure(offset, environment)
            return
        }
        if (generation != contentGeneration) return
        load(offset, context, generation, forceReload)
    }

    private fun setLoadFailure(offset: Int, environment: AppEnvironment) {
        pages = pages + (
            offset to TimelineWeekPage(
                offset = offset,
                isLoaded = true,
                reportError = environment.family.loadError,
                timelineError = environment.family.loadError,
            )
            )
    }

    private fun loadGuestPage(offset: Int) {
        if (offset > 0 || pages[offset]?.isLoaded == true) return
        pages = pages + (
            offset to TimelineWeekPage(
                offset = offset,
                report = WeeklyReport.sample(selectedRelation, offset),
                entries = if (offset >= -3) listOf(CallTimelineEntry.sample(offset, selectedRelation)) else emptyList(),
                isLoaded = true,
            )
            )
    }

    private class Context(
        val parentId: String,
        val api: CollogApi,
        val baselines: Map<String, BaselineDto>,
        val history: WeeklySpeechHistory,
        val usualCallMinutes: Int?,
        /** 로그인한 나. 분석에서 빠진 통화는 내가 낀 통화만 추출 결과를 읽을 수 있다. */
        val userId: String?,
    )

    private suspend fun loadContext(environment: AppEnvironment): Context? {
        val parentId = selectedContact(environment)?.userId ?: return null
        val api = environment.api

        val baselines = baselines(api, parentId)

        val history = historyCache.getOrPut(parentId) { WeeklySpeechHistory(api, parentId, baselines["SPEECH_RATE"]) }
        val usualMinutes = if (usualMinutesCache.containsKey(parentId)) {
            usualMinutesCache[parentId]
        } else {
            val usual = usualCallMinutes(orNull { api.calls(parentId) } ?: emptyList())
            usualMinutesCache[parentId] = usual
            usual
        }

        return Context(parentId, api, baselines, history, usualMinutes, environment.session.user?.id)
    }

    /** 준비된 평소 범위(ROLLING). 사람마다 한 번만 받는다. 못 받으면 빈 값. */
    private suspend fun baselines(api: CollogApi, parentId: String): Map<String, BaselineDto> =
        baselineCache[parentId] ?: run {
            val loaded = (orNull { api.baselines(parentId) } ?: emptyList())
                .filter { it.kind == "ROLLING" && it.isReady }
                .associateBy { it.metric }
            baselineCache[parentId] = loaded
            loaded
        }

    private fun resolveSelection(environment: AppEnvironment) {
        val contact = selectedContact(environment)
        if (contact == null) {
            if (selectedContactId != null) {
                selectedContactId = null
                selectedRelation = null
                pages = emptyMap()
                clearMonths()
                clearLockedContent()
                loading.clear()
                contentGeneration += 1
            }
            selectedMember = environment.session.user?.let { it.nickname ?: it.name } ?: selectedMember
            return
        }
        if (selectedContactId != contact.id) {
            pages = emptyMap()
            clearMonths()
            clearLockedContent()
            loading.clear()
            contentGeneration += 1
        }
        selectedContactId = contact.id
        selectedMember = contact.name
        selectedRelation = contact.relation
    }

    private fun selectedContact(environment: AppEnvironment): FamilyContact? {
        val contacts = environment.family.contacts
        val self = self(environment)
        if (pickedSelf && self != null) return self
        return contacts.firstOrNull { it.id == selectedContactId } ?: contacts.firstOrNull()
            // 가족이 없으면 나를 본다. 가족 목록을 못 불러온 때는 그 오류를 보인다
            ?: self?.takeIf { environment.family.loadError == null }
    }

    /** 분석 대상으로서의 나(`/parents/{내 id}/...`). 둘러보기에는 없다. */
    private fun self(environment: AppEnvironment): FamilyContact? {
        if (environment.settings.isGuestMode) return null
        val user = environment.session.user ?: return null
        return FamilyContact(id = SelfContactId, userId = user.id, name = "나", relation = "", lastCallText = "")
    }

    private suspend fun load(
        offset: Int,
        context: Context,
        generation: Int,
        forceReload: Boolean = false,
    ) {
        val parentId = context.parentId
        val api = context.api
        val baselines = context.baselines
        if (generation != contentGeneration) return
        if (offset in loading) return
        if (!forceReload && pages[offset]?.isLoaded == true) return
        loading += offset
        try {
            val bounds = TimelineWeekPage.bounds(offset)
            var page = pages[offset] ?: TimelineWeekPage(offset)
            page = page.copy(
                reportError = null,
                timelineError = null,
                reportNotShared = false,
                timelineNotShared = false,
                reportPremiumRequired = false,
                isLoaded = false,
            )
            pages = pages + (offset to page)

            try {
                val dto = api.report(parentId, date = TimelineWeekPage.isoDate.format(bounds.anchor))
                // 새 피그마 음향 추세: 최근 6주 주별 평균(통화가 없는 주는 건너뜀)
                context.history.record(offset, dto)
                val trend = if (dto.analyzedCallCount > 0) context.history.trend(offset) else null

                page = page.copy(report = WeeklyReport.fromDto(dto, trend))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                page = when {
                    e.isNotShared -> page.copy(reportNotShared = true)
                    e is ApiError && e.isPremiumRequired -> page.copy(reportPremiumRequired = true)
                    else -> page.copy(reportError = e.message)
                }
            }

            try {
                val content = entries(parentId, api, baselines, bounds, context.usualCallMinutes, context.userId)
                val previous = TimelineWeekPage.bounds(offset - 1)
                val previousCalls = orNull {
                    api.calls(
                        parentId,
                        from = TimelineWeekPage.isoDate.format(previous.start),
                        to = TimelineWeekPage.isoDate.format(previous.end),
                    )
                }
                page = page.copy(
                    calls = content.first,
                    entries = content.second,
                    report = page.report.withCallStats(content.first, previousCalls),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                page = if (e.isNotShared) page.copy(timelineNotShared = true) else page.copy(timelineError = e.message)
            }
            if (selectedTabIndex == 0) page = page.copy(lifeRecord = lifeRecord(api, parentId, bounds))
            if (selectedTabIndex == 1 && notesSupported && !page.timelineNotShared) page = page.copy(notes = notes(api, parentId, bounds))
            if (generation != contentGeneration) return
            pages = pages + (offset to page.copy(isLoaded = true))
        } finally {
            if (generation == contentGeneration) loading -= offset
        }
    }

    private suspend fun entries(
        parentId: String,
        api: CollogApi,
        baselines: Map<String, BaselineDto>,
        bounds: WeekBounds,
        usualCallMinutes: Int?,
        userId: String?,
    ): Pair<List<CallSummaryDto>, List<CallTimelineEntry>> {
        val calls = api.calls(
            parentId,
            from = TimelineWeekPage.isoDate.format(bounds.start),
            to = TimelineWeekPage.isoDate.format(bounds.end),
        )
        // 짧아서 분석에서 빠진 통화도 서버가 요약을 남겼으면 보인다. 최근 것부터 5개까지.
        // 빠진 통화의 추출 결과는 통화한 두 사람만 읽을 수 있어(다른 사람은 403) 내가 낀 통화만 묻는다
        val candidates = calls.filter {
            it.isAnalyzed || (it.isAnalysisExcluded && userId != null && userId in listOf(it.parentId, it.childId))
        }
        if (candidates.isEmpty()) return calls to emptyList()

        val result = mutableListOf<CallTimelineEntry>()
        for (call in candidates) {
            if (result.size >= 5) break
            val bundle = if (call.isAnalyzed) {
                coroutineScope {
                    val features = async { orNull { api.acousticFeatures(call.callId) } }
                    val extraction = async { orNull { api.extraction(call.callId) } }
                    val transcript = async { orNull { api.transcript(call.callId) } }
                    CallAnalysisBundle(call, features.await(), extraction.await(), transcript.await())
                }
            } else {
                // 음향 지표·되물음은 없으므로 요약만 받는다. 요약이 없으면(404 포함) 지금처럼 숨긴다
                val extraction = orNull { api.extraction(call.callId) }
                if (extraction?.summary.isNullOrBlank()) continue
                CallAnalysisBundle(call, features = null, extraction = extraction, transcript = null)
            }
            result += CallTimelineEntry.fromBundle(bundle, baselines, usualCallMinutes)
        }

        return calls to result
    }

    /**
     * 리포트 「생활 기록」: 그 주 끝(이번 주는 오늘)까지 30일을 받아 7일 막대와 최근 측정값을 만든다.
     * 서버에 아직 API 가 없거나(404) 공유가 막혔으면 null 이라 카드를 숨긴다.
     */
    private suspend fun lifeRecord(api: CollogApi, parentId: String, bounds: WeekBounds): LifeRecord? {
        val today = TimelineWeekPage.healthToday()
        val end = minOf(bounds.end, today)
        val dto = orNull {
            api.parentHealthDaily(
                parentId,
                from = TimelineWeekPage.isoDate.format(end.minusDays(29)),
                to = TimelineWeekPage.isoDate.format(end),
            )
        } ?: return null
        return LifeRecord.from(dto, end, today)
    }

    /** 그 주의 직접 기록. 옛 서버(404)면 버튼을 숨기고, 그 밖의 실패는 빈 목록. */
    private suspend fun notes(api: CollogApi, parentId: String, bounds: WeekBounds): List<SymptomNoteDto> = try {
        api.symptomNotes(
            parentId,
            from = TimelineWeekPage.isoDate.format(bounds.start),
            to = TimelineWeekPage.isoDate.format(bounds.end),
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (e is ApiError.Server && e.status == 404) notesSupported = false
        emptyList()
    }

    /**
     * 「직접 기록」 저장(계획서 ④): 지금 고른 사람에게 남긴다. 성공하면 null, 실패하면 보일 문구.
     * 동의 없음(409)·하루 50건(429)·날짜·글(422)은 서버 문구 그대로, 옛 서버(404)는 「아직 준비 중이에요」.
     */
    suspend fun addNote(environment: AppEnvironment, observedOn: LocalDate, category: NoteCategory, text: String): String? {
        val parentId = selectedContact(environment)?.userId ?: return "요청을 처리하지 못했어요"
        val note = try {
            environment.api.createSymptomNote(parentId, TimelineWeekPage.isoDate.format(observedOn), category.rawValue, text.trim())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return if (e is ApiError.Server && e.status == 404) "아직 준비 중이에요" else e.message ?: "요청을 처리하지 못했어요"
        }
        if (parentId != selectedContact(environment)?.userId) return null
        val date = note.observedDate ?: observedOn
        pages = pages.mapValues { (offset, page) ->
            val bounds = TimelineWeekPage.bounds(offset)
            if (!page.isLoaded || date !in bounds.start..bounds.end) return@mapValues page
            // 같은 날이면 방금 쓴 것이 먼저(서버 순서: 날짜 최신순 → 쓴 시각 최신순)
            page.copy(notes = (listOf(note) + page.notes).sortedByDescending { it.observedOn })
        }
        return null
    }

    /** 내 직접 기록 지우기. 이미 없으면(404) 지운 것으로 본다. 실패하면 false 라 그대로 둔다. */
    suspend fun deleteNote(environment: AppEnvironment, note: SymptomNoteDto): Boolean {
        try {
            environment.api.deleteSymptomNote(note.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!(e is ApiError.Server && e.status == 404)) return false
        }
        pages = pages.mapValues { (_, page) -> page.copy(notes = page.notes.filterNot { it.id == note.id }) }
        return true
    }

    /** 새 피그마 「평소 N분」: 분석된 최근 통화(최대 10건)의 평균 길이. 3건 미만이면 null. */
    private fun usualCallMinutes(calls: List<CallSummaryDto>): Int? {
        val recent = calls.filter { it.isAnalyzed && (it.durationSec ?: 0) > 0 }
            .sortedByDescending { it.startedAt }
            .take(10)
        if (recent.size < 3) return null
        return (recent.sumOf { it.durationSec ?: 0 } / recent.size + 59) / 60
    }

    /** 가족이 「가족 공유 데이터 범위」에서 그 항목 공유를 끄면 대상(`/parents/{id}/...`) 요청이 403 이다. */
    private val Exception.isNotShared: Boolean get() = this is ApiError.Server && status == 403

    /** Swift `try?`: 실패하면 null. 취소는 삼키지 않는다. */
    private suspend fun <T> orNull(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    companion object {
        /** "나" 항목의 id. 가족 구성원 id(UUID)와 겹치지 않는다. 탭은 사용자마다 새로 그려지므로 고정값이어도 된다. */
        const val SelfContactId = "self"
    }
}
