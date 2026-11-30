package live.collog.app.app

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import live.collog.app.config.LocalAppEnvironment
import live.collog.app.features.auth.viewmodels.AuthFlowViewModel
import live.collog.app.features.auth.views.IntroScreen
import live.collog.app.features.auth.views.OnboardingScreen
import live.collog.app.features.auth.views.PASS_ENABLED
import live.collog.app.features.auth.views.PassVerificationScreen
import live.collog.app.features.auth.views.SignUpConditionsScreen
import live.collog.app.features.auth.views.SignUpScreen
import live.collog.app.features.auth.views.ConsentScreen
import live.collog.app.features.auth.views.TermsScreen
import live.collog.app.features.billing.views.PaywallSheetHost
import live.collog.app.features.call.models.CallPhase
import live.collog.app.features.call.services.CallCenter
import live.collog.app.features.call.services.LocalCallCenter
import live.collog.app.features.call.services.prepareCallPermissions
import live.collog.app.features.call.services.registerDeviceIfPossible
import live.collog.app.features.call.services.resumePendingUploads
import live.collog.app.features.call.services.toggleMute
import live.collog.app.features.call.services.toggleSpeaker
import live.collog.app.features.call.services.updateNotificationAuthorization
import live.collog.app.features.call.services.updateQuestionVoicePreference
import live.collog.app.features.call.viewmodels.CallLauncherModel
import live.collog.app.features.call.views.ActiveCallScreen
import live.collog.app.features.call.views.CallErrorAlert
import live.collog.app.features.call.views.CallLauncherOverlay
import live.collog.app.features.call.views.CallScreen
import live.collog.app.features.call.views.EndedCallScreen
import live.collog.app.features.health.services.LocalHealthLink
import live.collog.app.features.health.views.HealthLinkSheetHost
import live.collog.app.features.home.models.FamilyContact
import live.collog.app.features.home.views.HomeScreen
import live.collog.app.features.settings.views.SettingsScreen
import live.collog.app.features.timeline.views.CallAnalysisRoute
import live.collog.app.features.timeline.views.ReportTimelineScreen
import live.collog.app.shared.components.tabbar.BottomNavBar
import live.collog.app.shared.navigation.LocalNavigationManager
import live.collog.app.shared.navigation.LocalNavigationStore
import live.collog.app.shared.navigation.LocalTabManager
import live.collog.app.shared.navigation.MainTab
import live.collog.app.shared.navigation.NavigationStore
import live.collog.app.shared.navigation.TabManager
import live.collog.app.shared.ui.Haptics
import live.collog.app.shared.ui.OnChange
import live.collog.app.shared.ui.designsystem.CollogColors
import live.collog.app.shared.ui.designsystem.CollogType

