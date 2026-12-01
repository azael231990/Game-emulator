package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Games
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Games
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
import com.example.R
import com.example.ui.screens.ContainerDetailScreen
import com.example.ui.screens.EmulatorScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.ArachneWinTheme
import com.example.ui.viewmodel.ArachneViewModel

private object ArachneRoutes {
    const val LIBRARY = "library"
    const val SETTINGS = "settings"
    const val DETAIL = "detail/{gameId}"
    const val EMULATOR = "emulator/{gameId}"

    fun detail(id: Long) = "detail/$id"
    fun emulator(id: Long) = "emulator/$id"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: ArachneViewModel = viewModel()
            val settings by vm.settings.collectAsStateWithLifecycle()

            ArachneWinTheme(themePreference = settings.themePreference) {
                ArachneAppShell(viewModel = vm)
            }
        }
    }
}

@Composable
private fun ArachneAppShell(viewModel: ArachneViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val containers by viewModel.containers.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val analysis by viewModel.selectedAnalysis.collectAsStateWithLifecycle()
    val isAnalyzing by viewModel.isAnalyzing.collectAsStateWithLifecycle()
    val mountedFiles by viewModel.mountedFiles.collectAsStateWithLifecycle()
    val emulatorState by viewModel.emulatorState.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusBanner) {
        statusBanner?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    val isTopLevel = currentRoute == ArachneRoutes.LIBRARY || currentRoute == ArachneRoutes.SETTINGS

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 720.dp && isTopLevel

        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (isTopLevel && !useRail) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = currentRoute == ArachneRoutes.LIBRARY,
                            onClick = {
                                navController.navigate(ArachneRoutes.LIBRARY) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (currentRoute == ArachneRoutes.LIBRARY) Icons.Filled.Games else Icons.Outlined.Games,
                                    contentDescription = stringResource(R.string.nav_library)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_library)) },
                            modifier = Modifier.testTag("nav_library")
                        )
                        NavigationBarItem(
                            selected = currentRoute == ArachneRoutes.SETTINGS,
                            onClick = {
                                navController.navigate(ArachneRoutes.SETTINGS) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (currentRoute == ArachneRoutes.SETTINGS) Icons.Filled.Settings else Icons.Outlined.Settings,
                                    contentDescription = stringResource(R.string.nav_settings)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_settings)) },
                            modifier = Modifier.testTag("nav_settings")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail {
                        NavigationRailItem(
                            selected = currentRoute == ArachneRoutes.LIBRARY,
                            onClick = {
                                navController.navigate(ArachneRoutes.LIBRARY) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (currentRoute == ArachneRoutes.LIBRARY) Icons.Filled.Games else Icons.Outlined.Games,
                                    contentDescription = stringResource(R.string.nav_library)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_library)) }
                        )
                        NavigationRailItem(
                            selected = currentRoute == ArachneRoutes.SETTINGS,
                            onClick = {
                                navController.navigate(ArachneRoutes.SETTINGS) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (currentRoute == ArachneRoutes.SETTINGS) Icons.Filled.Settings else Icons.Outlined.Settings,
                                    contentDescription = stringResource(R.string.nav_settings)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_settings)) }
                        )
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ArachneRoutes.LIBRARY,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(ArachneRoutes.LIBRARY) {
                        LibraryScreen(
                            containers = containers,
                            isAnalyzing = isAnalyzing,
                            onImportExe = { uri, preset ->
                                viewModel.importExecutable(uri, profileOverride = preset) { newId ->
                                    navController.navigate(ArachneRoutes.detail(newId))
                                }
                            },
                            onLaunchContainer = { container ->
                                viewModel.launchContainer(container) {
                                    navController.navigate(ArachneRoutes.emulator(container.id))
                                }
                            },
                            onInspectContainer = { container ->
                                viewModel.inspectContainer(container)
                                navController.navigate(ArachneRoutes.detail(container.id))
                            }
                        )
                    }

                    composable(ArachneRoutes.SETTINGS) {
                        SettingsScreen(
                            settings = settings,
                            onSetPixelCrisp = viewModel::setPixelCrispFilter,
                            onSetShowCpuHud = viewModel::setShowCpuHud,
                            onSetShowOverlay = viewModel::setShowSpiderwebOverlay,
                            onSetTheme = viewModel::setThemePreference
                        )
                    }

                    composable(
                        route = ArachneRoutes.DETAIL,
                        arguments = listOf(navArgument("gameId") { type = NavType.LongType })
                    ) { entry ->
                        val gameId = entry.arguments?.getLong("gameId") ?: 0L
                        val container by viewModel.observeContainer(gameId)
                            .collectAsStateWithLifecycle(initialValue = containers.firstOrNull { it.id == gameId })

                        LaunchedEffect(container?.id) {
                            container?.let { viewModel.inspectContainer(it) }
                        }

                        ContainerDetailScreen(
                            container = container,
                            analysis = analysis,
                            isAnalyzing = isAnalyzing,
                            mountedFiles = mountedFiles,
                            onBack = { navController.popBackStack() },
                            onMountFolder = viewModel::mountFolderToContainer,
                            onSaveContainer = viewModel::updateContainer,
                            onDeleteContainer = viewModel::deleteContainer,
                            onLaunchContainer = { updated ->
                                viewModel.launchContainer(updated) {
                                    navController.navigate(ArachneRoutes.emulator(updated.id))
                                }
                            }
                        )
                    }

                    composable(
                        route = ArachneRoutes.EMULATOR,
                        arguments = listOf(navArgument("gameId") { type = NavType.LongType })
                    ) {
                        EmulatorScreen(
                            state = emulatorState,
                            settings = settings,
                            bitmapProvider = viewModel::getEmulatorBitmap,
                            onBack = {
                                viewModel.stopVm()
                                navController.popBackStack()
                            },
                            onTogglePause = viewModel::togglePause,
                            onStepInstruction = viewModel::stepInstruction,
                            onResetVm = viewModel::resetVm,
                            onSendKey = viewModel::sendKey,
                            onSendMouseClick = viewModel::sendMouseClick,
                            onDismissDialog = viewModel::dismissVmDialog
                        )
                    }
                }
            }
        }
    }
}
