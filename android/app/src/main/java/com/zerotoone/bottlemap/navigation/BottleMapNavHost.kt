package com.zerotoone.bottlemap.navigation

import androidx.activity.compose.BackHandler
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.currentBackStackEntryAsState
import com.zerotoone.bottlemap.BuildConfig
import com.zerotoone.bottlemap.ui.auth.LoginErrorScreen
import com.zerotoone.bottlemap.ui.auth.SharedPrefsFirstLaunchStore
import com.zerotoone.bottlemap.ui.auth.SignInOutcome
import com.zerotoone.bottlemap.ui.auth.UserPrivacySettings
import com.zerotoone.bottlemap.ui.auth.WelcomeScreen
import com.zerotoone.bottlemap.ui.auth.rememberGoogleSignInFlow
import com.zerotoone.bottlemap.ui.common.UxToast
import com.zerotoone.bottlemap.ui.common.ActionErrorNotices
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.zerotoone.bottlemap.data.owner.OwnerRuntime
import com.zerotoone.bottlemap.ui.auth.AccountScreen
import com.zerotoone.bottlemap.ui.auth.AuthUiState
import com.zerotoone.bottlemap.ui.auth.AuthViewModel
import com.zerotoone.bottlemap.ui.auth.GoogleLoginScreen
import com.zerotoone.bottlemap.ui.customer.BarDetailScreen
import com.zerotoone.bottlemap.ui.customer.BarDetailViewModel
import com.zerotoone.bottlemap.ui.customer.BarLocationMapScreen
import com.zerotoone.bottlemap.ui.customer.CustomerP18Home
import com.zerotoone.bottlemap.ui.customer.CustomerP18Results
import com.zerotoone.bottlemap.ui.customer.NearbyBarsScreen
import com.zerotoone.bottlemap.ui.customer.nearbyBarsViewModel
import com.zerotoone.bottlemap.ui.common.DelayedLoading

private const val SEARCH_VALIDATION_ERROR_KEY = "searchValidationErrorCode"
private const val REFRESH_AFTER_MISSING_BAR_KEY = "refreshAfterMissingBar"
private const val REFRESH_AFTER_MISSING_PRODUCT_KEY = "refreshAfterMissingProduct"

private object Routes {
    const val CUSTOMER_GRAPH = TabRoutes.SEARCH_GRAPH
    const val CUSTOMER_SEARCH = TabRoutes.SEARCH_HOME
    const val CUSTOMER_NEARBY = "customer/nearby"
    const val CUSTOMER_ACCOUNT = "customer/account"
    const val CUSTOMER_LOGIN = "customer/login"
    const val CUSTOMER_SEARCH_RESULTS = "customer/search-results"
    const val CUSTOMER_QUERY_ARGUMENT = "query"
    const val CUSTOMER_PRODUCT_ARGUMENT = "productId"
    const val CUSTOMER_SOURCE_ARGUMENT = "source"
    const val BAR_ID_ARGUMENT = "barId"
    const val CUSTOMER_BAR_DETAIL_ROUTE =
        "customer/bar-detail/{" + BAR_ID_ARGUMENT + "}?productId={" + CUSTOMER_PRODUCT_ARGUMENT + "}"
    const val CUSTOMER_BAR_MAP = "customer/bar-map"
    const val CUSTOMER_BAR_MAP_ROUTE = CUSTOMER_BAR_MAP + "/{" + BAR_ID_ARGUMENT + "}"
    const val CUSTOMER_SEARCH_RESULTS_ROUTE =
        CUSTOMER_SEARCH_RESULTS + "?query={query}&productId={productId}&source={source}"


}

