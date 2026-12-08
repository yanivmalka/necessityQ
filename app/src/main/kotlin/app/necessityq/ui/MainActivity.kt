package app.necessityq.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.SideEffect
import androidx.compose.animation.core.updateTransition
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.launch
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.necessityq.domain.ListMode
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import app.necessityq.ui.icons.Icons
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.necessityq.NecessityApp
import app.necessityq.domain.Session

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels {
        AppViewModel.factory((application as NecessityApp).container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        AdsConsent.gather(this)
        // the "no ads" subscription: what the account owns, and the plans Play offers
        app.necessityq.platform.Billing.start(this)
        setContent {
            val bright by vm.brightTheme.collectAsStateWithLifecycle()
            val palette by vm.palette.collectAsStateWithLifecycle()
            NecessityTheme(bright, palette) {
                // a themed ground for the whole app, so text everywhere (also in full-page dialogs such as a
                // צ'אט פוד conversation) takes the theme's ink: light on the dark theme, dark on the light one
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) { Root(vm) }
                CrashReportDialog()
            }
        }
        openChatFrom(intent)
        joinFrom(intent)
        receiptLinkFrom(intent)
        receiptFileFrom(intent)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        openChatFrom(intent)
        joinFrom(intent)
        receiptLinkFrom(intent)
        receiptFileFrom(intent)
    }

    /** A receipt's PDF, or a picture of it, shared to the app: read, and its products come up to confirm. */
    private fun receiptFileFrom(intent: android.content.Intent?) {
        val i = intent ?: return
        val type = i.type ?: return
        if (i.action != android.content.Intent.ACTION_SEND || !(type == "application/pdf" || type.startsWith("image/"))) return
        @Suppress("DEPRECATION")
        val uri = i.getParcelableExtra<android.net.Uri>(android.content.Intent.EXTRA_STREAM) ?: return
        i.removeExtra(android.content.Intent.EXTRA_STREAM)
        vm.requestReceiptUri(uri, type)
    }

    /**
     * A digital-receipt link tapped in an SMS ("open with") or a text shared to the app: the receipt behind it is read,
     * and its products come up to confirm. A shared text with no receipt link says so.
     */
    private fun receiptLinkFrom(intent: android.content.Intent?) {
        val i = intent ?: return
        val isView = i.action == android.content.Intent.ACTION_VIEW
        // a shared file (a PDF, a picture) is [receiptFileFrom]'s; only shared text is looked at for a link
        if (i.action == android.content.Intent.ACTION_SEND && i.type?.startsWith("text/") != true) return
        val text = when (i.action) {
            android.content.Intent.ACTION_VIEW -> i.dataString
            android.content.Intent.ACTION_SEND -> i.getStringExtra(android.content.Intent.EXTRA_TEXT)
            else -> return
        }
        val link = app.necessityq.domain.ReceiptLinks.find(text)
        if (link == null) {
            // a view of some other address is not ours to answer; a shared text that is not a receipt link is
            if (!isView) { i.removeExtra(android.content.Intent.EXTRA_TEXT); vm.showMessage("לא נמצא קישור לקבלה בטקסט ששותף") }
            return
        }
        if (isView) i.data = null else i.removeExtra(android.content.Intent.EXTRA_TEXT)
        vm.requestReceiptLink(link)
    }

    /** A join link (necessityq://join?invite=…) offers to join that household, in one tap; the link works once. */
    private fun joinFrom(intent: android.content.Intent?) {
        val token = app.necessityq.domain.JoinLinks.tokenFrom(intent?.dataString) ?: return
        intent?.data = null
        vm.requestJoin(token)
    }

    /** A tapped צ'אט פוד notification opens its conversation. */
    private fun openChatFrom(intent: android.content.Intent?) {
        val itemId = intent?.getStringExtra(app.necessityq.platform.MentionAlerter.EXTRA_ITEM_ID) ?: return
        val itemName = intent.getStringExtra(app.necessityq.platform.MentionAlerter.EXTRA_ITEM_NAME).orEmpty()
        intent.removeExtra(app.necessityq.platform.MentionAlerter.EXTRA_ITEM_ID)
        vm.requestOpenChat(itemId, itemName)
    }

    /**
     * Set while the app itself opens another screen (a photo picker, sharing, a link, the installer): stopping for it
     * is not the user leaving the app. Every launch from the activity (also through the activity-result launchers)
     * passes through [startActivityForResult].
     */
    private var openingOther = false

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun startActivityForResult(intent: android.content.Intent, requestCode: Int, options: Bundle?) {
        openingOther = true
        super.startActivityForResult(intent, requestCode, options)
    }

    override fun onStart() {
        super.onStart()
        openingOther = false
        app.necessityq.platform.MentionAlerter.appVisible = true
        // Android often keeps the app in memory, so "opening" it is usually a return to the foreground
        vm.onForeground()
        // the supermarkets watched while the app is closed: registered again (a permission may have changed)
        vm.storeFencesTick.value++
    }

    override fun onStop() {
        app.necessityq.platform.MentionAlerter.appVisible = false
        vm.onBackground()
        // a new app icon waits until the user leaves the app (home, recents, back): switching it closes the app
        if (!isChangingConfigurations && !openingOther) app.necessityq.platform.AppIcons.applyPending(this)
        super.onStop()
    }
}

