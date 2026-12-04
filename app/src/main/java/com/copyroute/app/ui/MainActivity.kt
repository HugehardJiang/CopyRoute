package com.copyroute.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.copyroute.app.CopyRouteApp
import com.copyroute.app.ui.theme.BuugooColors
import com.copyroute.app.ui.theme.CopyRouteTheme

class MainActivity : ComponentActivity() {

    private var hasFineLocation by mutableStateOf(false)
    private var hasCoarseLocation by mutableStateOf(false)
    private var hasNotificationPermission by mutableStateOf(true)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshPermissionState()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                scrim = BuugooColors.Canvas.toArgb(),
                darkScrim = BuugooColors.Canvas.toArgb()
            ),
            navigationBarStyle = SystemBarStyle.light(
                scrim = BuugooColors.SurfaceContainerLow.toArgb(),
                darkScrim = BuugooColors.SurfaceContainerLow.toArgb()
            )
        )

        val preferences = (application as CopyRouteApp).preferences
        if (preferences.keepScreenOn.value) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        refreshPermissionState()
        requestMissingPermissionsIfFirstLaunch()

        setContent {
            val keepScreenOn by preferences.keepScreenOn.collectAsStateWithLifecycle()
            LaunchedEffect(keepScreenOn) {
                if (keepScreenOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            DisposableEffect(lifecycle) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        refreshPermissionState()
                    }
                }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer) }
            }

            CopyRouteTheme {
                CopyRouteAppUi(
                    hasLocationPermission = hasFineLocation || hasCoarseLocation,
                    hasFineLocation = hasFineLocation,
                    hasNotificationPermission = hasNotificationPermission,
                    onRequestRuntimePermissions = { requestAllPermissions() }
                )
            }
        }
    }

    private fun refreshPermissionState() {
        hasFineLocation = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        hasCoarseLocation = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        hasNotificationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun requestMissingPermissionsIfFirstLaunch() {
        if (!hasFineLocation && !hasCoarseLocation) {
            requestAllPermissions()
        }
    }

    private fun requestAllPermissions() {
        val perms = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(perms)
    }
}