/**
 * App navigation. UX v18: a first-launch welcome, then two bottom tabs (검색, 내 정보) that
 * keep separate back stacks. The owner area lives in the 내 정보 tab.
 *
 * [resetWelcome] is a debug-only first-launch reset for UX regression QA.
 * No demo OCR screen is reachable through production navigation.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BottleMapNavHost(resetWelcome: Boolean = false) {
    val navController = rememberNavController()
    // Single Activity-scoped state shared by My Page, Login and restored sessions.
    val authViewModel: AuthViewModel = viewModel()
    val context = LocalContext.current
    val activity = LocalActivity.current
    val firstLaunch = remember {
        SharedPrefsFirstLaunchStore(context).also { if (BuildConfig.DEBUG && resetWelcome) it.reset() }
    }
    var ageConfirmed by remember { mutableStateOf(firstLaunch.isAgeConfirmed()) }
    val startDestination = remember {
        if (firstLaunch.isDone()) variantStartDestination else TabRoutes.WELCOME
    }
    var toast by remember { mutableStateOf<Pair<Long, String>?>(null) }
    val showToast: (String) -> Unit = { toast = System.nanoTime() to it }
    LaunchedEffect(Unit) {
        ActionErrorNotices.networkErrors.collect {
            showToast(ActionErrorNotices.NETWORK_MESSAGE)
        }
    }
    LaunchedEffect(toast) {
        if (toast != null) {
            kotlinx.coroutines.delay(2500)
            toast = null
        }
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    var hideSearchExamples by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(navController) {
        val listener = NavController.OnDestinationChangedListener { _, next, _ ->
            if (next.route != Routes.CUSTOMER_SEARCH) hideSearchExamples = false
        }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }
    LaunchedEffect(destination?.route) {
        com.zerotoone.bottlemap.telemetry.AppTelemetry.current.setScreen(
            com.zerotoone.bottlemap.telemetry.ScreenRoute.fromTemplate(destination?.route))
    }
    val imeVisible = WindowInsets.isImeVisible

    LaunchedEffect(ageConfirmed) {
        if (!ageConfirmed && navController.currentDestination?.route != TabRoutes.WELCOME) {
            navController.navigate(TabRoutes.WELCOME) {
                popUpTo(navController.graph.id) { inclusive = true }
                launchSingleTop = true
            }
        }
    }
    fun enterTabs(tab: MainTab) {
        if (!ageConfirmed) return
        firstLaunch.markDone()
        navController.navigate(TabRoutes.SEARCH_GRAPH) {
            popUpTo(navController.graph.id) { inclusive = true }
            launchSingleTop = true
        }
        if (tab == MainTab.ACCOUNT) navController.selectTab(MainTab.ACCOUNT)
    }
    fun continueAfterSignIn(origin: LoginOrigin) {
        when (origin) {
            LoginOrigin.WELCOME -> enterTabs(MainTab.SEARCH)
            LoginOrigin.OWNER -> {
                enterTabs(MainTab.ACCOUNT)
                navController.navigate(OwnerRoutes.GRAPH)
            }
            LoginOrigin.ACCOUNT -> navController.popBackStack(Routes.CUSTOMER_ACCOUNT, inclusive = false)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                NavHost(
                    navController = navController,
                    startDestination = startDestination,
                ) {
                    composable(TabRoutes.WELCOME) {
                        val signIn = rememberGoogleSignInFlow(authViewModel, com.zerotoone.bottlemap.telemetry.SignInEntry.WELCOME) { outcome ->
                            val origin = LoginOrigin.WELCOME
                            when (outcome) {
                                SignInOutcome.SUCCESS -> {
                                    showToast("로그인했어요.")
                                    continueAfterSignIn(origin)
                                }
                                SignInOutcome.CANCELLED -> showToast("로그인을 취소했어요.")
                                SignInOutcome.FAILED -> navController.navigate(TabRoutes.loginError(origin))
                            }
                        }
                        val state = authViewModel.state.collectAsStateWithLifecycle().value
                        WelcomeScreen(
                            ageConfirmed = ageConfirmed,
                            onAgeConfirmed = { sendUsageRecords ->
                                if (BuildConfig.FIREBASE_ENABLED &&
                                    !UserPrivacySettings.get(context).setUsageEnabled(sendUsageRecords)
                                ) {
                                    false
                                } else {
                                    firstLaunch.confirmAge()
                                    ageConfirmed = true
                                    true
                                }
                            },
                            onCloseApp = { activity?.finish() },
                            onBrowseAsGuest = {
                                authViewModel.continueAsGuest()
                                enterTabs(MainTab.SEARCH)
                            },
                            onGoogle = signIn,
                            onOwner = {
                                navController.navigate(TabRoutes.WELCOME_OWNER) { launchSingleTop = true }
                            },
                            busy = state == AuthUiState.SigningIn || state == AuthUiState.SigningOut,
                            onNotice = showToast,
                        )
                    }
                    composable(TabRoutes.WELCOME_OWNER) {
                        val state by authViewModel.state.collectAsStateWithLifecycle()
                        var startedHere by rememberSaveable { mutableStateOf(false) }
                        var submitted by rememberSaveable { mutableStateOf(false) }
                        fun finishRegistration() {
                            if (navController.currentDestination?.route != TabRoutes.WELCOME_OWNER) return
                            if (submitted) continueAfterSignIn(LoginOrigin.OWNER)
                            else {
                                if (startedHere) {
                                    OwnerRuntime.invalidateForAccountChange()
                                    authViewModel.continueAsGuest()
                                }
                                navController.popBackStack()
                            }
                        }
                        // Both Back actions use this path, including during the Google token exchange.
                        BackHandler { finishRegistration() }
                        val ownerId = (state as? AuthUiState.SignedIn)?.user?.userId
                        if (ownerId != null) {
                            WelcomeOwnerRegistration(
                                ownerId = ownerId,
                                onBack = ::finishRegistration,
                                onSubmitted = { submitted = true },
                                onManager = { continueAfterSignIn(LoginOrigin.OWNER) },
                            )
                        } else {
                            GoogleLoginScreen(
                                state = state,
                                authViewModel = authViewModel,
                                onBack = ::finishRegistration,
                                onContinueGuest = ::finishRegistration,
                                forRegistration = true,
                                onGoogleStarted = { startedHere = true },
                            )
                        }
                    }
                    composable(
                        TabRoutes.LOGIN_ERROR,
                        arguments = listOf(navArgument("origin") { type = NavType.StringType }),
                    ) { entry ->
                        val origin = LoginOrigin.entries.firstOrNull {
                            it.name.lowercase() == entry.arguments?.getString("origin")
                        } ?: LoginOrigin.ACCOUNT
                        val signIn = rememberGoogleSignInFlow(authViewModel,
                            if (origin == LoginOrigin.WELCOME || origin == LoginOrigin.OWNER)
                                com.zerotoone.bottlemap.telemetry.SignInEntry.WELCOME
                            else com.zerotoone.bottlemap.telemetry.SignInEntry.ACCOUNT) { outcome ->
                            when (outcome) {
                                SignInOutcome.SUCCESS -> {
                                    showToast("로그인했어요.")
                                    continueAfterSignIn(origin)
                                }
                                SignInOutcome.CANCELLED -> {
                                    showToast("로그인을 취소했어요.")
                                    navController.popBackStack()
                                }
                                SignInOutcome.FAILED -> Unit
                            }
                        }
                        val state = authViewModel.state.collectAsStateWithLifecycle().value
                        LoginErrorScreen(
                            title = "Google 로그인에 실패했어요.",
                            onBack = { if (navController.currentDestination?.route == TabRoutes.LOGIN_ERROR) navController.popBackStack() },
                            onRetry = signIn,
                            onBrowseAsGuest = {
                                authViewModel.continueAsGuest()
                                if (origin == LoginOrigin.ACCOUNT) {
                                    navController.popBackStack()
                                    navController.selectTab(MainTab.SEARCH)
                                } else enterTabs(MainTab.SEARCH)
                            },
                            busy = state is AuthUiState.SigningIn,
                        )
                    }
                    customerGraph(
                        navController = navController,
                        showSearchExamples = { !hideSearchExamples },
                        onClearRecents = { hideSearchExamples = true },
                        onOpenNearby = {
                            if (navController.currentDestination?.route == Routes.CUSTOMER_SEARCH)
                                navController.navigate(Routes.CUSTOMER_NEARBY) { launchSingleTop = true }
                        },
                        onOpenResults = { query, source ->
                            if (navController.currentDestination?.route == Routes.CUSTOMER_SEARCH)
                                navController.navigate(
                                    Routes.CUSTOMER_SEARCH_RESULTS + "?query=" + Uri.encode(query) +
                                        "&productId=&source=" + Uri.encode(source)
                                ) { launchSingleTop = true }
                        },
                        onOpenProduct = { productId ->
                            if (navController.currentDestination?.route == Routes.CUSTOMER_SEARCH)
                                navController.navigate(
                                    Routes.CUSTOMER_SEARCH_RESULTS + "?query=&productId=" +
                                        Uri.encode(productId) + "&source=popular"
                                ) { launchSingleTop = true }
                        },
                        onBack = { navController.popBackStack() },
                        onInvalidQuery = { fieldCode ->
                            navController.getBackStackEntry(Routes.CUSTOMER_SEARCH)
                                .savedStateHandle[SEARCH_VALIDATION_ERROR_KEY] = fieldCode
                            navController.popBackStack()
                        },
                        onOpenBarDetail = { barId, productId ->
                            // Ignore stale events from a destination already leaving the back stack.
                            if (navController.currentDestination?.route in setOf(
                                    Routes.CUSTOMER_SEARCH_RESULTS_ROUTE, Routes.CUSTOMER_NEARBY
                                )) {
                                navController.navigate("customer/bar-detail/" + Uri.encode(barId) +
                                    "?productId=" + Uri.encode(productId.orEmpty())) {
                                    launchSingleTop = true
                                }
                            }
                        },
                        onOpenBarMap = { barId ->
                            navController.navigate(Routes.CUSTOMER_BAR_MAP + "/" + Uri.encode(barId))
                        },
                        onMissingBarReturn = {
                            navController.previousBackStackEntry?.savedStateHandle
                                ?.set(REFRESH_AFTER_MISSING_BAR_KEY, true)
                            navController.popBackStack()
                        },
                    )
                    accountGraph(navController, authViewModel, showToast)
                }
            }
            if (showsBottomTabs(destination?.route) && !imeVisible) {
                BottomTabs(selectedTab(destination)) { tab -> navController.selectTab(tab) }
            }
        }
        toast?.let { (_, message) -> UxToast(message, Modifier.align(Alignment.TopCenter)) }
    }
}

/** 내 정보 tab: the existing My Page, the existing login route and the whole owner area. */
private fun NavGraphBuilder.accountGraph(
    navController: NavHostController,
    authViewModel: AuthViewModel,
    showToast: (String) -> Unit,
) {
    navigation(route = TabRoutes.ACCOUNT_GRAPH, startDestination = Routes.CUSTOMER_ACCOUNT) {
        composable(Routes.CUSTOMER_ACCOUNT) {
            val state = authViewModel.state.collectAsStateWithLifecycle().value
            val signIn = rememberGoogleSignInFlow(authViewModel) { outcome ->
                when (outcome) {
                    SignInOutcome.SUCCESS -> showToast("로그인했어요.")
                    SignInOutcome.CANCELLED -> showToast("로그인을 취소했어요.")
                    SignInOutcome.FAILED -> navController.navigate(TabRoutes.loginError(LoginOrigin.ACCOUNT))
                }
            }
            AccountScreen(
                state = state,
                onBack = { navController.selectTab(MainTab.SEARCH) },
                // One tap opens Google account selection; no separate login screen (UX v18).
                onOpenLogin = { if (navController.currentDestination?.route == Routes.CUSTOMER_ACCOUNT) signIn() },
                onLogout = {
                    OwnerRuntime.invalidateForAccountChange()
                    authViewModel.logout()
                    showToast("로그아웃했어요.")
                },
                onRetryAccount = authViewModel::retryAccountSync,
                onOpenOwner = {
                    if (navController.currentDestination?.route == Routes.CUSTOMER_ACCOUNT)
                        navController.navigate(OwnerRoutes.GRAPH) { launchSingleTop = true }
                },
                onNotice = showToast,
            )
        }
        composable(Routes.CUSTOMER_LOGIN) {
            val state = authViewModel.state.collectAsStateWithLifecycle().value
            LaunchedEffect(state) {
                if (state is AuthUiState.SignedIn) navController.popBackStack()
            }
            GoogleLoginScreen(
                state = state,
                authViewModel = authViewModel,
                onBack = { if (navController.currentDestination?.route==Routes.CUSTOMER_LOGIN) navController.popBackStack() },
                onContinueGuest = {
                    authViewModel.continueAsGuest()
                    navController.popBackStack()
                },
            )
        }
        registerVariantRoutes(navController, showToast,
            authViewModel = authViewModel,
            onRecoverableOwnerAuthError = {
                // A transient SDK or /api/me outage is not evidence of a
                // revoked session: return to existing Account retry UI.
                navController.popBackStack(OwnerRoutes.GRAPH, inclusive = true)
            },
            onForceOwnerReauthentication = {
                // Drop previous owner's ViewModels AND cached repository before
                // permitting a different Google account to sign in.
                OwnerRuntime.invalidateForAccountChange()
                authViewModel.prepareOwnerReauthentication()
                navController.navigate(Routes.CUSTOMER_LOGIN) {
                    popUpTo(OwnerRoutes.GRAPH) { inclusive = true }
                    launchSingleTop = true
                }
            },
        )
    }
}