/** Screens of the app. The first four are the bottom-bar tabs; the rest open from the "הבית" hub. */
private enum class Dest(val title: String) {
    LIST("רשימה"), MENU("תפריט"), PRICES("מחירים"), HOME("הבית"),
    HOUSEHOLD("בני הבית ושיתוף"), MESSAGES("צ'אט פוד"), HISTORY("היסטוריה"), ACCOUNT("חשבון"),
    SETTINGS("הגדרות"), UPDATES("עדכונים"), ABOUT("אודות"),
    FAMILY_MEMBER("בן/בת משפחה"), HELP("עזרה"), SUGGESTIONS("הצעות שדחיתם"),
}

/** The bottom-bar tabs (their order, and the one the app opens on, are chosen in the settings). */
private val TABS = listOf(Dest.HOME, Dest.MENU, Dest.PRICES, Dest.LIST)

private val app.necessityq.domain.AppTab.dest: Dest
    get() = when (this) {
        app.necessityq.domain.AppTab.HOME -> Dest.HOME
        app.necessityq.domain.AppTab.MENU -> Dest.MENU
        app.necessityq.domain.AppTab.PRICES -> Dest.PRICES
        app.necessityq.domain.AppTab.LIST -> Dest.LIST
    }

/** The tab that is lit while a screen is open. */
private val Dest.tab: Dest
    get() = when (this) {
        Dest.LIST, Dest.MENU, Dest.PRICES -> this
        else -> Dest.HOME
    }

