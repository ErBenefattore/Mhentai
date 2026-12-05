package com.example.ui.navigation

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.di.AppContainer
import com.example.model.GallerySource
import com.example.model.combineSearchQueryWithTag
import com.example.ui.components.MiniReadingBar
import com.example.ui.components.WebViewSessionDialog
import com.example.ui.haptics.LocalAppHaptics
import com.example.ui.haptics.rememberAppHaptics
import com.example.ui.screens.ExploreScreen
import com.example.ui.screens.GalleryDetailScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.NestedSearchScreen
import com.example.ui.screens.ReaderScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.KomaTheme
import com.example.ui.viewmodel.GalleryDetailViewModel
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.NestedSearchViewModel
import com.example.ui.viewmodel.ReaderViewModel

object KomaRoutes {
  const val EXPLORE = "explore"
  const val SEARCH = "search"
  const val LIBRARY = "library?tab={tab}"
  const val SETTINGS = "settings?openNetwork={openNetwork}"
  const val DETAIL = "detail/{storageKey}?searchQuery={searchQuery}"
  const val NESTED_SEARCH = "nested_search/{sourceKey}?query={query}"
  const val READER = "reader/{storageKey}?page={page}"

  fun library(tab: Int = 0) = "library?tab=$tab"
  fun settings(openNetwork: Boolean = false) = "settings?openNetwork=$openNetwork"
  fun detail(storageKey: String, searchQuery: String = ""): String {
    val encodedQuery = Uri.encode(searchQuery)
    return "detail/$storageKey?searchQuery=$encodedQuery"
  }
  fun nestedSearch(source: GallerySource, query: String): String {
    val encodedQuery = Uri.encode(query)
    return "nested_search/${source.key}?query=$encodedQuery"
  }
  fun reader(storageKey: String, pageZeroBased: Int = 0) = "reader/$storageKey?page=$pageZeroBased"
}

private data class TopLevelDestination(
  val routeBase: String,
  val navigateRoute: String,
  val label: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
)

private val TopLevelDestinations = listOf(
  TopLevelDestination(
    routeBase = "explore",
    navigateRoute = KomaRoutes.EXPLORE,
    label = "Explore",
    selectedIcon = Icons.Filled.Explore,
    unselectedIcon = Icons.Outlined.Explore,
  ),
  TopLevelDestination(
    routeBase = "search",
    navigateRoute = KomaRoutes.SEARCH,
    label = "Search",
    selectedIcon = Icons.Filled.Search,
    unselectedIcon = Icons.Outlined.Search,
  ),
  TopLevelDestination(
    routeBase = "library",
    navigateRoute = KomaRoutes.library(0),
    label = "Library",
    selectedIcon = Icons.Filled.CollectionsBookmark,
    unselectedIcon = Icons.Outlined.CollectionsBookmark,
  ),
  TopLevelDestination(
    routeBase = "settings",
    navigateRoute = KomaRoutes.settings(false),
    label = "Settings",
    selectedIcon = Icons.Filled.Settings,
    unselectedIcon = Icons.Outlined.Settings,
  ),
)