private fun NavGraphBuilder.customerGraph(
    navController: NavHostController,
    showSearchExamples: () -> Boolean,
    onClearRecents: () -> Unit,
    onOpenNearby: () -> Unit,
    onOpenResults: (String, String) -> Unit,
    onOpenProduct: (String) -> Unit,
    onBack: () -> Unit,
    onInvalidQuery: (String) -> Unit,
    onOpenBarDetail: (String, String?) -> Unit,
    onOpenBarMap: (String) -> Unit,
    onMissingBarReturn: () -> Unit,
) {
    navigation(
        route = Routes.CUSTOMER_GRAPH,
        startDestination = Routes.CUSTOMER_SEARCH,
    ) {
        composable(Routes.CUSTOMER_SEARCH) { backStackEntry ->
            val refreshPopular=backStackEntry.savedStateHandle
                .getStateFlow(REFRESH_AFTER_MISSING_PRODUCT_KEY,false)
                .collectAsStateWithLifecycle().value
            CustomerP18Home(
                showSearchExamples = showSearchExamples(),
                onClearRecents = onClearRecents,
                refreshAfterMissingProduct=refreshPopular,
                onMissingProductRefreshConsumed={
                    backStackEntry.savedStateHandle[REFRESH_AFTER_MISSING_PRODUCT_KEY]=false
                },
                onSearch = onOpenResults,
                onPopular = onOpenProduct,
                // The 내 정보 bottom tab replaces the header account entry.
                onAccount = null,
                onMap = onOpenNearby,
                onPrefetchMap = com.zerotoone.bottlemap.data.Repositories.allBars::prefetch,
            )
        }
        composable(Routes.CUSTOMER_NEARBY) {
            com.zerotoone.bottlemap.ui.customer.CustomerP18Explore(
                onBack={ if (navController.currentDestination?.route==Routes.CUSTOMER_NEARBY) onBack() },
                onOpenBar={id->onOpenBarDetail(id,null)},
            )
        }
        composable(
            route = Routes.CUSTOMER_SEARCH_RESULTS_ROUTE,
            arguments = listOf(
                navArgument(Routes.CUSTOMER_QUERY_ARGUMENT) {
                    type = NavType.StringType
                    defaultValue = ""
                },
                navArgument(Routes.CUSTOMER_PRODUCT_ARGUMENT) {
                    type = NavType.StringType
                    defaultValue = ""
                },
                navArgument(Routes.CUSTOMER_SOURCE_ARGUMENT) {
                    type = NavType.StringType
                    defaultValue = "input"
                },
            ),
        ) { entry ->
            val refreshMissingBar=entry.savedStateHandle
                .getStateFlow(REFRESH_AFTER_MISSING_BAR_KEY,false)
                .collectAsStateWithLifecycle().value
            CustomerP18Results(
                refreshAfterMissingBar=refreshMissingBar,
                onMissingBarRefreshConsumed={
                    entry.savedStateHandle[REFRESH_AFTER_MISSING_BAR_KEY]=false
                },
                onMissingProduct={
                    navController.getBackStackEntry(Routes.CUSTOMER_SEARCH)
                        .savedStateHandle[REFRESH_AFTER_MISSING_PRODUCT_KEY]=true
                },
                initialQuery = entry.arguments?.getString(Routes.CUSTOMER_QUERY_ARGUMENT)
                    ?.takeIf { it.isNotBlank() },
                initialProductId = entry.arguments?.getString(Routes.CUSTOMER_PRODUCT_ARGUMENT)
                    ?.takeIf { it.isNotBlank() },
                source = entry.arguments?.getString(Routes.CUSTOMER_SOURCE_ARGUMENT) ?: "input",
                onBack = { if (navController.currentDestination?.route==Routes.CUSTOMER_SEARCH_RESULTS_ROUTE) onBack() },
                onOpenBar = onOpenBarDetail,
                onSearchAgain = { updated ->
                    if (navController.currentDestination?.route==Routes.CUSTOMER_SEARCH_RESULTS_ROUTE) {
                        navController.navigate(Routes.CUSTOMER_SEARCH_RESULTS +
                            "?query=" + Uri.encode(updated) + "&productId=&source=input") {
                            popUpTo(Routes.CUSTOMER_SEARCH_RESULTS_ROUTE) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                },
            )
        }
        composable(
            route = Routes.CUSTOMER_BAR_DETAIL_ROUTE,
            arguments = listOf(
                navArgument(Routes.BAR_ID_ARGUMENT) { type = NavType.StringType },
                navArgument(Routes.CUSTOMER_PRODUCT_ARGUMENT) {
                    type = NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { backStackEntry ->
            BarDetailScreen(
                barId = backStackEntry.arguments?.getString(Routes.BAR_ID_ARGUMENT).orEmpty(),
                onBack = { if(navController.currentDestination?.route==Routes.CUSTOMER_BAR_DETAIL_ROUTE) onBack() },
                onBackAndRefreshResults = { if(navController.currentDestination?.route==Routes.CUSTOMER_BAR_DETAIL_ROUTE)
                    onMissingBarReturn() },
                onOpenMap = onOpenBarMap,
                highlightProductId = backStackEntry.arguments
                    ?.getString(Routes.CUSTOMER_PRODUCT_ARGUMENT)?.takeIf {it.isNotBlank()},
            )
        }
        composable(
            route = Routes.CUSTOMER_BAR_MAP_ROUTE,
            arguments = listOf(navArgument(Routes.BAR_ID_ARGUMENT) {
                type = NavType.StringType
            }),
        ) { backStackEntry ->
            val barId = backStackEntry.arguments?.getString(Routes.BAR_ID_ARGUMENT).orEmpty()
            // previousBackStackEntry is NOT stable during animated pop:
            // when returning Map -> Detail it can briefly refer to Results.
            // Look up the actual detail destination by route, and verify its ID.
            val detailEntry = remember(backStackEntry, navController, barId) {
                runCatching {
                    navController.getBackStackEntry(Routes.CUSTOMER_BAR_DETAIL_ROUTE)
                }.getOrNull()?.takeIf { entry ->
                    entry.arguments?.getString(Routes.BAR_ID_ARGUMENT) == barId
                }
            }
            if (detailEntry != null) {
                val detailViewModel: BarDetailViewModel = viewModel(
                    viewModelStoreOwner = detailEntry,
                )
                // On process recreation the parent ViewModel can be new.
                // load() deduplicates the same barId, so a normal map visit
                // does not request bar detail again.
                androidx.compose.runtime.LaunchedEffect(barId) {
                    detailViewModel.load(barId)
                }
                val detailState = detailViewModel.state.collectAsStateWithLifecycle().value
                BarLocationMapScreen(
                    barId = barId,
                    detailState = detailState,
                    onBack = { if(navController.currentDestination?.route==Routes.CUSTOMER_BAR_MAP_ROUTE) onBack() },
                    onRetryDetail = detailViewModel::retry,
                )
            } else {
                // An orphan map destination is a real navigation error, not a
                // transient Loading state. Allow a brief transition to settle
                // before showing guidance; do not block Back navigation.
                DelayedLoading {
                    BarLocationMapScreen(
                        barId = barId,
                        detailState = com.zerotoone.bottlemap.ui.customer.BarDetailUiState.Error(
                            message = "바 상세에서 위치 보기를 다시 실행해 주세요.",
                            canRetry = false,
                        ),
                        onBack = onBack,
                        onRetryDetail = {},
                    )
                }
            }
        }
    }
}