@Composable
private fun Root(vm: AppViewModel) {
    val session by vm.session.collectAsStateWithLifecycle()
    // system messages lie in layers: a new one does not hide (or drop) the previous one and its "ביטול"
    val systemMessages = remember { SystemMessagesState() }
    LaunchedEffect(Unit) { vm.messages.collect { systemMessages.show(it) } }
    LaunchedEffect(Unit) { vm.undo.collect { event -> systemMessages.show(event.text, event.undo, event.label) } }
    // the home-screen widget follows the list while the app is open (ListWidget)
    val widgetContext = LocalContext.current
    LaunchedEffect(Unit) {
        vm.snapshot.collect { snap ->
            if (snap != null) app.necessityq.platform.ListWidget.publish(widgetContext, app.necessityq.domain.ListWidgetText.of(snap.lines))
        }
    }

    // notifications (Android 13+) — asked in context (a second member, the first "חסר" or tag), once per run
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val permissionContext = LocalContext.current
    var notificationsAsked by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        vm.wantNotifications.collect {
            val granted = Build.VERSION.SDK_INT < 33 || androidx.core.content.ContextCompat.checkSelfPermission(
                permissionContext, Manifest.permission.POST_NOTIFICATIONS,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted && !notificationsAsked) {
                notificationsAsked = true
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // "install automatically when the download finishes": collected only while the app is on screen,
    // since Android does not let a backgrounded app open the installer
    val pendingInstall by vm.pendingInstall.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(pendingInstall) {
        val file = pendingInstall ?: return@LaunchedEffect
        vm.consumePendingInstall()
        if (file.exists()) startInstall(vm, context, file)
    }

    // the opening screen stays until the list and its prices are in (once per launch; kept across rotation)
    // ("הדגמת התחלה" shows it again: [AppViewModel.introRun] is bumped)
    val introRun by vm.introRun.collectAsStateWithLifecycle()
    var started by rememberSaveable(introRun) { mutableStateOf(false) }
    if (!started) {
        val step by vm.startupStep.collectAsStateWithLifecycle()
        val palette by vm.palette.collectAsStateWithLifecycle()
        StartupScreen(step, palette) { started = true }
        return
    }

    when (val s = session) {
        Session.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is Session.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(s.message) }
        is Session.SignedIn -> {
            val household = s.household
            val replay by vm.firstRunReplay.collectAsStateWithLifecycle()
            if (household == null || replay == AppViewModel.FirstRunReplay.ONBOARDING) {
                Scaffold(snackbarHost = { SystemMessagesHost(systemMessages) }) { padding ->
                    // a replayed first run shows the welcome page without creating anything
                    OnboardingScreen(vm, s.account, Modifier.padding(padding), demo = household != null)
                }
                // opened from a join link: one tap joins (the link is one-time)
                val pendingJoin by vm.pendingJoin.collectAsStateWithLifecycle()
                pendingJoin?.let { token ->
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = vm::consumeJoin,
                        title = { Text("הצטרפות לבית") },
                        text = { Text("להצטרף לרשימת הקניות של הבית שהזמין אתכם? הקישור חד-פעמי ויתבטל עם ההצטרפות.") },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = { vm.joinHousehold(token); vm.consumeJoin() }) { Text("הצטרפות") }
                        },
                        dismissButton = { androidx.compose.material3.TextButton(onClick = vm::consumeJoin) { Text("לא עכשיו") } },
                    )
                }
                return
            }
            val mode by vm.mode.collectAsStateWithLifecycle()
            // the app opens on the tab chosen in the settings (the list, unless changed)
            var dest by rememberSaveable { mutableStateOf(vm.startTab.value.dest) }
            /** Where the back arrow of a secondary page leads; null on the tabs. */
            var backTo by rememberSaveable { mutableStateOf<Dest?>(null) }
            // the settings tab to open on: notifications when coming from the household's notification row
            var settingsTab by rememberSaveable { mutableStateOf(SettingsTab.FEATURES) }
            /** The family member whose profile is open ("" = a new member). */
            var familyMember by rememberSaveable { mutableStateOf("") }
            val unread by vm.unreadTotal.collectAsStateWithLifecycle()
            val update by vm.update.collectAsStateWithLifecycle()
            var openChat by remember { mutableStateOf<Pair<String, String>?>(null) }
            val chatRequest by vm.openChatRequest.collectAsStateWithLifecycle()
            LaunchedEffect(chatRequest) {
                chatRequest?.let { openChat = it; vm.consumeOpenChatRequest() }
            }

            // the "תפריט" and "מחירים" tabs can be turned off (הגדרות ← יכולות): with both off, two tabs are left
            val features by vm.features.collectAsStateWithLifecycle()
            val tabOrder by vm.tabOrder.collectAsStateWithLifecycle()
            val tabs = remember(features, tabOrder) {
                tabOrder.map { it.dest }.filter { t ->
                    when (t) {
                        Dest.MENU -> app.necessityq.domain.Feature.MENU_TAB in features
                        Dest.PRICES -> app.necessityq.domain.Feature.PRICES_TAB in features
                        else -> true
                    }
                }
            }
            val startTab by vm.startTab.collectAsStateWithLifecycle()
            /** Where "back" from the other tabs leads, and where back leaves the app. */
            val startDest = startTab.dest.takeIf { it in tabs } ?: Dest.LIST
            val pager = rememberPagerState(initialPage = maxOf(0, tabs.indexOf(dest.tab))) { tabs.size }
            val scope = rememberCoroutineScope()
            // the tabs kept aside get a "back" that nothing presses; the tab on screen gets the activity's
            val realBack = LocalOnBackPressedDispatcherOwner.current!!
            val idleBack = remember(realBack) {
                object : OnBackPressedDispatcherOwner {
                    override val onBackPressedDispatcher = OnBackPressedDispatcher()
                    override val lifecycle: androidx.lifecycle.Lifecycle get() = realBack.lifecycle
                }
            }
            /** A recipe or other page is open inside the menu tab: swiping there belongs to that page, not to the tabs. */
            var menuInnerPage by remember { mutableStateOf(false) }

            /** The tab a tap is moving to, while the pager moves there (#140). */
            var jumpTo by remember { mutableStateOf<Int?>(null) }
            var tabJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

            fun go(d: Dest, from: Dest? = null) {
                // named in a freeze report: noted at the tap, before the screen is built (a freeze there is the build)
                app.necessityq.platform.FreezeWatchdog.screen(d.name)
                val page = tabs.indexOf(d)
                if (page >= 0 && pager.currentPage != page) {
                    // on the tabs the pager glides to the tab; from another page it is already in place when that page slides away
                    val onTabs = dest in tabs
                    tabJob?.cancel()
                    jumpTo = page
                    tabJob = scope.launch {
                        try {
                            if (onTabs) {
                                // a tab further away: jump next to it and glide the last step, so the tabs between are not built on the way
                                val from = pager.currentPage
                                if (kotlin.math.abs(page - from) > 1) pager.scrollToPage(if (page > from) page - 1 else page + 1)
                                pager.animateScrollToPage(page)
                            } else {
                                pager.scrollToPage(page)
                            }
                        } finally {
                            if (jumpTo == page) jumpTo = null
                        }
                    }
                }
                dest = d
                backTo = from
            }

            fun back() {
                val to = backTo ?: startDest
                // a page under "הבית" (the household, from a family member's profile) keeps its own way back
                go(to, from = if (to !in tabs && to.tab == Dest.HOME) Dest.HOME else null)
            }

            // the voice assistant was asked to open a screen ("תפתח את המחירים"); back leads to where it was asked
            LaunchedEffect(tabs) {
                vm.voiceScreen.collect { screen ->
                    val to = when (screen) {
                        app.necessityq.domain.VoiceScreen.LIST -> Dest.LIST
                        app.necessityq.domain.VoiceScreen.MENU -> Dest.MENU
                        app.necessityq.domain.VoiceScreen.PRICES -> Dest.PRICES
                        app.necessityq.domain.VoiceScreen.HOME -> Dest.HOME
                        app.necessityq.domain.VoiceScreen.HISTORY -> Dest.HISTORY
                        app.necessityq.domain.VoiceScreen.SETTINGS -> Dest.SETTINGS
                        app.necessityq.domain.VoiceScreen.MESSAGES -> Dest.MESSAGES
                        app.necessityq.domain.VoiceScreen.HELP -> Dest.HELP
                        app.necessityq.domain.VoiceScreen.HOUSEHOLD -> Dest.HOUSEHOLD
                    }
                    // a tab turned off in the settings is not opened
                    if (to in TABS && to !in tabs) vm.showMessage("${to.title}: הלשונית כבויה בהגדרות")
                    else go(to, from = if (to in tabs) null else dest)
                }
            }

            // a swipe between the tabs (as between WhatsApp's chats, updates, communities and calls) selects the tab it lands on
            LaunchedEffect(pager, tabs) {
                snapshotFlow { pager.settledPage }.collect { page ->
                    // a tapped tab is on its way: the pager pausing next to it (the jump before the last glide) is not a swipe
                    if (jumpTo != null) return@collect
                    val landed = tabs.getOrNull(page) ?: return@collect
                    if (dest in tabs && dest != landed) go(landed)
                }
            }
            // a tab that was turned off is not where the app stays
            LaunchedEffect(tabs) {
                if (dest in TABS && dest !in tabs) go(startDest)
            }

            val shoppingOnList = dest == Dest.LIST && mode == ListMode.SHOP
            BackHandler(enabled = dest != startDest || shoppingOnList) {
                if (shoppingOnList) vm.setMode(ListMode.PLAN) else back()
            }

            val declinedAdvice by vm.declinedAdvice.collectAsStateWithLifecycle()
            // which features are used: one nobody opens for a month is offered to be hidden ("הצעות")
            LaunchedEffect(dest) {
                when (dest) {
                    Dest.MENU -> vm.noteUsed(app.necessityq.domain.Feature.MENU_TAB)
                    Dest.PRICES -> vm.noteUsed(app.necessityq.domain.Feature.PRICES_TAB)
                    Dest.MESSAGES -> vm.noteUsed(app.necessityq.domain.Feature.CHAT)
                    else -> Unit
                }
            }
            LaunchedEffect(openChat) { if (openChat != null) vm.noteUsed(app.necessityq.domain.Feature.CHAT) }
            // after the first-run questions, a household that shops together goes straight on to inviting
            val openInvite by vm.openInvite.collectAsStateWithLifecycle()
            LaunchedEffect(openInvite) {
                if (openInvite) {
                    vm.consumeOpenInvite()
                    go(Dest.HOUSEHOLD, from = Dest.HOME)
                }
            }

            // a suggestion to pick a branch opens the "מחירים" tab — once it is among the tabs (it may have just been turned on)
            var pricesRequested by remember { mutableStateOf(false) }
            LaunchedEffect(pricesRequested, tabs) {
                if (pricesRequested && Dest.PRICES in tabs) {
                    pricesRequested = false
                    go(Dest.PRICES)
                }
            }

            // the household is the card at the top of the hub; below, grouped by what the pages are for
            val hubEntries = listOf(
                // about the list and its history
                // (צ'אט פוד is not here: it opens from the list's header, the swipe, the product page and the notification)
                listOfNotNull(
                    HubEntry(Dest.HISTORY.title, Icons.Default.History) { go(Dest.HISTORY, from = Dest.HOME) },
                    HubEntry(Dest.SUGGESTIONS.title, Icons.Default.AutoAwesome, badge = declinedAdvice.size.toString()) {
                        go(Dest.SUGGESTIONS, from = Dest.HOME)
                    }.takeIf { declinedAdvice.isNotEmpty() },
                ),
                // about me
                listOf(
                    HubEntry(Dest.ACCOUNT.title, Icons.Default.AccountCircle) { go(Dest.ACCOUNT, from = Dest.HOME) },
                    HubEntry(Dest.SETTINGS.title, Icons.Default.Tune) { settingsTab = SettingsTab.FEATURES; go(Dest.SETTINGS, from = Dest.HOME) },
                ),
                // about the app
                listOf(
                    HubEntry(Dest.HELP.title, Icons.Default.Help) { go(Dest.HELP, from = Dest.HOME) },
                    HubEntry(
                        Dest.UPDATES.title, Icons.Default.SystemUpdate,
                        badge = when (update) {
                            is UpdateState.Available, is UpdateState.Ready -> "חדש"
                            is UpdateState.Downloading -> "${((update as UpdateState.Downloading).progress * 100).toInt()}%"
                            else -> null
                        },
                    ) { go(Dest.UPDATES, from = Dest.HOME) },
                    HubEntry(Dest.ABOUT.title, Icons.Default.Info) { go(Dest.ABOUT, from = Dest.HOME) },
                ),
            ).filter { it.isNotEmpty() }

            val display by vm.display.collectAsStateWithLifecycle()
            /** The height of the tabs at the bottom (with the download strip above them); 0 while they are hidden. */
            var tabBarHeight by remember { mutableIntStateOf(0) }
            LaunchedEffect(shoppingOnList) { if (shoppingOnList) tabBarHeight = 0 }
            val twoFingers by vm.voiceTwoFingers.collectAsStateWithLifecycle()
            val voiceOn by vm.voiceAssistantOn.collectAsStateWithLifecycle()
            CompositionLocalProvider(
                LocalNavBack provides (if (backTo != null) ({ back() }) else null),
                LocalUnreadTotal provides unread,
                LocalWeightPriceUnit provides display.weightUnit,
            ) {
                Scaffold(
                    // a double tap with two fingers, on any screen, opens the voice assistant
                    // not on the tabs at the bottom: fingers there are moving between tabs
                    modifier = Modifier.twoFingerDoubleTap(voiceOn && twoFingers, ignoreBottomPx = { tabBarHeight }, onDoubleTap = vm::requestVoice),
                    snackbarHost = { SystemMessagesHost(systemMessages) },
                    // the ad banner, at the top of every screen except while shopping (a focused mode, no stray taps)
                    topBar = { if (!shoppingOnList) AdBanner() },
                    bottomBar = {
                        // shopping is a focused mode: the list takes the whole screen and has its own way back
                        if (!shoppingOnList) {
                            Column(Modifier.onSizeChanged { tabBarHeight = it.height }) {
                                // the download runs in the background; a strip above the tabs follows it on every screen
                                AnimatedVisibility(
                                    visible = update is UpdateState.Downloading && dest != Dest.UPDATES,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut(),
                                ) {
                                    // keep the last progress on screen while the strip slides away
                                    var lastDownload by remember { mutableStateOf<UpdateState.Downloading?>(null) }
                                    (update as? UpdateState.Downloading)?.let { lastDownload = it }
                                    lastDownload?.let { d ->
                                        DownloadStrip(d, onOpen = { go(Dest.UPDATES, from = Dest.HOME) }, onStop = vm::stopDownload)
                                    }
                                }
                                BottomBar(
                                    // while swiping, the tab lights up as soon as the swipe would land on it
                                    current = if (dest in tabs) tabs.getOrNull(pager.targetPage) ?: dest else dest.tab,
                                    tabs = tabs,
                                    // only an update: the unread messages are counted on the list's chat button
                                    homeBadge = when (update) {
                                        is UpdateState.Available, is UpdateState.Ready -> "חדש"
                                        else -> null
                                    },
                                    onSelect = { go(it) },
                                )
                            }
                        }
                    },
                ) { padding ->
                    val modifier = Modifier.padding(padding)
                    // the tabs are always here, under any other page: opening a page (the settings) does not take them down,
                    // and closing it does not build them again (#140). Another page slides over them, opaque.
                    val pageTarget = dest.takeIf { it !in tabs }
                    val pageTransition = updateTransition(pageTarget, label = "page")
                    val cover by pageTransition.pageCover { it != null }
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.fillMaxSize()
                                .underPage { cover }
                                // under a page the tabs are not read out by TalkBack
                                .then(if (pageTarget != null) Modifier.clearAndSetSemantics {} else Modifier)
                                .background(MaterialTheme.colorScheme.background),
                        ) {
                                // a tab that was opened stays built: coming back to it is instant, and its data keeps flowing.
                                // A tab not opened yet is not built ahead of time.
                                val opened = remember { mutableStateListOf<Dest>() }
                                HorizontalPager(
                                    state = pager,
                                    beyondViewportPageCount = maxOf(0, tabs.size - 1),
                                    // while the tabs change (a tab turned on or off) the pager may ask for a page the list does not
                                    // have yet (or any more) for one frame: never index it blindly
                                    key = { tabs.getOrNull(it) ?: it },
                                    // no swiping away from the list: a quick swipe on a tile (meant to change tab)
                                    // would mark it bought; the tabs below move between pages there
                                    userScrollEnabled = tabs.getOrNull(pager.currentPage).let { onPage ->
                                        onPage != Dest.LIST && !(menuInnerPage && onPage == Dest.MENU)
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                ) { index ->
                                    val tab = tabs.getOrNull(index) ?: return@HorizontalPager
                                    // while a tapped tab is on its way only it is built: the tab next to it, passed in the glide, stays empty
                                    val shown = jumpTo?.let { index == it } ?: (index == pager.currentPage || index == pager.targetPage)
                                    if (shown && tab !in opened) SideEffect { if (tab !in opened) opened.add(tab) }
                                    if (!shown && tab !in opened) return@HorizontalPager
                                    // "back" belongs to the tab on screen: a tab kept aside (a recipe open in the menu) does not catch it
                                    CompositionLocalProvider(
                                        LocalOnBackPressedDispatcherOwner provides (if (index == pager.currentPage && pageTarget == null) realBack else idleBack),
                                    ) {
                                    when (tab) {
                                        Dest.LIST -> ListScreen(
                                            vm, household.name, modifier,
                                            onOpenMessages = { go(Dest.MESSAGES, from = Dest.LIST) },
                                            onOpenDisplaySettings = { settingsTab = SettingsTab.LIST; go(Dest.SETTINGS, from = Dest.LIST) },
                                            onOpenPrices = { pricesRequested = true },
                                            onOpenHelp = { go(Dest.HELP, from = Dest.LIST) },
                                        )
                                        Dest.MENU -> MenuScreen(vm, modifier, onInnerPage = { menuInnerPage = it })
                                        Dest.PRICES -> PricesScreen(vm, modifier)
                                        else -> HomeHubScreen(
                                            vm, household.name, modifier, entries = hubEntries,
                                            onOpenHousehold = { go(Dest.HOUSEHOLD, from = Dest.HOME) },
                                        )
                                    }
                                    }
                                }
                        }
                    pageTransition.AnimatedContent(
                        transitionSpec = { pageSlide(back = targetState == null || (initialState == Dest.FAMILY_MEMBER && targetState == Dest.HOUSEHOLD)) },
                    ) { page ->
                        // opaque, so the page sliding over another hides it; the tabs beneath get no touch
                        if (page != null) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).blockTouches()) {
                            when (page) {
                                Dest.MESSAGES -> MessagesScreen(vm, modifier, onOpen = { itemId, name -> openChat = itemId to name })
                                Dest.HISTORY -> HistoryScreen(vm, modifier)
                                Dest.HOUSEHOLD -> HouseholdScreen(
                                    vm, household, s.account, s.userId, modifier,
                                    onOpenFamilyMember = { id -> familyMember = id.orEmpty(); go(Dest.FAMILY_MEMBER, from = Dest.HOUSEHOLD) },
                                    onOpenAccount = { go(Dest.ACCOUNT, from = Dest.HOUSEHOLD) },
                                    onOpenSettings = { settingsTab = SettingsTab.NOTIFY; go(Dest.SETTINGS, from = Dest.HOUSEHOLD) },
                                )
                                Dest.ACCOUNT -> AccountScreen(vm, s.account, modifier)
                                Dest.SETTINGS -> SettingsScreen(vm, modifier, settingsTab)
                                Dest.UPDATES -> UpdatesScreen(vm, modifier)
                                Dest.ABOUT -> AboutScreen(modifier)
                                Dest.HELP -> HelpScreen(modifier, onOpen = { target ->
                                    // a help page's button opens the place it explains; back returns to the help
                                    fun settings(tab: SettingsTab) { settingsTab = tab; go(Dest.SETTINGS, from = Dest.HELP) }
                                    when (target) {
                                        app.necessityq.domain.HelpTarget.SETTINGS_FEATURES -> settings(SettingsTab.FEATURES)
                                        app.necessityq.domain.HelpTarget.SETTINGS_LIST -> settings(SettingsTab.LIST)
                                        app.necessityq.domain.HelpTarget.SETTINGS_LOOK -> settings(SettingsTab.LOOK)
                                        app.necessityq.domain.HelpTarget.SETTINGS_NOTIFY -> settings(SettingsTab.NOTIFY)
                                        // a tab that is turned off opens the switch that brings it back
                                        app.necessityq.domain.HelpTarget.PRICES ->
                                            if (Dest.PRICES in tabs) go(Dest.PRICES) else settings(SettingsTab.FEATURES)
                                        app.necessityq.domain.HelpTarget.MENU ->
                                            if (Dest.MENU in tabs) go(Dest.MENU) else settings(SettingsTab.FEATURES)
                                        app.necessityq.domain.HelpTarget.LIST -> go(Dest.LIST)
                                        app.necessityq.domain.HelpTarget.HOUSEHOLD -> go(Dest.HOUSEHOLD, from = Dest.HELP)
                                        app.necessityq.domain.HelpTarget.ACCOUNT -> go(Dest.ACCOUNT, from = Dest.HELP)
                                        app.necessityq.domain.HelpTarget.MESSAGES -> go(Dest.MESSAGES, from = Dest.HELP)
                                        app.necessityq.domain.HelpTarget.HISTORY -> go(Dest.HISTORY, from = Dest.HELP)
                                        app.necessityq.domain.HelpTarget.UPDATES -> go(Dest.UPDATES, from = Dest.HELP)
                                    }
                                })
                                Dest.SUGGESTIONS -> DeclinedSuggestionsScreen(vm, modifier, onOpenPrices = { pricesRequested = true })
                                Dest.FAMILY_MEMBER -> MemberScreen(vm, familyMember.ifEmpty { null }, onBack = { back() }, modifier = modifier)
                                // the tabs are never a page of their own (they live in the pager)
                                Dest.LIST, Dest.MENU, Dest.PRICES, Dest.HOME -> Unit
                            }
                        }
                    }
                    }
                }
            // a join link while already in a household: joining another one means leaving this one first
            val pendingJoin by vm.pendingJoin.collectAsStateWithLifecycle()
            pendingJoin?.let {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = vm::consumeJoin,
                    title = { Text("כבר יש לך בית") },
                    text = {
                        Text(
                            "כדי להצטרף לבית אחר צריך קודם לצאת מ\"${household.name}\" (בלשונית הבית, בבני הבית ושיתוף, יש \"יציאה מהבית\"), ואז לפתוח שוב את הקישור. הקישור לא נוצל.",
                        )
                    },
                    confirmButton = { androidx.compose.material3.TextButton(onClick = vm::consumeJoin) { Text("סגירה") } },
                )
            }

            // the first run asks a few questions about the household's habits; everything can change later in the settings
            val featuresChosen by vm.featuresChosen.collectAsStateWithLifecycle()
            if (!featuresChosen) FirstRunQuestions(onDone = vm::finishFirstRun)

            // a conversation opened from the messages or a notification: its own page, with the product's page a tap away
            var openProduct by remember { mutableStateOf<Pair<String, String>?>(null) }
            openChat?.let { (itemId, name) ->
                ChatFoodPage(
                    vm, itemId = itemId, itemName = name,
                    onDismiss = { openChat = null },
                    onOpenItem = { id, n -> openChat = id to n },
                    onOpenProduct = { openProduct = itemId to name },
                )
            }
            openProduct?.let { (itemId, name) ->
                ItemSheet(vm, itemId = itemId, itemName = name, onDismiss = { openProduct = null })
            }
            ScanSheet(vm)
            ReceiptSheet(vm)
            VoiceHost(vm)
            }
        }
    }
}