@Composable
fun KomaApp(appContainer: AppContainer) {
  val mainViewModel: MainViewModel = viewModel(
    factory = MainViewModel.Factory(
      repository = appContainer.galleryRepository,
      preferencesRepository = appContainer.preferencesRepository,
      networkClientFactory = appContainer.networkClientFactory,
      imageLoader = appContainer.imageLoader,
      mangaPageTranslator = appContainer.mangaPageTranslator,
    )
  )

  val prefs by mainViewModel.preferences.collectAsStateWithLifecycle()
  val mostRecentlyRead by mainViewModel.mostRecentlyRead.collectAsStateWithLifecycle()
  val dismissedKey by mainViewModel.miniBarDismissedKey.collectAsStateWithLifecycle()
  val activeWebViewAuth by mainViewModel.activeWebViewAuth.collectAsStateWithLifecycle()
  val sessionToast by mainViewModel.sessionToastMessage.collectAsStateWithLifecycle()

  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(sessionToast) {
    val msg = sessionToast ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    mainViewModel.consumeSessionToast()
  }

  val appHaptics = rememberAppHaptics(prefs.hapticStrength)

  CompositionLocalProvider(LocalAppHaptics provides appHaptics) {
    KomaTheme(
      themeMode = prefs.themeMode,
      pureBlack = prefs.pureBlack,
      dynamicColor = prefs.dynamicColor,
    ) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route.orEmpty()

    val isTopLevel = currentRoute == KomaRoutes.EXPLORE ||
      currentRoute == KomaRoutes.SEARCH ||
      currentRoute.startsWith("library") ||
      currentRoute.startsWith("settings")

    val showMiniBar = isTopLevel &&
      mostRecentlyRead != null &&
      mostRecentlyRead?.storageKey != dismissedKey

    fun navigateTopLevel(route: String) {
      navController.navigate(route) {
        popUpTo(navController.graph.findStartDestination().id) {
          saveState = true
        }
        launchSingleTop = true
        restoreState = true
      }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
      val useNavigationRail = maxWidth >= 600.dp

      if (useNavigationRail) {
        Scaffold(
          containerColor = MaterialTheme.colorScheme.surface,
          snackbarHost = { SnackbarHost(snackbarHostState) },
          contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) { _ ->
          Row(modifier = Modifier.fillMaxSize()) {
            if (isTopLevel) {
              NavigationRail(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                  .windowInsetsPadding(WindowInsets.statusBars)
                  .windowInsetsPadding(WindowInsets.navigationBars),
              ) {
                TopLevelDestinations.forEach { dest ->
                  val selected = currentRoute.startsWith(dest.routeBase)
                  NavigationRailItem(
                    selected = selected,
                    onClick = {
                      appHaptics.click()
                      navigateTopLevel(dest.navigateRoute)
                    },
                    icon = {
                      Icon(
                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                        contentDescription = dest.label,
                      )
                    },
                    label = { Text(dest.label) },
                    modifier = Modifier.testTag("nav_${dest.routeBase}"),
                  )
                }
              }
            }

            Box(
              modifier = Modifier
                .weight(1f)
                .fillMaxSize(),
            ) {
              val extraBottom = if (showMiniBar) 88.dp else 0.dp
              KomaNavHost(
                navController = navController,
                appContainer = appContainer,
                mainViewModel = mainViewModel,
                topLevelContentPadding = PaddingValues(bottom = extraBottom),
                applyStatusBarPaddingOnTopLevel = true,
                onNavigateTopLevel = ::navigateTopLevel,
              )

              androidx.compose.animation.AnimatedVisibility(
                visible = showMiniBar,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier
                  .align(Alignment.BottomCenter)
                  .widthIn(max = 520.dp)
                  .windowInsetsPadding(WindowInsets.navigationBars),
              ) {
                mostRecentlyRead?.let { recent ->
                  val coverModel = remember(recent.storageKey, prefs.thumbCdnHost, recent.isDownloaded) {
                    appContainer.galleryRepository.resolveCoverModel(recent, prefs.thumbCdnHost)
                  }
                  MiniReadingBar(
                    gallery = recent,
                    coverModel = coverModel,
                    privacyBlur = prefs.privacyBlur,
                    onResumeClick = {
                      navController.navigate(
                        KomaRoutes.reader(recent.storageKey, (recent.lastReadPage - 1).coerceAtLeast(0))
                      )
                    },
                    onOpenDetailClick = { navController.navigate(KomaRoutes.detail(recent.storageKey)) },
                    onDismiss = { mainViewModel.dismissMiniBar(recent.storageKey) },
                  )
                }
              }
            }
          }
        }
      } else {
        Scaffold(
          containerColor = MaterialTheme.colorScheme.surface,
          snackbarHost = { SnackbarHost(snackbarHostState) },
          contentWindowInsets = WindowInsets(0, 0, 0, 0),
          bottomBar = {
            if (isTopLevel) {
              Column(modifier = Modifier.fillMaxWidth()) {
                AnimatedVisibility(
                  visible = showMiniBar,
                  enter = slideInVertically { it } + fadeIn(),
                  exit = slideOutVertically { it } + fadeOut(),
                ) {
                  mostRecentlyRead?.let { recent ->
                    val coverModel = remember(recent.storageKey, prefs.thumbCdnHost, recent.isDownloaded) {
                      appContainer.galleryRepository.resolveCoverModel(recent, prefs.thumbCdnHost)
                    }
                    MiniReadingBar(
                      gallery = recent,
                      coverModel = coverModel,
                      privacyBlur = prefs.privacyBlur,
                      onResumeClick = {
                        navController.navigate(
                          KomaRoutes.reader(recent.storageKey, (recent.lastReadPage - 1).coerceAtLeast(0))
                        )
                      },
                      onOpenDetailClick = { navController.navigate(KomaRoutes.detail(recent.storageKey)) },
                      onDismiss = { mainViewModel.dismissMiniBar(recent.storageKey) },
                    )
                  }
                }

                NavigationBar(
                  containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                  tonalElevation = 2.dp,
                  windowInsets = WindowInsets.navigationBars,
                ) {
                  TopLevelDestinations.forEach { dest ->
                    val selected = currentRoute.startsWith(dest.routeBase)
                    NavigationBarItem(
                      selected = selected,
                      onClick = {
                        appHaptics.click()
                        navigateTopLevel(dest.navigateRoute)
                      },
                      icon = {
                        Icon(
                          imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                          contentDescription = dest.label,
                        )
                      },
                      label = { Text(dest.label, style = MaterialTheme.typography.labelMedium) },
                      modifier = Modifier.testTag("nav_${dest.routeBase}"),
                    )
                  }
                }
              }
            }
          },
        ) { innerPadding ->
          KomaNavHost(
            navController = navController,
            appContainer = appContainer,
            mainViewModel = mainViewModel,
            topLevelContentPadding = innerPadding,
            applyStatusBarPaddingOnTopLevel = true,
            onNavigateTopLevel = ::navigateTopLevel,
          )
        }
      }

      // Auto-triggered & manual WebView Cloudflare / ExHentai session sheet
      activeWebViewAuth?.let { request ->
        WebViewSessionDialog(
          request = request,
          onCloudflareSolved = mainViewModel::onWebViewCloudflareSolved,
          onEHentaiSessionVerified = mainViewModel::onWebViewEHentaiVerified,
          onDismiss = mainViewModel::dismissWebViewAuth,
        )
      }
    }
    }
  }
}

