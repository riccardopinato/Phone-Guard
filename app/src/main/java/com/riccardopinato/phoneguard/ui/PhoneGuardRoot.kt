package com.riccardopinato.phoneguard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.riccardopinato.phoneguard.AppContainer
import com.riccardopinato.phoneguard.R
import com.riccardopinato.phoneguard.auth.BiometricAuthManager
import com.riccardopinato.phoneguard.data.PinVerificationResult
import com.riccardopinato.phoneguard.model.AppSettings
import com.riccardopinato.phoneguard.service.AlarmPhase
import com.riccardopinato.phoneguard.service.AlarmOutputHealthStore
import com.riccardopinato.phoneguard.service.AlarmStateStore
import com.riccardopinato.phoneguard.service.ProtectionForegroundService
import com.riccardopinato.phoneguard.ui.components.UnlockDialog
import com.riccardopinato.phoneguard.ui.screens.AboutPrivacyScreen
import com.riccardopinato.phoneguard.ui.screens.AlarmScreen
import com.riccardopinato.phoneguard.ui.screens.AutoGuardScreen
import com.riccardopinato.phoneguard.ui.screens.EventsScreen
import com.riccardopinato.phoneguard.ui.screens.OnboardingScreen
import com.riccardopinato.phoneguard.ui.screens.OwnerCheckScreen
import com.riccardopinato.phoneguard.ui.screens.ProfileScreen
import com.riccardopinato.phoneguard.ui.screens.ProtectionCheckScreen
import com.riccardopinato.phoneguard.ui.screens.TriggeredAlarmScreen
import com.riccardopinato.phoneguard.ui.theme.OmniAccent
import kotlinx.coroutines.launch

private data class BottomDestination(
    val route: String,
    val label: String
)

private enum class UnlockPurpose {
    DISARM,
    OWNER_CHECK
}