/** The background download, shown above the tabs on every screen: animated icon, progress, stop. */
@Composable
private fun DownloadStrip(state: UpdateState.Downloading, onOpen: () -> Unit, onStop: () -> Unit) {
    val shown by animateFloatAsState(state.progress, label = "stripProgress")
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Column {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DownloadingIcon(size = 18.dp)
                Text(
                    "מוריד עדכון ${state.release.versionName} ברקע… ${(state.progress * 100).toInt()}%",
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onStop) {
                    Icon(Icons.Default.Stop, contentDescription = "עצירת ההורדה", tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            LinearProgressIndicator(progress = { shown }, modifier = Modifier.fillMaxWidth().height(3.dp))
        }
    }
}

/** The tabs, in [TABS] order: הבית · תפריט · מחירים · רשימה (those turned on). The lit tab gets a tinted pill behind its icon. */
@Composable
private fun BottomBar(current: Dest, tabs: List<Dest>, homeBadge: String?, onSelect: (Dest) -> Unit) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        val icons = mapOf(
            Dest.LIST to Icons.AutoMirrored.Filled.List,
            Dest.MENU to Icons.Default.Restaurant,
            Dest.PRICES to Icons.Default.Sell,
            Dest.HOME to Icons.Default.Home,
        )
        tabs.map { it to icons.getValue(it) }.forEach { (tab, icon) ->
            val selected = current == tab
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(tab) },
                icon = {
                    val badge = if (tab == Dest.HOME) homeBadge else null
                    BadgedBox(badge = { if (badge != null) Badge { Text(badge) } }) { Icon(icon, contentDescription = null) }
                },
                label = { Text(tab.title, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}