@Composable
private fun KomaNavHost(
  navController: androidx.navigation.NavHostController,
  appContainer: AppContainer,
  mainViewModel: MainViewModel,
  topLevelContentPadding: PaddingValues,
  applyStatusBarPaddingOnTopLevel: Boolean,
  onNavigateTopLevel: (String) -> Unit,
) {
  val prefs by mainViewModel.preferences.collectAsStateWithLifecycle()

  NavHost(
    navController = navController,
    startDestination = KomaRoutes.EXPLORE,
    enterTransition = { fadeIn(animationSpec = tween(140)) },
    exitTransition = { fadeOut(animationSpec = tween(110)) },
    popEnterTransition = { fadeIn(animationSpec = tween(140)) },
    popExitTransition = { fadeOut(animationSpec = tween(110)) },
    modifier = Modifier.fillMaxSize(),
  ) {
    composable(KomaRoutes.EXPLORE) {
      ExploreScreen(
        viewModel = mainViewModel,
        bottomContentPadding = topLevelContentPadding,
        onGalleryClick = { key -> navController.navigate(KomaRoutes.detail(key)) },
        onOpenReader = { key, page ->
          mainViewModel.resetMiniBarDismissal()
          navController.navigate(KomaRoutes.reader(key, page))
        },
        onOpenSearch = { onNavigateTopLevel(KomaRoutes.SEARCH) },
        onOpenOfflineLibrary = { navController.navigate(KomaRoutes.library(1)) },
        onOpenNetworkSettings = { navController.navigate(KomaRoutes.settings(openNetwork = true)) },
        modifier = if (applyStatusBarPaddingOnTopLevel) {
          Modifier.windowInsetsPadding(WindowInsets.statusBars)
        } else Modifier,
      )
    }

    composable(KomaRoutes.SEARCH) {
      SearchScreen(
        viewModel = mainViewModel,
        bottomContentPadding = topLevelContentPadding,
        onGalleryClick = { key, query ->
          navController.navigate(KomaRoutes.detail(key, query))
        },
        onOpenReader = { key, page ->
          mainViewModel.resetMiniBarDismissal()
          navController.navigate(KomaRoutes.reader(key, page))
        },
        onOpenOfflineLibrary = { navController.navigate(KomaRoutes.library(1)) },
        onOpenNetworkSettings = { navController.navigate(KomaRoutes.settings(openNetwork = true)) },
        modifier = if (applyStatusBarPaddingOnTopLevel) {
          Modifier.windowInsetsPadding(WindowInsets.statusBars)
        } else Modifier,
      )
    }

    composable(
      route = KomaRoutes.LIBRARY,
      arguments = listOf(
        navArgument("tab") {
          type = NavType.IntType
          defaultValue = 0
        }
      ),
    ) { entry ->
      val initialTab = entry.arguments?.getInt("tab") ?: 0
      LibraryScreen(
        viewModel = mainViewModel,
        initialTab = initialTab,
        bottomContentPadding = topLevelContentPadding,
        onGalleryClick = { key -> navController.navigate(KomaRoutes.detail(key)) },
        onOpenReader = { key, page ->
          mainViewModel.resetMiniBarDismissal()
          navController.navigate(KomaRoutes.reader(key, page))
        },
        modifier = if (applyStatusBarPaddingOnTopLevel) {
          Modifier.windowInsetsPadding(WindowInsets.statusBars)
        } else Modifier,
      )
    }

    composable(
      route = KomaRoutes.SETTINGS,
      arguments = listOf(
        navArgument("openNetwork") {
          type = NavType.BoolType
          defaultValue = false
        }
      ),
    ) { entry ->
      val openNetwork = entry.arguments?.getBoolean("openNetwork") ?: false
      SettingsScreen(
        viewModel = mainViewModel,
        openNetworkDialogInitially = openNetwork,
        bottomContentPadding = topLevelContentPadding,
        modifier = if (applyStatusBarPaddingOnTopLevel) {
          Modifier.windowInsetsPadding(WindowInsets.statusBars)
        } else Modifier,
      )
    }

    composable(
      route = KomaRoutes.DETAIL,
      arguments = listOf(
        navArgument("storageKey") { type = NavType.StringType },
        navArgument("searchQuery") {
          type = NavType.StringType
          defaultValue = ""
        },
      ),
    ) { entry ->
      val storageKey = entry.arguments?.getString("storageKey") ?: "nh_0"
      val contextSearchQuery = entry.arguments?.getString("searchQuery").orEmpty()
      val detailViewModel: GalleryDetailViewModel = viewModel(
        viewModelStoreOwner = entry,
        key = "detail_${entry.id}_$storageKey",
        factory = GalleryDetailViewModel.Factory(
          storageKey = storageKey,
          repository = appContainer.galleryRepository,
        ),
      )
      GalleryDetailScreen(
        viewModel = detailViewModel,
        prefs = prefs,
        onNavigateBack = { navController.popBackStack() },
        onOpenReader = { key, page ->
          mainViewModel.resetMiniBarDismissal()
          navController.navigate(KomaRoutes.reader(key, page))
        },
        onTagSearchOnly = { tag, source ->
          val nextQuery = tag.toQueryToken(exclude = false, source = source)
          navController.navigate(KomaRoutes.nestedSearch(source, nextQuery))
        },
        onTagAddToSearch = { tag, source ->
          val nextQuery = combineSearchQueryWithTag(
            baseQuery = contextSearchQuery,
            tag = tag,
            source = source,
            excluded = false,
          )
          navController.navigate(KomaRoutes.nestedSearch(source, nextQuery))
        },
        onTagExcludeFromSearch = { tag, source ->
          val nextQuery = combineSearchQueryWithTag(
            baseQuery = contextSearchQuery,
            tag = tag,
            source = source,
            excluded = true,
          )
          navController.navigate(KomaRoutes.nestedSearch(source, nextQuery))
        },
        onBlacklistTagGlobally = { tagName -> mainViewModel.addBlacklistedTag(tagName) },
        onRelatedGalleryClick = { relatedKey ->
          navController.navigate(KomaRoutes.detail(relatedKey, contextSearchQuery))
        },
        onOpenNetworkSettings = { navController.navigate(KomaRoutes.settings(openNetwork = true)) },
        onOpenOfflineLibrary = { navController.navigate(KomaRoutes.library(1)) },
        onOpenWebViewSolver = { source, retry -> mainViewModel.openCloudflareSolver(source, retry) },
      )
    }

    composable(
      route = KomaRoutes.NESTED_SEARCH,
      arguments = listOf(
        navArgument("sourceKey") { type = NavType.StringType },
        navArgument("query") {
          type = NavType.StringType
          defaultValue = ""
        },
      ),
    ) { entry ->
      val source = GallerySource.fromKey(entry.arguments?.getString("sourceKey"))
      val initialQuery = entry.arguments?.getString("query").orEmpty()
      val nestedViewModel: NestedSearchViewModel = viewModel(
        viewModelStoreOwner = entry,
        key = "nested_search_${entry.id}",
        factory = NestedSearchViewModel.Factory(
          source = source,
          initialQuery = initialQuery,
          repository = appContainer.galleryRepository,
          preferencesRepository = appContainer.preferencesRepository,
        ),
      )
      NestedSearchScreen(
        viewModel = nestedViewModel,
        onNavigateBack = { navController.popBackStack() },
        onGalleryClick = { key, currentQuery ->
          navController.navigate(KomaRoutes.detail(key, currentQuery))
        },
        onOpenReader = { key, page ->
          mainViewModel.resetMiniBarDismissal()
          navController.navigate(KomaRoutes.reader(key, page))
        },
        onOpenOfflineLibrary = { navController.navigate(KomaRoutes.library(1)) },
        onOpenNetworkSettings = { navController.navigate(KomaRoutes.settings(openNetwork = true)) },
        onOpenWebViewSolver = { authSource, retry ->
          mainViewModel.openCloudflareSolver(authSource, retry)
        },
      )
    }

    composable(
      route = KomaRoutes.READER,
      arguments = listOf(
        navArgument("storageKey") { type = NavType.StringType },
        navArgument("page") {
          type = NavType.IntType
          defaultValue = 0
        },
      ),
    ) { entry ->
      val storageKey = entry.arguments?.getString("storageKey") ?: "nh_0"
      val page = entry.arguments?.getInt("page") ?: 0
      val readerViewModel: ReaderViewModel = viewModel(
        key = "reader_${storageKey}_$page",
        factory = ReaderViewModel.Factory(
          storageKey = storageKey,
          initialPageZeroBased = page,
          defaultReadingMode = prefs.defaultReadingMode,
          autoTranslateNonEnglish = prefs.autoTranslateNonEnglish,
          defaultTranslationEngine = prefs.translationEngineMode,
          repository = appContainer.galleryRepository,
          imageLoader = appContainer.imageLoader,
          mangaPageTranslator = appContainer.mangaPageTranslator,
        ),
      )
      ReaderScreen(
        viewModel = readerViewModel,
        prefs = prefs,
        onNavigateBack = { navController.popBackStack() },
      )
    }
  }
}