/** iOS `RootView`. 가입 단계(AuthFlowViewModel)에 따라 화면을 고르고, 준비되면 탭 화면과 통화 화면을 띄운다. */
@Composable
fun RootScreen() {
    val environment = LocalAppEnvironment.current
    val callCenter = LocalCallCenter.current
    val healthLink = LocalHealthLink.current
    val context = LocalContext.current
    val tabManager = remember { TabManager() }
    var navigation by remember { mutableStateOf(NavigationStore()) }
    val authFlow = remember { AuthFlowViewModel() }
    val launcher = remember { CallLauncherModel() }
    val scope = rememberCoroutineScope()

    var simulatedContact by remember { mutableStateOf<FamilyContact?>(null) }
    var simulatedPhase by remember { mutableStateOf(CallPhase.Connecting) }
    var simulationJob by remember { mutableStateOf<Job?>(null) }

    val isGuest = environment.settings.isGuestMode
    val resolve: () -> Unit = { scope.launch { authFlow.resolve(environment) } }

    fun endSimulatedCall() {
        simulationJob?.cancel()
        simulationJob = null
        simulatedContact = null
    }

    fun startSimulatedCall(contact: FamilyContact) {
        simulationJob?.cancel()
        simulatedPhase = CallPhase.Connecting
        simulatedContact = contact
        simulationJob = scope.launch {
            delay(1_600)
            simulatedPhase = CallPhase.Ringing
            delay(2_000)
            simulatedPhase = CallPhase.Active
            Haptics.commit()
        }
    }

    fun startCall(contact: FamilyContact) {
        if (isGuest) {
            startSimulatedCall(contact)
            return
        }
        val userId = contact.userId ?: return
        callCenter.startOutgoingCall(
            calleeId = userId,
            name = contact.name,
            questions = environment.family.questions(contact).map { it.text },
        )
    }

    LaunchedEffect(Unit) { authFlow.resolve(environment) }
    OnChange(environment.session.isAuthenticated) { _, authenticated ->
        callCenter.sessionDidChange()
        // 앱을 보고 있는 채 로그인을 마쳤다: 그날 첫 실행으로 센다(하루 한 번 규칙은 그대로)
        if (authenticated) environment.events.recordAppOpen()
        if (!authenticated) {
            callCenter.endActiveCall()
            launcher.dismiss()
        }
        authFlow.resolve(environment)
    }
    OnChange(environment.settings.isGuestMode) { _, _ ->
        environment.family.reset()
        authFlow.resolve(environment)
    }
    OnChange(environment.session.user) { previous, current ->
        callCenter.sessionDidChange()
        if (previous == null || current == null) return@OnChange
        if (previous.familyId == current.familyId) return@OnChange
        launcher.dismiss()
        navigation = NavigationStore()
        tabManager.selectedTab = MainTab.Home
        authFlow.resolve(environment)
    }
    OnChange(environment.settings.callNotificationsEnabled) { _, _ -> callCenter.registerDeviceIfPossible() }
    OnChange(environment.settings.reportNotificationsEnabled) { _, _ -> callCenter.updateNotificationAuthorization() }
    OnChange(environment.settings.questionVoiceEnabled) { _, _ -> callCenter.updateQuestionVoicePreference() }
    // 이용 기록: 가입 단계 화면에 처음 들어올 때(단계마다 설치당 한 번)
    OnChange(authFlow.step) { previous, current ->
        AuthFlowViewModel.onboardingStep(previous, current)?.let(environment.events::recordOnboardingStep)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        // 이용 기록: 그날 첫 실행을 남기고, 쌓인 기록(꺼진 앱에서 받은 전화 등)을 보낸다
        environment.events.recordAppOpen()
        environment.events.flush()
        // 몇 분 넘게 지난 통화의 한 줄 질문은 묻지 않는다
        callCenter.dropExpiredPostCallQuestion()
        if (environment.session.isAuthenticated) {
            callCenter.resumePendingUploads()
            callCenter.updateNotificationAuthorization()
            // 건강 앱 요약은 앱이 앞으로 올 때 하루 한 번 이하로 보낸다(가입을 마친 뒤에만)
            if (authFlow.step == AuthFlowViewModel.Step.Ready) scope.launch { healthLink.syncIfDue(environment) }
        }
    }
    // OnChange는 첫 그림의 값을 건너뛰어, 꺼진 앱에서 알림을 눌러 그리기 전에 오른 번호를 놓친다.
    LaunchedEffect(environment.reportNotificationRevision) {
        val revision = environment.reportNotificationRevision
        if (revision == environment.openedReportNotificationRevision) return@LaunchedEffect
        environment.openedReportNotificationRevision = revision
        navigation.popToRoot(MainTab.Report)
        // 알림의 통화 분석 화면을 리포트 탭 위에 연다. 통화 번호가 없으면 리포트 탭만 연다.
        environment.openedReportCallId?.let { navigation.manager(MainTab.Report).push(CallAnalysisRoute(it)) }
        tabManager.selectedTab = MainTab.Report
    }

    CallErrorAlert(callCenter)
    CompositionLocalProvider(LocalTabManager provides tabManager, LocalNavigationStore provides navigation) {
        Box(Modifier.fillMaxSize().background(CollogColors.gray50)) {
            Crossfade(authFlow.step, animationSpec = tween(200), label = "auth") { step ->
                when (step) {
                    AuthFlowViewModel.Step.Launching -> Box(Modifier.fillMaxSize().background(CollogColors.gray50))
                    AuthFlowViewModel.Step.Intro -> IntroScreen { authFlow.advance(AuthFlowViewModel.Step.Onboarding) }
                    AuthFlowViewModel.Step.Onboarding -> {
                        // 로그인 화면에서 뒤로 가면 시작 장으로 돌아간다(로그인 화면의 장 넘김 뒤로 가기가 먼저 받는다)
                        BackHandler { authFlow.advance(AuthFlowViewModel.Step.Intro) }
                        OnboardingScreen {
                            callCenter.registerDeviceIfPossible()
                            if (environment.session.isAuthenticated) {
                                callCenter.updateNotificationAuthorization()
                                callCenter.prepareCallPermissions()
                            }
                            resolve()
                        }
                    }
                    AuthFlowViewModel.Step.Terms -> TermsScreen { authFlow.advance(AuthFlowViewModel.Step.Consent) }
                    AuthFlowViewModel.Step.Consent -> {
                        // 통화 분석 동의(iOS ConsentView 와 같은 화면). 동의하든 「동의 없이 통화 이용하기」든 가입은 이어진다.
                        BackHandler { authFlow.advance(AuthFlowViewModel.Step.Terms) }
                        ConsentScreen {
                            if (PASS_ENABLED) authFlow.advance(AuthFlowViewModel.Step.Pass) else resolve()
                        }
                    }
                    AuthFlowViewModel.Step.Pass -> PassVerificationScreen(
                        onBack = { authFlow.advance(AuthFlowViewModel.Step.Consent) },
                        onVerify = null,
                    )
                    AuthFlowViewModel.Step.SignUp -> SignUpScreen(
                        onBack = { authFlow.advance(AuthFlowViewModel.Step.Terms) },
                        onCompleted = resolve,
                    )
                    AuthFlowViewModel.Step.Conditions -> SignUpConditionsScreen(
                        onBack = { authFlow.advance(AuthFlowViewModel.Step.SignUp) },
                        onCompleted = resolve,
                    )
                    AuthFlowViewModel.Step.Ready -> {
                        val identity = if (isGuest) "guest" else environment.session.user?.id.orEmpty()
                        key(identity) {
                            MainTabs(
                                tabManager = tabManager,
                                navigation = navigation,
                                launcher = launcher,
                                isGuest = isGuest,
                                onStartCall = ::startCall,
                            )
                        }
                    }
                }
            }

            val activeCall = callCenter.activeCall
            val endedCall = callCenter.postCallQuestion
            AnimatedVisibility(
                visible = activeCall != null || endedCall != null,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                if (activeCall != null) {
                    // iOS fullScreenCover처럼 통화 화면은 뒤로 가기로 닫히지 않는다.
                    BackHandler {}
                    ActiveCallScreen(callCenter, activeCall)
                } else if (endedCall != null) {
                    // 통화 뒤 한 줄 질문: 뒤로 가기는 답하지 않고 닫는다
                    BackHandler { callCenter.dismissPostCallQuestion() }
                    EndedCallScreen(callCenter, endedCall)
                }
            }

            AnimatedVisibility(
                visible = activeCall == null && simulatedContact != null,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                val contact = simulatedContact
                if (contact != null) {
                    BackHandler { endSimulatedCall() }
                    CallScreen(
                        peerName = contact.name,
                        phase = simulatedPhase,
                        questions = environment.family.questions(contact).map { it.text },
                        notice = "체험 모드입니다. 통화 화면만 미리 보여드려요",
                        onEnd = ::endSimulatedCall,
                    )
                }
            }
        }
    }
}