@Composable
fun PhoneGuardRoot(
    container: AppContainer,
    biometricAuthManager: BiometricAuthManager
) {
    val context = LocalContext.current
    val resources = context.resources
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()

    val runtime by
        AlarmStateStore.state.collectAsStateWithLifecycle()

    val outputHealth by
        AlarmOutputHealthStore.state.collectAsStateWithLifecycle()

    val settings by
        container.settingsRepository.settings.collectAsStateWithLifecycle(
            initialValue = AppSettings()
        )

    val hardware =
        remember {
            container.hardwareDiagnostics.snapshot()
        }

    var showUnlock by remember { mutableStateOf(false) }
    var unlockPurpose by remember { mutableStateOf(UnlockPurpose.DISARM) }
    var unlockError by remember { mutableStateOf<String?>(null) }

    fun requestUnlock(purpose: UnlockPurpose) {
        unlockPurpose = purpose
        showUnlock = true
        unlockError = null
    }

    fun completeAuthentication() {
        showUnlock = false
        unlockError = null

        when (unlockPurpose) {
            UnlockPurpose.DISARM ->
                ProtectionForegroundService.disarm(context)

            UnlockPurpose.OWNER_CHECK ->
                ProtectionForegroundService.ownerVerified(context)
        }
    }

    if (!settings.onboardingCompleted) {
        OnboardingScreen(
            onCompleted = {
                scope.launch {
                    container.settingsRepository.setOnboardingCompleted(true)
                }
            }
        )
        return
    }

    when (runtime.phase) {
        AlarmPhase.TRIGGERED -> {
            TriggeredAlarmScreen(
                warningEnabled =
                    settings
                        .alarmProfile(
                            runtime.mode
                        )
                        .warningScreenEnabled,
                outputHealth =
                    outputHealth,
                persistenceRecoveryRequired = runtime.persistenceRecoveryRequired,
                onUnlock = {
                    requestUnlock(UnlockPurpose.DISARM)
                }
            )
        }

        AlarmPhase.OWNER_CHECK -> {
            OwnerCheckScreen(
                mode = runtime.mode,
                persistenceRecoveryRequired = runtime.persistenceRecoveryRequired,
                onVerifyOwner = {
                    requestUnlock(UnlockPurpose.OWNER_CHECK)
                }
            )
        }

        else -> {
            val destinations =
                listOf(
                    BottomDestination(
                        route = "protection",
                        label = stringResource(R.string.nav_protection)
                    ),
                    BottomDestination(
                        route = "events",
                        label = stringResource(R.string.nav_events)
                    ),
                    BottomDestination(
                        route = "profile",
                        label = stringResource(R.string.nav_profile)
                    )
                )

            val backStackEntry by
                navController.currentBackStackEntryAsState()

            val currentDestination =
                backStackEntry?.destination

            val showBottomBar =
                destinations.any { item ->
                    currentDestination.isOn(item.route)
                }

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    if (showBottomBar) {
                        UtilityBottomBar(
                            destinations = destinations,
                            currentDestination = currentDestination,
                            onNavigate = { route ->
                                navController.navigate(route) {
                                    popUpTo(
                                        navController.graph.startDestinationId
                                    ) {
                                        saveState = true
                                    }

                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        )
                    }
                }
            ) { paddingValues ->
                NavHost(
                    navController = navController,
                    startDestination = "protection",
                    modifier = Modifier.padding(paddingValues)
                ) {
                    composable("protection") {
                        AlarmScreen(
                            settingsRepository = container.settingsRepository,
                            securityRepository = container.securityRepository,
                            hardware = hardware,
                            runtime = runtime,
                            onRequestDisarm = {
                                requestUnlock(UnlockPurpose.DISARM)
                            },
                            onOpenAutoGuard = {
                                navController.navigate("auto_guard")
                            }
                        )
                    }

                    composable("events") {
                        EventsScreen(
                            eventRepository = container.eventRepository
                        )
                    }

                    composable("profile") {
                        ProfileScreen(
                            settingsRepository = container.settingsRepository,
                            securityRepository = container.securityRepository,
                            biometricAuthManager = biometricAuthManager,
                            batteryDiagnostics = container.batteryDiagnostics,
                            onOpenAboutPrivacy = {
                                navController.navigate("about_privacy")
                            },
                            onOpenProtectionCheck = {
                                navController.navigate("protection_check")
                            },
                            onOpenAutoGuard = {
                                navController.navigate("auto_guard")
                            },
                            diagnostics = container.hardwareDiagnostics,
                            hardware = hardware,
                            alarmRunning =
                                runtime.phase != AlarmPhase.DISARMED,
                            protectionArmed = runtime.phase in setOf(
                                AlarmPhase.ARMED,
                                AlarmPhase.OWNER_CHECK,
                                AlarmPhase.TRIGGERED
                            )
                        )
                    }

                    composable("auto_guard") {
                        AutoGuardScreen(
                            settingsRepository = container.settingsRepository,
                            securityRepository = container.securityRepository,
                            runtime = runtime,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable("protection_check") {
                        ProtectionCheckScreen(
                            settingsRepository =
                                container.settingsRepository,
                            diagnostics =
                                container.hardwareDiagnostics,
                            alarmRunning =
                                runtime.phase !=
                                    AlarmPhase.DISARMED,
                            onBack = {
                                navController.popBackStack()
                            }
                        )
                    }

                    composable("about_privacy") {
                        AboutPrivacyScreen(
                            onBack = {
                                navController.popBackStack()
                            }
                        )
                    }
                }
            }
        }
    }

    if (showUnlock) {
        val ownerCheck =
            unlockPurpose == UnlockPurpose.OWNER_CHECK

        UnlockDialog(
            biometricAvailable = biometricAuthManager.isAvailable(),
            biometricEnabled = settings.biometricEnabled,
            error = unlockError,
            onDismiss = {
                showUnlock = false
                unlockError = null
            },
            onPinSubmit = { pin ->
                scope.launch {
                    when (
                        val result =
                            container
                                .securityRepository
                                .verifyPin(pin)
                    ) {
                        PinVerificationResult.Success ->
                            completeAuthentication()

                        is PinVerificationResult.Invalid ->
                            unlockError =
                                resources.getString(
                                    R.string.pin_wrong_attempts,
                                    result.attemptsBeforeLockout
                                )

                        is PinVerificationResult.LockedOut -> {
                            val seconds =
                                (
                                    result.remainingMs +
                                        999L
                                    ) /
                                    1_000L

                            unlockError =
                                resources.getString(
                                    R.string.pin_locked_seconds,
                                    seconds
                                )
                        }

                        is PinVerificationResult.Unavailable ->
                            unlockError =
                                resources.getString(
                                    R.string.security_unavailable_unlock
                                )
                    }
                }
            },
            onBiometric = {
                biometricAuthManager.authenticate { success ->
                    if (success) {
                        completeAuthentication()
                    } else {
                        unlockError =
                            resources.getString(
                                R.string.biometric_failed
                            )
                    }
                }
            },
            title =
                if (ownerCheck) {
                    stringResource(
                        R.string.owner_unlock_title
                    )
                } else {
                    stringResource(
                        R.string.disable_unlock_title
                    )
                },
            message =
                if (ownerCheck) {
                    stringResource(
                        R.string.owner_unlock_message
                    )
                } else {
                    stringResource(
                        R.string.disable_unlock_message
                    )
                },
            confirmLabel =
                if (ownerCheck) {
                    stringResource(
                        R.string.owner_unlock_confirm
                    )
                } else {
                    stringResource(
                        R.string.disable_unlock_confirm
                    )
                }
        )
    }
}

@Composable
private fun UtilityBottomBar(
    destinations: List<BottomDestination>,
    currentDestination: NavDestination?,
    onNavigate: (String) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            destinations.forEach { item ->
                val selected = currentDestination.isOn(item.route)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            onClick = {
                                if (!selected) {
                                    onNavigate(item.route)
                                }
                            }
                        )
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight =
                            if (selected) {
                                FontWeight.Bold
                            } else {
                                FontWeight.Medium
                            },
                        color =
                            if (selected) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                    )

                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) {
                                    OmniAccent
                                } else {
                                    MaterialTheme.colorScheme.surface
                                }
                            )
                    )
                }
            }
        }
    }
}

private fun NavDestination?.isOn(
    route: String
): Boolean =
    this
        ?.hierarchy
        ?.any { destination ->
            destination.route == route
        } == true
