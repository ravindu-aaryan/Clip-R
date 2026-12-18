package com.clipvault.ui.navigation

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.clipvault.data.settings.SettingsRepository
import com.clipvault.ui.blocklist.BlocklistScreen
import com.clipvault.ui.history.ClipDetailScreen
import com.clipvault.ui.history.HistoryScreen
import com.clipvault.ui.settings.SettingsScreen
import com.clipvault.ui.setup.SetupScreen
import com.clipvault.ui.theme.ClipMotion
import com.clipvault.util.canDrawOverlays
import com.clipvault.util.isAccessibilityServiceEnabled
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class StartDestinationViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
) : ViewModel() {
    suspend fun setupDismissed(): Boolean = settingsRepository.current().setupDismissed
}

@Composable
fun ClipVaultNavHost(
    modifier: Modifier = Modifier,
    startViewModel: StartDestinationViewModel = hiltViewModel(),
) {
    val context: Context = LocalContext.current
    val dismissed by produceState<Boolean?>(initialValue = null) {
        value = startViewModel.setupDismissed()
    }
    val ready = dismissed
    if (ready == null) {
        Box(modifier = modifier.fillMaxSize())
        return
    }
    // Decided once, when the host is first composed.
    val start = remember {
        val needsSetup = !isAccessibilityServiceEnabled(context) || !canDrawOverlays(context)
        if (needsSetup && !ready) Routes.SETUP else Routes.HISTORY
    }
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = start,
        modifier = modifier,
        enterTransition = {
            slideInHorizontally(ClipMotion.spatial()) { it / 4 } + fadeIn(tween(180))
        },
        exitTransition = { fadeOut(tween(120)) },
        popEnterTransition = { fadeIn(tween(180)) },
        popExitTransition = {
            slideOutHorizontally(ClipMotion.spatial()) { it / 4 } + fadeOut(tween(120))
        },
    ) {
        composable(Routes.SETUP) {
            SetupScreen(
                onContinue = {
                    navController.navigate(Routes.HISTORY) {
                        popUpTo(Routes.SETUP) { inclusive = true }
                    }
                },
            )
        }
        composable(Routes.HISTORY) {
            HistoryScreen(
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenDetail = { id -> navController.navigate(Routes.detail(id)) },
            )
        }
        composable(
            route = Routes.DETAIL_PATTERN,
            arguments = listOf(navArgument(Routes.ARG_CLIP_ID) { type = NavType.StringType }),
        ) {
            ClipDetailScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenBlocklist = { navController.navigate(Routes.BLOCKLIST) },
            )
        }
        composable(Routes.BLOCKLIST) {
            BlocklistScreen(onBack = { navController.popBackStack() })
        }
    }
}
