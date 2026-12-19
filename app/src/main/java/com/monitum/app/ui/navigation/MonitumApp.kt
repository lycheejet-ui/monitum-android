package com.monitum.app.ui.navigation

import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.data.preferences.AppLanguage
import com.monitum.app.data.preferences.ColorThemePalette
import com.monitum.app.data.preferences.ThemeMode
import com.monitum.app.di.AppContainer
import com.monitum.app.security.BiometricAuthController
import com.monitum.app.ui.components.GlobalQuickAddTaskSheet
import com.monitum.app.ui.screens.AppLockOverlay
import com.monitum.app.ui.screens.AppLockSettingsScreen
import com.monitum.app.ui.screens.ArchiveScreen
import com.monitum.app.ui.screens.BackupScreen
import com.monitum.app.ui.screens.BackupViewModel
import com.monitum.app.ui.screens.ColorThemeScreen
import com.monitum.app.ui.screens.GroupScreen
import com.monitum.app.ui.screens.ListScreen
import com.monitum.app.ui.screens.MyDayScreen
import com.monitum.app.ui.screens.OnboardingScreen
import com.monitum.app.ui.screens.PrivacyCoverOverlay
import com.monitum.app.ui.screens.SearchScreen
import com.monitum.app.ui.screens.SettingsScreen
import com.monitum.app.ui.screens.SmartViewsScreen
import com.monitum.app.ui.screens.TaskDetailScreen
import com.monitum.app.ui.screens.TrashScreen
import com.monitum.app.ui.screens.WorkflowTemplateDetailScreen
import com.monitum.app.ui.screens.WorkflowTemplatesScreen
import com.monitum.app.ui.screens.WorkspaceScreen
import com.monitum.app.ui.theme.MonitumTheme
import com.monitum.app.ui.viewmodel.ArchiveViewModel
import com.monitum.app.ui.viewmodel.GlobalQuickAddViewModel
import com.monitum.app.ui.viewmodel.GroupViewModel
import com.monitum.app.ui.viewmodel.ListViewModel
import com.monitum.app.ui.viewmodel.MainViewModel
import com.monitum.app.ui.viewmodel.MonitumViewModelFactory
import com.monitum.app.ui.viewmodel.MyDayViewModel
import com.monitum.app.ui.viewmodel.SearchViewModel
import com.monitum.app.ui.viewmodel.SettingsViewModel
import com.monitum.app.ui.viewmodel.SmartViewKind
import com.monitum.app.ui.viewmodel.SmartViewsViewModel
import com.monitum.app.ui.viewmodel.TaskDetailViewModel
import com.monitum.app.ui.viewmodel.TrashViewModel
import com.monitum.app.ui.viewmodel.WorkflowTemplateDetailViewModel
import com.monitum.app.ui.viewmodel.WorkflowTemplateListViewModel
import com.monitum.app.ui.viewmodel.WorkspaceViewModel
import com.monitum.app.util.DateTimeUtils

object Routes {
    const val WORKSPACE = "workspace"
    const val MY_DAY = "my_day"
    const val VIEWS = "views"
    const val SEARCH = "search"
    const val GROUP = "group/{groupId}"
    const val LIST = "list/{listId}"
    const val TASK = "task/{taskId}?subtaskId={subtaskId}"
    const val ARCHIVE = "archive"
    const val TRASH = "trash"
    const val BACKUP = "backup"
    const val SETTINGS = "settings"
    const val TEMPLATES = "templates"
    const val TEMPLATE_DETAIL = "template/{templateId}"
    const val COLOR_THEME = "color_theme"
    const val APP_LOCK_SETTINGS = "app_lock_settings"
    const val REMINDER_DIAGNOSTICS = "reminder_diagnostics"

    fun group(groupId: String) = "group/$groupId"
    fun list(listId: String) = "list/$listId"
    fun templateDetail(templateId: String) = "template/$templateId"
    fun task(taskId: String, subtaskId: String? = null): String =
        if (subtaskId.isNullOrBlank()) "task/$taskId" else "task/$taskId?subtaskId=$subtaskId"
}

