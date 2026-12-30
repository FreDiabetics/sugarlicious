package app.sugarlicious.mobile

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.health.connect.client.HealthConnectClient
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.sugarlicious.mobile.ui.theme.SYSTEM_ACCENT_KEY
import app.sugarlicious.mobile.ui.theme.SugarliciousColorRole
import app.sugarlicious.mobile.ui.theme.SugarliciousColorStore
import app.sugarlicious.mobile.ui.theme.SugarliciousColors
import app.sugarlicious.mobile.ui.theme.SystemAccentObserver
import app.sugarlicious.mobile.ui.theme.mobileMenuAccentArgb
import app.sugarlicious.mobile.ui.theme.systemAccentEnabled
import app.sugarlicious.model.SettingsSchemaVersions
import app.sugarlicious.storage.ensureSettingsSchema
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.time.Duration.Companion.milliseconds

private const val GRAPH_MINUTE_MS = 60_000L

internal fun delayUntilNextGraphMinute(nowEpochMs: Long): kotlin.time.Duration {
    val remainder = Math.floorMod(nowEpochMs, GRAPH_MINUTE_MS)
    return (GRAPH_MINUTE_MS - remainder).coerceAtLeast(1L).milliseconds
}

@dagger.hilt.android.AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private var resumeLiveNotificationSetup: Boolean
        get() = settingsViewModel.uiState.value.resumeLiveNotificationSetup
        set(value) = settingsViewModel.setResumeLiveNotificationSetup(value)
    private var promotionSettingsRequestedThisSession: Boolean
        get() = settingsViewModel.uiState.value.promotionSettingsRequestedThisSession
        set(value) = settingsViewModel.setPromotionSettingsRequested(value)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val uiPreferences by lazy { getSharedPreferences("dashboard_ui", MODE_PRIVATE) }
    private lateinit var content: LinearLayout
    private lateinit var scroll: DashboardScrollView
    private lateinit var factory: DashboardViewFactory
    private val settingsBackCircle =
        android.graphics.drawable
            .GradientDrawable()
            .apply { shape = android.graphics.drawable.GradientDrawable.OVAL }
    private var submenuExpansionPx = 0f
    private var submenuExpansionTitle: String? = null
    private var submenuPullBasePx: Float? = null
    private var submenuExpansionAnimator: android.animation.ValueAnimator? = null
    private var screen = DashboardScreen.OVERVIEW
    private val dashboardViewModel by viewModels<DashboardViewModel>()

    private val settingsViewModel by viewModels<MobileSettingsViewModel>()

    private val sourceSettingsViewModel by viewModels<MobileSourceSettingsViewModel>()

    private var deferCloudEndpointSyncForPermissionCheck = false
    private val healthPermissionsLauncher =
        registerForActivityResult(HealthConnectIntegration.permissionContract) { granted -> settingsViewModel.healthPermissionsResult(granted) }
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            PersistentBridgeService.refresh(this)
            if (::factory.isInitialized) refresh(forceSettingsRender = screen == DashboardScreen.SETTINGS)
        }
    private val localNetworkPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                deferCloudEndpointSyncForPermissionCheck = false
                scope.launch(Dispatchers.IO) {
                    CloudEndpointTreatmentSync.sync(applicationContext)
                }
            } else {
                Toast
                    .makeText(
                        this,
                        "Lokaler Nightscout-Zugriff ist ohne Netzwerkfreigabe nicht m\u00f6glich",
                        Toast.LENGTH_LONG,
                    ).show()
            }
        }
    private val settingsExportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            uri?.let(settingsViewModel::exportSettings)
        }
    private val settingsImportLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(settingsViewModel::importSettings)
        }

    private val systemAccentObserver by lazy {
        SystemAccentObserver(this) { if (systemAccentEnabled()) refreshSystemAccent() }
    }

    private fun refreshSystemAccent() {
        if (!::factory.isInitialized) return
        if (screen == DashboardScreen.SETTINGS && factory.settingsCategory != "appearance") {
            refresh(forceSettingsRender = true)
        } else {
            applyRuntimeColors()
            updateTopBar()
        }
        scope.launch(Dispatchers.IO) { runCatching { publishWatchConfig(applicationContext) } }
    }

    private val uiListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == SYSTEM_ACCENT_KEY) {
                runOnUiThread(::refreshSystemAccent)
                return@OnSharedPreferenceChangeListener
            }
            runOnUiThread {
                SugarliciousColors.apply(SugarliciousColorStore.load(uiPreferences))
                MobileTrendArrowAppearance.apply(uiPreferences)
                if (screen == DashboardScreen.SETTINGS && (isInteractiveAppearancePreference(key) || factory.settingsCategory == "general" && key?.startsWith("source.") == true)) {
                    // Keep the active color picker/slider and expanded section alive. Rebuilding the
                    // complete Settings hierarchy here used to close the configurator on every drag.
                    applyRuntimeColors()
                } else if (uiPreferenceRequiresDashboardRefresh(key)) {
                    refresh(forceSettingsRender = true)
                }
            }
            scope.launch(Dispatchers.IO) {
                runCatching { publishWatchConfig(applicationContext) }
                if (uiPreferenceRequiresWidgetUpdate(key)) {
                    runCatching { SugarliciousWidgets.update(applicationContext) }
                }
            }
        }

    internal fun uiPreferenceRequiresDashboardRefresh(key: String?): Boolean = key != "watchFaceIndex"

    internal fun isInteractiveAppearancePreference(key: String?): Boolean =
        key != null &&
            (
                key.startsWith("color.") ||
                    key.startsWith("notification.color.") ||
                    key.startsWith("widget.color.") ||
                    key.startsWith("cgm.dot") ||
                    key.startsWith("notification.cgm.dot")
            )

    internal fun uiPreferenceRequiresWidgetUpdate(key: String?): Boolean =
        key == "themeMode" ||
            key?.startsWith("color.") == true ||
            key?.startsWith("widget.color.") == true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SugarliciousWatchFaceSelectionStore.migrate(this)
        uiPreferences.ensureSettingsSchema(SettingsSchemaVersions.APPEARANCE)
        // The target band is canonical graph content, not a user-toggleable stream.
        uiPreferences.edit { remove("cgm.targetRange") }
        SugarliciousColors.apply(SugarliciousColorStore.load(uiPreferences))
        MobileTrendArrowAppearance.apply(uiPreferences)
        setContentView(R.layout.activity_main)
        app.sugarlicious.uishared.SystemTypography
            .applyDeclaredWeights(findViewById(android.R.id.content))
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (screen == DashboardScreen.SETTINGS && factory.backWithinSettings()) {
                        showSettingsPage()
                        return
                    }
                    if (screen != DashboardScreen.OVERVIEW) {
                        navigate(DashboardScreen.OVERVIEW)
                    }
                }
            },
        )
        requestMigratedLocalNetworkAccessIfNeeded()
        if (!uiPreferences.getBoolean("targetStepLineDefaultMigratedV3", false)) {
            // Earlier releases persisted the target-value layer as off, which made a correctly
            // rendered Step-Line invisible after an in-place update. Enable the new AAPS-style
            // layer once; subsequent user changes are preserved.
            uiPreferences.edit {
                putBoolean("cgm.targetValue", true)
                putBoolean("targetStepLineDefaultMigratedV3", true)
            }
        }
        if (!uiPreferences.getBoolean("insulinActivityVisibleMigratedV4", false)) {
            // Earlier defaults persisted this stream as disabled, so the renderer and valid AAPS
            // activity samples could both be present while no activity pixels were ever drawn.
            uiPreferences.edit {
                putBoolean("cgm.activity", true)
                putBoolean("insulinActivityVisibleMigratedV4", true)
            }
        }
        content = findViewById(R.id.dashboard_content)
        scroll = findViewById(R.id.dashboard_scroll)
        screen =
            savedInstanceState?.getString("screen")?.let { runCatching { DashboardScreen.valueOf(it) }.getOrNull() }
                ?: DashboardScreen.OVERVIEW
        factory =
            DashboardViewFactory(
                this,
                DashboardCallbacks(
                    setUnit = { settingsViewModel.setString("unit", it.name) },
                    openCloudEndpointTreatments = { startActivity(Intent(this, CloudEndpointTreatmentSettingsActivity::class.java)) },
                    openDiagnostics = { startActivity(Intent(this, DiagnosticActivity::class.java)) },
                    setThemeMode = { settingsViewModel.setString("themeMode", it.name) },
                    setShowCgmGraph = { settingsViewModel.setBoolean("showCgmGraph", it) },
                    setGraphHours = settingsViewModel::setGraphHours,
                    setCgmStream = settingsViewModel::setBoolean,
                    setShowMetabolicGraph = { settingsViewModel.setBoolean("showMetabolicGraph", it) },
                    setCompact = { settingsViewModel.setBoolean("compact", it) },
                    setLiveNotification = ::setLiveNotification,
                    setNotificationGraphEnabled = { settingsViewModel.setBoolean(PersistentBridgeService.PREFERENCE_NOTIFICATION_GRAPH_ENABLED, it) },
                    setNotificationGraphHours = settingsViewModel::setNotificationGraphHours,
                    setWatchFaceIndex = {
                        settingsViewModel.setWatchFaceIndex(it)
                        updateTopBar()
                    },
                    syncNow = ::syncNow,
                    connectHealthConnect = ::connectHealthConnect,
                    syncHealthConnect = ::syncHealthConnect,
                    manageHealthConnect = ::manageHealthConnect,
                    requestNotificationAccess = ::requestNotificationAccess,
                    requestUnrestrictedBattery = ::requestUnrestrictedBattery,
                    exportSettings = ::exportSettings,
                    importSettings = ::importSettings,
                    openProjectGitHub = ::openProjectGitHub,
                    openContactEmail = ::openContactEmail,
                ),
                dashboardState = dashboardViewModel.uiState,
                settingsViewModel = settingsViewModel,
                sourceSettingsViewModel = sourceSettingsViewModel,
                onSettingsPageChanged = ::showSettingsPage,
            )
        savedInstanceState?.getString("settingsCategory")?.let { category ->
            if (factory.settingsCategory == null) {
                factory.restoreSettingsPage(category, savedInstanceState.getString("settingsTitle", "Einstellungen"))
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsViewModel.uiState.collectLatest { state ->
                    state.message?.let { message ->
                        settingsViewModel.clearMessage()
                        refresh(forceSettingsRender = true)
                        Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                dashboardViewModel.uiState.collectLatest {
                    if (screen != DashboardScreen.SETTINGS) refresh()
                }
            }
        }
        bindTopNavigation()
        scroll.setOnScrollChangeListener { _, _, y, _, _ ->
            if (screen == DashboardScreen.SETTINGS || screen == DashboardScreen.WATCH) {
                updateSettingsScrollHeader(y)
            }
        }
        PersistentBridgeService.start(this)
        scope.launch(Dispatchers.IO) {
            applicationContext.recordMobileDiagnostic("APP", "APP-START-100", "Mobile overview started")
        }
        requestNotificationPermissionIfNeeded()
        refresh(forceSettingsRender = true)
    }

    private fun requestMigratedLocalNetworkAccessIfNeeded() {
        val migrationKey = "android17LocalNetworkPermissionPromptedV1"
        val configuration = CloudEndpointConfigurationStore.read(this)
        val granted =
            checkSelfPermission(LocalNetworkAccessPolicy.PERMISSION) == PackageManager.PERMISSION_GRANTED
        deferCloudEndpointSyncForPermissionCheck =
            LocalNetworkAccessPolicy.shouldDeferSyncWhileChecking(
                sdkInt = Build.VERSION.SDK_INT,
                enabled = configuration.enabled,
                permissionGranted = granted,
            )
        if (!deferCloudEndpointSyncForPermissionCheck) return
        scope.launch {
            val needsPermission =
                withContext(Dispatchers.IO) {
                    LocalNetworkAccessPolicy.needsPermissionAfterResolution(
                        sdkInt = Build.VERSION.SDK_INT,
                        enabled = configuration.enabled,
                        baseUrl = configuration.baseUrl,
                        permissionGranted = granted,
                    )
                }
            if (needsPermission) {
                if (!uiPreferences.getBoolean(migrationKey, false)) {
                    uiPreferences.edit { putBoolean(migrationKey, true) }
                    localNetworkPermissionLauncher.launch(LocalNetworkAccessPolicy.PERMISSION)
                }
            } else {
                deferCloudEndpointSyncForPermissionCheck = false
                scope.launch(Dispatchers.IO) { runCatching { CloudEndpointTreatmentSync.syncIfDue(applicationContext) } }
            }
        }
    }

    private fun connectHealthConnect() {
        when (HealthConnectIntegration.availability(this)) {
            HealthConnectClient.SDK_AVAILABLE -> healthPermissionsLauncher.launch(HealthConnectIntegration.permissions)
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED ->
                openExternal(
                    Intent(Intent.ACTION_VIEW, "market://details?id=${HealthConnectIntegration.PROVIDER_PACKAGE}".toUri()),
                )
            else -> Toast.makeText(this, "Health Connect ist auf diesem Ger\u00e4t nicht verf\u00fcgbar", Toast.LENGTH_SHORT).show()
        }
    }

    private fun syncHealthConnect() = settingsViewModel.syncHealthConnect()

    private fun manageHealthConnect() {
        if (HealthConnectIntegration.availability(this) == HealthConnectClient.SDK_AVAILABLE) {
            openExternal(HealthConnectClient.getHealthConnectManageDataIntent(this, HealthConnectIntegration.PROVIDER_PACKAGE))
        } else {
            connectHealthConnect()
        }
    }

    override fun onStart() {
        super.onStart()
        uiPreferences.registerOnSharedPreferenceChangeListener(uiListener)
        systemAccentObserver.register()
        scope.launch(Dispatchers.IO) { runCatching { requestWatchRuntimeStatus(applicationContext) } }
        if (!deferCloudEndpointSyncForPermissionCheck) {
            scope.launch(Dispatchers.IO) { runCatching { CloudEndpointTreatmentSync.syncIfDue(applicationContext) } }
        }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (::factory.isInitialized) refresh(forceSettingsRender = screen == DashboardScreen.SETTINGS)
        if (resumeLiveNotificationSetup) {
            resumeLiveNotificationSetup = false
            if (canScheduleExactFreshnessAlarm()) {
                activateLiveNotification()
            } else {
                settingsViewModel.setBoolean(PersistentBridgeService.PREFERENCE_LIVE_NOTIFICATION, false)
                PersistentBridgeService.refresh(this)
            }
        }
        requestPromotionAccessIfNeeded()
    }

    override fun onStop() {
        if (::factory.isInitialized) factory.clearDataSourceExpansion()
        uiPreferences.unregisterOnSharedPreferenceChangeListener(uiListener)
        systemAccentObserver.unregister()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("screen", screen.name)
        outState.putString("settingsCategory", factory.settingsCategory)
        outState.putString("settingsTitle", factory.settingsTitle)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        scope.cancel()
        submenuExpansionAnimator?.cancel()
        super.onDestroy()
    }

    private fun refresh(forceSettingsRender: Boolean = false) {
        if (!::content.isInitialized || !::factory.isInitialized) return
        SugarliciousColors.apply(SugarliciousColorStore.load(uiPreferences))
        MobileTrendArrowAppearance.apply(uiPreferences)
        applyRuntimeColors()
        val uiState = DashboardUiPreferences.read(uiPreferences)
        if (screen != DashboardScreen.SETTINGS || forceSettingsRender) {
            factory.render(content, screen, dashboardViewModel.uiState.value.therapy, uiState)
        }
        updateTopBar()
    }

    @Suppress("DEPRECATION")
    private fun applyRuntimeColors() {
        val backgroundColor =
            if (screen == DashboardScreen.SETTINGS || screen == DashboardScreen.WATCH) {
                MobileSettingsStyle.page(SugarliciousColors.palette.isLight)
            } else {
                SugarliciousColors.argb(SugarliciousColorRole.BACKGROUND)
            }
        val text =
            SugarliciousColors.argb(
                SugarliciousColorRole.TEXT_PRIMARY,
            )

        val light = SugarliciousColors.palette.isLight
        val accent = mobileMenuAccentArgb(this, dark = !light)
        findViewById<DashboardRoot>(R.id.root).render(screen, backgroundColor, light, accent)
        scroll.menuBackground = backgroundColor
        window.statusBarColor = backgroundColor
        window.navigationBarColor = backgroundColor
        if (Build.VERSION.SDK_INT >= 30) {
            val mask =
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (light) mask else 0, mask)
        } else {
            @Suppress("DEPRECATION")
            val flags =
                (if (light) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0) or
                    (if (light) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = flags
        }

        findViewById<TextView>(R.id.app_title)
            .setTextColor(text)

        findViewById<ImageView>(R.id.top_back).imageTintList = ColorStateList.valueOf(text)
    }

    private fun bindTopNavigation() {
        findViewById<DashboardNavigation>(R.id.bottom_navigation).bind(::navigate)
        findViewById<View>(R.id.top_back).setOnClickListener { onBackPressedDispatcher.onBackPressed() }
    }

    private fun showSettingsPage() {
        scroll.scrollTo(0, 0)
        refresh(forceSettingsRender = true)
    }

    private fun navigate(target: DashboardScreen) {
        if (screen == target) return
        screen = target
        scroll.scrollTo(0, 0)
        refresh(forceSettingsRender = true)
        scope.launch(Dispatchers.IO) {
            applicationContext.recordMobileDiagnostic(
                "NAVIGATION",
                "APP-NAV-100",
                "Dashboard screen opened",
                metadata = mapOf("screen" to target.name),
            )
        }
    }

    private fun updateTopBar() {
        val navigation = findViewById<DashboardNavigation>(R.id.bottom_navigation)
        navigation.render(screen, factory.settingsIsRoot)
        val bar = findViewById<View>(R.id.top_app_bar)
        bar.translationY = 0f
        val watch = screen == DashboardScreen.WATCH
        val submenu = screen == DashboardScreen.SETTINGS && !factory.settingsIsRoot
        val back = findViewById<ImageView>(R.id.top_back)
        val title = findViewById<TextView>(R.id.app_title)
        bar.isVisible = watch || submenu
        back.isVisible = submenu
        if (bar.isVisible) {
            val heightPx = if (watch) compactHeaderHeightPx() else submenuCompactHeightPx()
            (bar.layoutParams as LinearLayout.LayoutParams).apply {
                height = heightPx
                bottomMargin = if (submenu) -heightPx else 0
                bar.layoutParams = this
            }
            bar.translationZ = 8.dp.toFloat()
            title.text = if (watch) getString(R.string.screen_watch) else factory.settingsTitle
            title.maxLines = 2
            title.ellipsize = android.text.TextUtils.TruncateAt.END
            title.alpha = 1f
            title.gravity = if (watch) android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL else android.view.Gravity.CENTER
            title.setPadding(if (watch) 8.dp else 0, 0, if (watch) 0 else 48.dp, 0)
            title.textSize = if (watch) 24f else 20f
            title.typeface = if (watch) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
            title.setTextColor(MobileSettingsStyle.text(SugarliciousColors.palette.isLight))
        }
        if (submenu) {
            back.layoutParams =
                (back.layoutParams as LinearLayout.LayoutParams).apply {
                    width = 48.dp
                    height = 48.dp
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    bottomMargin = 0
                }
            back.setPadding(14.dp, 14.dp, 14.dp, 14.dp)
            back.oneUiPressFeedback(24f)
            back.setImageResource(R.drawable.ic_oneui_back)
            back.imageTintList = ColorStateList.valueOf(MobileSettingsStyle.text(SugarliciousColors.palette.isLight))
        }

        scroll.isUserScrollEnabled = screen == DashboardScreen.SETTINGS
        scroll.sectionSnapEnabled = screen == DashboardScreen.SETTINGS
        scroll.titleStopPx = 0
        scroll.footerClearance = if (navigation.isVisible) resources.dashboardNavigationClearance else 0
        val horizontalPadding =
            if (screen != DashboardScreen.OVERVIEW) {
                maxOf(16.dp, (resources.configuration.screenWidthDp.dp - 720.dp) / 2)
            } else {
                12.dp
            }
        content.setPadding(
            horizontalPadding,
            if (screen == DashboardScreen.SETTINGS && !factory.settingsIsRoot) {
                submenuCompactHeightPx() + SETTINGS_SUBMENU_CARD_GAP_DP.toInt().dp
            } else if (screen != DashboardScreen.OVERVIEW) {
                0
            } else {
                2.dp
            },
            horizontalPadding,
            when (screen) {
                DashboardScreen.SETTINGS -> if (navigation.isVisible) resources.dashboardNavigationClearance else 24.dp
                DashboardScreen.WATCH -> 0
                DashboardScreen.OVERVIEW -> 0
            },
        )
        configureSubmenuExpansion()
        if (screen == DashboardScreen.SETTINGS) content.post { updateSettingsScrollHeader(scroll.scrollY) }
    }

    private fun compactHeaderHeightPx(): Int =
        maxOf(
            56.dp,
            android.util.TypedValue
                .applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 28f, resources.displayMetrics)
                .toInt(),
        )

    private fun submenuCompactHeightPx(): Int {
        val paint = android.text.TextPaint().apply { textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 20f, resources.displayMetrics) }
        val text = factory.settingsTitle
        val layout =
            android.text.StaticLayout.Builder
                .obtain(text, 0, text.length, paint, (resources.displayMetrics.widthPixels - 88.dp).coerceAtLeast(1))
                .setMaxLines(2)
                .setEllipsize(android.text.TextUtils.TruncateAt.END)
                .build()
        return maxOf(56.dp, layout.height + 16.dp)
    }

    private fun submenuExpansionView(): android.widget.FrameLayout? = content.findViewWithTag("settings_submenu_expansion")

    private fun submenuExpandedTitleView(): TextView? = submenuExpansionView()?.getChildAt(0) as? TextView

    private fun submenuMaximumExpansionPx(): Float = maxOf(220.dp.toFloat(), submenuExpandedTitleHeightPx() + submenuCompactHeightPx() + 32.dp.toFloat())

    private fun submenuExpandedTitleHeightPx(): Int {
        val heading = submenuExpandedTitleView() ?: return 0
        heading.layout?.takeIf { heading.width > 0 }?.let { return it.height }
        val text = heading.text
        val width = (content.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels) - content.paddingLeft - content.paddingRight - 32.dp
        val layout =
            android.text.StaticLayout.Builder
                .obtain(text, 0, text.length, heading.paint, width.coerceAtLeast(1))
                .build()
        return layout.height
    }

    private fun configureSubmenuExpansion() {
        val enabled = screen == DashboardScreen.SETTINGS && !factory.settingsIsRoot
        content.clipChildren = !enabled
        content.clipToPadding = !enabled
        scroll.topPullEnabled = enabled
        scroll.topPullExpanded = enabled && submenuExpansionPx > 0f
        scroll.topPullExpansionPx = submenuExpansionPx
        if (!enabled) {
            submenuExpansionAnimator?.cancel()
            submenuExpansionPx = 0f
            submenuExpansionTitle = null
            submenuPullBasePx = null
            scroll.onTopPull = null
            scroll.onTopPullFinished = null
            return
        }
        if (submenuExpansionTitle != factory.settingsTitle) {
            submenuExpansionAnimator?.cancel()
            submenuExpansionTitle = factory.settingsTitle
            submenuExpansionPx = 0f
            submenuPullBasePx = null
        }
        scroll.topPullExpanded = submenuExpansionPx > 0f
        if (submenuExpansionView() == null) {
            content.addView(
                android.widget.FrameLayout(this).apply {
                    tag = "settings_submenu_expansion"
                    clipChildren = false
                    clipToPadding = false
                    addView(
                        TextView(this@MainActivity).apply {
                            alpha = 0f
                            text = factory.settingsTitle
                            textSize = 32f
                            maxLines = 2
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            typeface = android.graphics.Typeface.DEFAULT
                            gravity = android.view.Gravity.CENTER
                            setTextColor(MobileSettingsStyle.text(SugarliciousColors.palette.isLight))
                            setPadding(16.dp, 0, 16.dp, 0)
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        },
                        android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT),
                    )
                },
                0,
                LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, submenuExpansionPx.toInt()),
            )
        }
        submenuExpandedTitleView()?.let { title -> title.layoutParams = title.layoutParams.apply { height = submenuExpandedTitleHeightPx() } }
        scroll.onTopPull = { distance ->
            if (submenuPullBasePx == null) {
                submenuExpansionAnimator?.cancel()
                submenuPullBasePx = submenuExpansionPx
            }
            setSubmenuExpansion((requireNotNull(submenuPullBasePx) + distance).coerceIn(0f, submenuMaximumExpansionPx()))
        }
        scroll.onTopPullFinished = onTopPullFinished@{
            val initial = submenuPullBasePx ?: return@onTopPullFinished
            submenuPullBasePx = null
            val maximum = submenuMaximumExpansionPx()
            val density = resources.displayMetrics.density
            val target = settingsSubmenuExpansionTarget(submenuExpansionPx / density, initial / density, maximum / density) * density
            submenuExpansionAnimator =
                android.animation.ValueAnimator.ofFloat(submenuExpansionPx, target).apply {
                    duration = 320L
                    interpolator = android.view.animation.PathInterpolator(.22f, .25f, 0f, 1f)
                    addUpdateListener { setSubmenuExpansion(it.animatedValue as Float) }
                    start()
                }
        }
    }

    private fun setSubmenuExpansion(heightPx: Float) {
        submenuExpansionPx = heightPx
        scroll.topPullExpanded = heightPx > 0f
        scroll.topPullExpansionPx = heightPx
        submenuExpansionView()?.let { heading ->
            if (heading.layoutParams.height != heightPx.toInt()) {
                heading.layoutParams = heading.layoutParams.apply { height = heightPx.toInt() }
            }
        }
        updateSettingsScrollHeader(scroll.scrollY)
    }

    private fun styleSettingsBackCircle() {
        val card = MobileSettingsStyle.card(SugarliciousColors.palette.isLight)
        settingsBackCircle.setColor(card)
        settingsBackCircle.setStroke((FloatingSurfaceOutline.WIDTH_DP * resources.displayMetrics.density).toInt().coerceAtLeast(1), FloatingSurfaceOutline.color(card))
    }

    private fun updateSettingsScrollHeader(scrollY: Int) {
        if (screen != DashboardScreen.SETTINGS) return
        if (!factory.settingsIsRoot) {
            val density = resources.displayMetrics.density
            val heading = submenuExpandedTitleView()
            val back = findViewById<View>(R.id.top_back)
            val bar = findViewById<View>(R.id.top_app_bar)
            val state =
                settingsSubmenuHeaderState(
                    scrollY / density,
                    submenuExpansionPx / density,
                    submenuMaximumExpansionPx() / density,
                    submenuExpandedTitleHeightPx() / density,
                )
            findViewById<TextView>(R.id.app_title).apply {
                alpha = state.compactTitleAlpha
                translationY = state.compactTitleOffsetDp * density
                scaleX = 1f
                scaleY = 1f
            }
            heading?.apply {
                alpha = state.expandedTitleAlpha
                translationY = state.expandedTitleTopDp * density + scrollY - content.paddingTop
            }
            bar.translationY = state.rowOffsetDp * density
            styleSettingsBackCircle()
            settingsBackCircle.alpha = (state.backCircleAlpha * 255).toInt()
            back.background = settingsBackCircle
            bar.setBackgroundColor(Color.TRANSPARENT)
            return
        }
        val density = resources.displayMetrics.density
        val heading = content.findViewWithTag<TextView>("settings_scroll_title") ?: return
        val compactHeight = compactHeaderHeightPx()
        scroll.titleStopPx = (heading.height - compactHeight).coerceAtLeast(0)
        val state = settingsScrollHeaderState(scrollY / density, heading.height / density, compactHeight / density)
        heading.alpha = state.titleAlpha
        heading.translationY = state.titleOffsetDp * density
        heading.apply {
            // Keep the scroll child's measured geometry unchanged during a gesture.
            // Text size/padding mutations request layout and let ScrollView re-anchor focus.
            val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
            pivotX = if (rtl) width.toFloat() else 0f
            pivotY = height / 2f
            scaleX = state.titleScale
            scaleY = state.titleScale
            val textWidth = layout?.let { lines -> (0 until lines.lineCount).maxOfOrNull { lines.getLineWidth(it) } } ?: paint.measureText(text.toString())
            val originalLeft = ((width - textWidth) / 2f).coerceAtLeast(0f)
            val centeredLeft = (width - textWidth * state.titleScale) / 2f
            val targetLeft = centeredLeft
            translationX = (targetLeft - originalLeft * state.titleScale) * if (rtl) -1f else 1f
        }
    }

    private fun syncNow() {
        settingsViewModel.syncNow(
            dashboardViewModel.uiState.value
                .takeIf { it.observationError == null }
                ?.therapy,
        )
    }

    private fun setLiveNotification(enabled: Boolean) {
        if (!enabled) {
            settingsViewModel.setBoolean(PersistentBridgeService.PREFERENCE_LIVE_NOTIFICATION, false)
            PersistentBridgeService.refresh(this)
            return
        }
        if (!canScheduleExactFreshnessAlarm()) {
            settingsViewModel.setBoolean(PersistentBridgeService.PREFERENCE_LIVE_NOTIFICATION, false)
            PersistentBridgeService.refresh(this)
            resumeLiveNotificationSetup = true
            openExternal(
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).setData("package:$packageName".toUri()),
            )
            return
        }
        activateLiveNotification()
    }

    private fun canScheduleExactFreshnessAlarm(): Boolean =
        Build.VERSION.SDK_INT < 31 || getSystemService(android.app.AlarmManager::class.java).canScheduleExactAlarms()

    private fun activateLiveNotification() {
        settingsViewModel.setBoolean(PersistentBridgeService.PREFERENCE_LIVE_NOTIFICATION, true)
        PersistentBridgeService.refresh(this)
        val deviceVendor = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
        if (Build.VERSION.SDK_INT < 36 && !deviceVendor) {
            Toast.makeText(this, "Live-Status ben\u00f6tigt Android 16; normale Benachrichtigung bleibt aktiv", Toast.LENGTH_LONG).show()
            return
        }
        requestPromotionAccessIfNeeded()
    }

    private fun requestPromotionAccessIfNeeded() {
        if (Build.VERSION.SDK_INT < 36 || promotionSettingsRequestedThisSession) return
        if (!uiPreferences.getBoolean(PersistentBridgeService.PREFERENCE_LIVE_NOTIFICATION, false)) return
        val manager = getSystemService(NotificationManager::class.java)
        if (!manager.canPostPromotedNotifications()) {
            promotionSettingsRequestedThisSession = true
            openExternal(Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun requestNotificationAccess() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        openExternal(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
        )
    }

    // Continuous glucose delivery and safety alerts are the app's core function;
    // Doze can otherwise suspend the local collector/data path.
    @SuppressLint("BatteryLife")
    private fun requestUnrestrictedBattery() {
        if (AppRuntimeAccess.isIgnoringBatteryOptimizations(this)) {
            Toast.makeText(this, "Dauerbetrieb ist bereits uneingeschr\u00e4nkt", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData("package:$packageName".toUri()),
            )
        }.onFailure {
            openExternal(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun exportSettings() {
        settingsExportLauncher.launch("sugarlicious-settings-${LocalDate.now()}.json")
    }

    private fun importSettings() {
        settingsImportLauncher.launch(arrayOf("application/json", "text/json", "text/plain"))
    }

    private fun openContactEmail() {
        val intent =
            Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", getString(R.string.contact_email), null))
                .putExtra(Intent.EXTRA_SUBJECT, "Sugarlicious")
        openExternal(intent)
    }

    private fun openProjectGitHub() {
        openExternal(
            Intent(
                Intent.ACTION_VIEW,
                "https://github.com/FreDiabetics/aaps_wearable-suite".toUri(),
            ),
        )
    }

    private fun openExternal(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Keine passende App installiert", Toast.LENGTH_SHORT).show()
        }
    }

    private val Int.dp get() = (this * resources.displayMetrics.density).toInt()
}