@Composable
private fun MainTabs(
    tabManager: TabManager,
    navigation: NavigationStore,
    launcher: CallLauncherModel,
    isGuest: Boolean,
    onStartCall: (FamilyContact) -> Unit,
) {
    val environment = LocalAppEnvironment.current
    val healthLink = LocalHealthLink.current
    val family = environment.family
    val scope = rememberCoroutineScope()

    fun syncLauncher() {
        val callable = family.callableContacts
        launcher.configure(
            targets = if (isGuest || callable.isEmpty()) family.contacts else callable,
            questions = family.selectedQuestionTexts,
        )
    }

    fun reselect(tab: MainTab) {
        val isAtRoot = navigation.isAtRoot(tab)
        navigation.popToRoot(tab)
        if (isAtRoot) tabManager.reselect(tab)
    }

    LaunchedEffect(Unit) {
        family.refresh(environment)
        syncLauncher()
    }
    LaunchedEffect(Unit) {
        healthLink.ensureStatus(environment)
        healthLink.syncIfDue(environment)
    }
    // 결제: 처음 보일 때와 앱으로 돌아올 때마다 요금제를 읽는다. 서버가 결제를 켰을 때만 그 계정으로 RevenueCat 을 켠다(둘러보기는 쓰지 않음)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { environment.billing.load(environment) } }
    // 가족에 들어가거나 빠지면 요금제가 바뀐다(가족 중 한 명이 결제하면 가족 모두 프리미엄)
    OnChange(environment.session.familyId) { _, _ -> scope.launch { environment.billing.load(environment) } }
    OnChange(family.contacts) { _, _ -> syncLauncher() }
    OnChange(family.selectedQuestionTexts) { _, _ -> syncLauncher() }

    val tab = tabManager.selectedTab
    val manager = navigation.manager(tab)
    BackHandler(enabled = manager.path.isNotEmpty()) { manager.pop() }
    BackHandler(enabled = launcher.isPresented) { launcher.dismiss() }

    val navigationBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.fillMaxSize().background(CollogColors.gray50)) {
        Column(Modifier.fillMaxSize().padding(bottom = BottomNavBar.barHeight + navigationBarInset)) {
            Crossfade(tab to environment.reportNotificationRevision, animationSpec = tween(180), label = "tab") { (shown, _) ->
                CompositionLocalProvider(LocalNavigationManager provides navigation.manager(shown)) {
                    when (shown) {
                        MainTab.Home -> HomeScreen()
                        MainTab.Report -> ReportTimelineScreen(initialTabIndex = 0)
                        MainTab.Timeline -> ReportTimelineScreen(initialTabIndex = 1)
                        MainTab.Settings -> SettingsScreen()
                    }
                }
            }
        }

        // 열릴 때는 오버레이가 자기 애니메이션을 돌리고, 닫힐 때만 여기서 서서히 지운다.
        AnimatedVisibility(
            visible = launcher.isPresented,
            enter = EnterTransition.None,
            exit = fadeOut(tween(160)),
        ) {
            CallLauncherOverlay(
                model = launcher,
                anchorInset = BottomNavBar.anchorInset,
                notice = if (isGuest) "체험 모드입니다. 통화 화면만 미리 보여드려요" else null,
                onSelect = { index -> launcher.select(index)?.let(onStartCall) },
                onDismiss = { launcher.dismiss() },
            )
        }

        BottomNavBar(
            selection = tab,
            onSelectionChange = { tabManager.selectedTab = it },
            launcher = launcher,
            onLaunch = onStartCall,
            onReselect = ::reselect,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
        )

        // 설정·홈·리포트의 「건강 앱 연결」이 여는 시트. 권한 창 결과를 받으려고 탭 화면에 늘 둔다.
        HealthLinkSheetHost()
        // 설정 「구독 관리」·잠금 화면·분량 초과 안내가 여는 결제 화면
        PaywallSheetHost()
    }
}