private data class QuickAddRequest(
    val contextGroupId: String? = null,
    val contextListId: String? = null,
    val defaultDueDate: String? = null,
    val defaultPriority: TaskPriority = TaskPriority.NORMAL,
    val defaultMyDay: Boolean = false
)

private enum class TopTab(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    WORKSPACE(Routes.WORKSPACE, "工作区", Icons.Outlined.Dashboard),
    MY_DAY(Routes.MY_DAY, "我的一天", Icons.Outlined.WbSunny),
    VIEWS(Routes.VIEWS, "视图", Icons.Outlined.ViewAgenda),
    SEARCH(Routes.SEARCH, "搜索", Icons.Outlined.Search)
}

@SuppressLint("UnusedBoxWithConstraintsScope")
@Composable
fun MonitumApp(
    container: AppContainer,
    deepLinkTaskId: String? = null,
    deepLinkSubtaskId: String? = null,
    deepLinkRoute: String? = null,
    onDeepLinkTaskConsumed: () -> Unit = {},
    onDeepLinkRouteConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val mainViewModel: MainViewModel = viewModel(factory = MonitumViewModelFactory(container))
    val prefs by mainViewModel.userPreferences.collectAsState()
    val lockState by container.appLockManager.uiState.collectAsState()

    val darkTheme = when (prefs?.themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        else -> isSystemInDarkTheme()
    }
    val isEnglish = prefs?.appLanguage == AppLanguage.EN

    val launchUnlockPrompt: () -> Unit = remember(container, context) {
        {
            val hostActivity = context.findHostFragmentActivity()
            if (hostActivity == null) {
                container.appLockManager.onUnlockFailedOrCanceled("无法获取系统认证窗口，请重试。")
            } else {
                container.appLockManager.onPromptStarted()
                BiometricAuthController.authenticate(
                    activity = hostActivity,
                    onSuccess = { container.appLockManager.onUnlockSucceeded() },
                    onError = { err -> container.appLockManager.onUnlockFailedOrCanceled(err) }
                )
            }
        }
    }

    LaunchedEffect(lockState.isLocked, lockState.isPreferencesLoaded) {
        if (lockState.isPreferencesLoaded && lockState.isLocked && !lockState.isPromptInFlight && lockState.authErrorMessage == null) {
            launchUnlockPrompt()
        }
    }

    MonitumTheme(
        darkTheme = darkTheme,
        dynamicColor = prefs?.useDynamicColor ?: false,
        colorTheme = prefs?.colorTheme ?: ColorThemePalette.SAGE_FOCUS,
        terminologyMode = prefs?.terminologyMode ?: com.monitum.app.data.preferences.TerminologyMode.GENERAL,
        isEnglish = isEnglish
    ) {
        val currentPrefs = prefs
        if (currentPrefs == null || !lockState.isPreferencesLoaded) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@MonitumTheme
        }

        // Cold-start security gate: NEVER mount private workspace NavHost before initial unlock.
        if (lockState.isLocked && !lockState.hasUnlockedInSession) {
            AppLockOverlay(
                lockState = lockState,
                onRequestUnlock = launchUnlockPrompt
            )
            return@MonitumTheme
        }

        if (!currentPrefs.hasCompletedOnboarding) {
            OnboardingScreen(
                onComplete = { template, includeSample ->
                    mainViewModel.completeOnboarding(template, includeSample)
                }
            )
            return@MonitumTheme
        }

        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = backStackEntry?.destination
        val topLevelRoutes = TopTab.entries.map { it.route }.toSet()
        val showTopNav = currentDestination?.route in topLevelRoutes

        val quickAddVm: GlobalQuickAddViewModel = viewModel(factory = MonitumViewModelFactory(container))
        val quickAddGroups by quickAddVm.groups.collectAsState()
        val quickAddActiveLists by quickAddVm.activeLists.collectAsState()
        val lastDestination by quickAddVm.lastDestination.collectAsState()
        var quickAddRequest by remember { mutableStateOf<QuickAddRequest?>(null) }

        fun openQuickAdd(request: QuickAddRequest = QuickAddRequest()) {
            quickAddVm.ensureInbox()
            quickAddRequest = request
        }

        LaunchedEffect(deepLinkTaskId, deepLinkSubtaskId) {
            if (!deepLinkTaskId.isNullOrBlank()) {
                navController.navigate(Routes.task(deepLinkTaskId, deepLinkSubtaskId))
                onDeepLinkTaskConsumed()
            }
        }

        LaunchedEffect(deepLinkRoute) {
            if (deepLinkRoute == "backup") {
                navController.navigate(Routes.BACKUP) {
                    launchSingleTop = true
                }
                onDeepLinkRouteConsumed()
            }
        }

        val navigateTab: (String) -> Unit = { route ->
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp

            Scaffold(
                bottomBar = {
                    if (showTopNav && !useNavRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            TopTab.entries.forEach { tab ->
                                val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTab(tab.route) },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (showTopNav && useNavRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            TopTab.entries.forEach { tab ->
                                val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTab(tab.route) },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = Routes.WORKSPACE,
                        modifier = Modifier.weight(1f)
                    ) {
                        composable(Routes.WORKSPACE) {
                            val vm: WorkspaceViewModel = viewModel(factory = MonitumViewModelFactory(container))
                            WorkspaceScreen(
                                viewModel = vm,
                                onQuickAddTask = { openQuickAdd() },
                                onOpenGroup = { navController.navigate(Routes.group(it)) },
                                onOpenList = { navController.navigate(Routes.list(it)) },
                                onOpenTemplates = { navController.navigate(Routes.TEMPLATES) },
                                onOpenArchive = { navController.navigate(Routes.ARCHIVE) },
                                onOpenTrash = { navController.navigate(Routes.TRASH) },
                                onOpenBackup = { navController.navigate(Routes.BACKUP) },
                                onOpenSettings = { navController.navigate(Routes.SETTINGS) }
                            )
                        }

                        composable(Routes.MY_DAY) {
                            val vm: MyDayViewModel = viewModel(factory = MonitumViewModelFactory(container))
                            MyDayScreen(
                                viewModel = vm,
                                onQuickAddTask = { openQuickAdd(QuickAddRequest(defaultMyDay = true)) },
                                onOpenTask = { navController.navigate(Routes.task(it)) }
                            )
                        }

                        composable(Routes.VIEWS) {
                            val vm: SmartViewsViewModel = viewModel(factory = MonitumViewModelFactory(container))
                            SmartViewsScreen(
                                viewModel = vm,
                                onQuickAddTask = { kind ->
                                    val today = DateTimeUtils.todayIsoDate()
                                    val req = when (kind) {
                                        SmartViewKind.PLANNED, SmartViewKind.OVERDUE ->
                                            QuickAddRequest(defaultDueDate = today)
                                        SmartViewKind.IMPORTANT ->
                                            QuickAddRequest(defaultPriority = TaskPriority.HIGH)
                                        else -> QuickAddRequest()
                                    }
                                    openQuickAdd(req)
                                },
                                onOpenTask = { navController.navigate(Routes.task(it)) }
                            )
                        }

                        composable(Routes.SEARCH) {
                            val vm: SearchViewModel = viewModel(factory = MonitumViewModelFactory(container))
                            SearchScreen(
                                viewModel = vm,
                                onQuickAddTask = { openQuickAdd() },
                                onOpenGroup = { navController.navigate(Routes.group(it)) },
                                onOpenList = { navController.navigate(Routes.list(it)) },
                                onOpenTask = { navController.navigate(Routes.task(it)) },
                                onOpenSubtask = { taskId, subtaskId ->
                                    navController.navigate(Routes.task(taskId, subtaskId))
                                }
                            )
                        }

                        composable(
                            route = Routes.GROUP,
                            arguments = listOf(navArgument("groupId") { type = NavType.StringType })
                        ) { entry ->
                            val groupId = entry.arguments?.getString("groupId").orEmpty()
                            val vm: GroupViewModel = viewModel(
                                key = "group_$groupId",
                                factory = MonitumViewModelFactory(container, groupId)
                            )
                            GroupScreen(
                                viewModel = vm,
                                onQuickAddTask = { openQuickAdd(QuickAddRequest(contextGroupId = groupId)) },
                                onNavigateBack = { navController.popBackStack() },
                                onOpenList = { navController.navigate(Routes.list(it)) }
                            )
                        }

                        composable(
                            route = Routes.LIST,
                            arguments = listOf(navArgument("listId") { type = NavType.StringType })
                        ) { entry ->
                            val listId = entry.arguments?.getString("listId").orEmpty()
                            val vm: ListViewModel = viewModel(
                                key = "list_$listId",
                                factory = MonitumViewModelFactory(container, listId)
                            )
                            ListScreen(
                                viewModel = vm,
                                onNavigateBack = { navController.popBackStack() },
                                onOpenWorkspace = {
                                    navController.popBackStack(Routes.WORKSPACE, inclusive = false)
                                },
                                onOpenGroup = { gid ->
                                    navController.navigate(Routes.group(gid)) {
                                        launchSingleTop = true
                                    }
                                },
                                onOpenTask = { tid -> navController.navigate(Routes.task(tid)) },
                                onOpenList = { lid -> navController.navigate(Routes.list(lid)) },
                                onOpenTemplateDetail = { tid -> navController.navigate(Routes.templateDetail(tid)) }
                            )
                        }

                        composable(
                            route = Routes.TASK,
                            arguments = listOf(
                                navArgument("taskId") { type = NavType.StringType },
                                navArgument("subtaskId") {
                                    type = NavType.StringType
                                    nullable = true
                                    defaultValue = null
                                }
                            )
                        ) { entry ->
                            val taskId = entry.arguments?.getString("taskId").orEmpty()
                            val subtaskId = entry.arguments?.getString("subtaskId")
                            val vm: TaskDetailViewModel = viewModel(
                                key = "task_$taskId",
                                factory = MonitumViewModelFactory(container, taskId)
                            )
                            TaskDetailScreen(
                                viewModel = vm,
                                highlightSubtaskId = subtaskId,
                                onNavigateBack = { navController.popBackStack() },
                                onOpenWorkspace = {
                                    navController.popBackStack(Routes.WORKSPACE, inclusive = false)
                                },
                                onOpenGroup = { gid ->
                                    navController.navigate(Routes.group(gid)) { launchSingleTop = true }
                                },
                                onOpenList = { lid ->
                                    navController.navigate(Routes.list(lid)) { launchSingleTop = true }
                                }
                            )
                        }

                        composable(Routes.ARCHIVE) {
                            val vm: ArchiveViewModel = viewModel(factory = MonitumViewModelFactory(container))
                            ArchiveScreen(
                                viewModel = vm,
                                onNavigateBack = { navController.popBackStack() },
                                onOpenList = { navController.navigate(Routes.list(it)) }
                            )
                        }

                        composable(Routes.TRASH) {
                            val vm: TrashViewModel = viewModel(factory = MonitumViewModelFactory(container))
                            TrashScreen(
                                viewModel = vm,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }

                        composable(Routes.BACKUP) {
                            val vm: BackupViewModel = viewModel(factory = MonitumViewModelFactory(container))
                            BackupScreen(
                                viewModel = vm,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }

                        composable(Routes.SETTINGS) {
                            val vm: SettingsViewModel = viewModel(factory = MonitumViewModelFactory(container))
                            SettingsScreen(
                                viewModel = vm,
                                onNavigateBack = { navController.popBackStack() },
                                onOpenTemplates = { navController.navigate(Routes.TEMPLATES) },
                                onOpenColorTheme = { navController.navigate(Routes.COLOR_THEME) },
                                onOpenAppLockSettings = { navController.navigate(Routes.APP_LOCK_SETTINGS) },
                                onOpenArchive = { navController.navigate(Routes.ARCHIVE) },
                                onOpenTrash = { navController.navigate(Routes.TRASH) },
                                onOpenBackup = { navController.navigate(Routes.BACKUP) },
                                onOpenReminderDiagnostics = { navController.navigate(Routes.REMINDER_DIAGNOSTICS) }
                            )
                        }

                        composable(Routes.TEMPLATES) {
                            val vm: WorkflowTemplateListViewModel = viewModel(
                                factory = MonitumViewModelFactory(container)
                            )
                            WorkflowTemplatesScreen(
                                viewModel = vm,
                                onNavigateBack = { navController.popBackStack() },
                                onOpenTemplateDetail = { tid ->
                                    navController.navigate(Routes.templateDetail(tid))
                                },
                                onOpenCreatedList = { lid ->
                                    navController.navigate(Routes.list(lid))
                                }
                            )
                        }

                        composable(
                            route = Routes.TEMPLATE_DETAIL,
                            arguments = listOf(navArgument("templateId") { type = NavType.StringType })
                        ) { entry ->
                            val templateId = entry.arguments?.getString("templateId").orEmpty()
                            val vm: WorkflowTemplateDetailViewModel = viewModel(
                                key = "template_$templateId",
                                factory = MonitumViewModelFactory(container, templateId)
                            )
                            WorkflowTemplateDetailScreen(
                                viewModel = vm,
                                onNavigateBack = { navController.popBackStack() },
                                onOpenCreatedList = { lid ->
                                    navController.navigate(Routes.list(lid))
                                },
                                onOpenDuplicatedTemplate = { tid ->
                                    navController.navigate(Routes.templateDetail(tid))
                                }
                            )
                        }

                        composable(Routes.COLOR_THEME) {
                            val vm: SettingsViewModel = viewModel(factory = MonitumViewModelFactory(container))
                            ColorThemeScreen(
                                settingsViewModel = vm,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }

                        composable(Routes.APP_LOCK_SETTINGS) {
                            val vm: SettingsViewModel = viewModel(factory = MonitumViewModelFactory(container))
                            AppLockSettingsScreen(
                                settingsViewModel = vm,
                                appLockManager = container.appLockManager,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }

                        composable(Routes.REMINDER_DIAGNOSTICS) {
                            com.monitum.app.ui.screens.ReminderDiagnosticsScreen(
                                reminderManager = container.reminderManager,
                                notificationHelper = container.notificationHelper,
                                alarmScheduler = container.alarmScheduler,
                                diagnosticsStore = container.reminderDiagnosticsStore,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }

            quickAddRequest?.let { req ->
                GlobalQuickAddTaskSheet(
                    groups = quickAddGroups,
                    activeLists = quickAddActiveLists,
                    contextGroupId = req.contextGroupId,
                    contextListId = req.contextListId,
                    lastUsedGroupId = lastDestination.first,
                    lastUsedListId = lastDestination.second,
                    defaultDueDate = req.defaultDueDate,
                    defaultPriority = req.defaultPriority,
                    defaultMyDay = req.defaultMyDay,
                    onDismiss = { quickAddRequest = null },
                    onCreateTask = { data, saveAndContinue ->
                        quickAddVm.createTask(data)
                        if (!saveAndContinue) {
                            quickAddRequest = null
                        }
                    }
                )
            }

            if (lockState.isLocked) {
                AppLockOverlay(
                    lockState = lockState,
                    onRequestUnlock = launchUnlockPrompt
                )
            } else if (lockState.isPrivacyCoverVisible) {
                PrivacyCoverOverlay()
            }
        }
    }
}

private tailrec fun Context.findHostFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findHostFragmentActivity()
    else -> null
}
