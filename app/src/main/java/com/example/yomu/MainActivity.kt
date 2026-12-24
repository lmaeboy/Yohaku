package com.example.yomu

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.example.yomu.data.ThemePreferences
import com.example.yomu.data.sync.ChapterUpdateScheduler
import com.example.yomu.theme.YohakuTheme
import java.io.IOException
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        ChapterUpdateScheduler.schedule(applicationContext, replace = false)
        val notificationPreferences = getSharedPreferences("notifications", Context.MODE_PRIVATE)
        val shouldRequestNotifications = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED &&
            !notificationPreferences.getBoolean("permission_requested", false)
        if (shouldRequestNotifications) {
            notificationPreferences.edit().putBoolean("permission_requested", true).apply()
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        
        coil3.SingletonImageLoader.setSafe { context ->
            val okHttpClient = okhttp3.OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    val originalRequest = chain.request()
                    val url = originalRequest.url
                    val isMangaDexHost = url.host.endsWith("mangadex.org") || url.host.endsWith("mangadex.network")
                    val requestBuilder = originalRequest.newBuilder()
                    if (isMangaDexHost) {
                        requestBuilder.header("User-Agent", "Yohaku/1.2 (Android)")
                        if (originalRequest.header("Referer") == null) {
                            requestBuilder.header("Referer", "https://mangadex.org/")
                        }
                    } else {
                        val existingUa = originalRequest.header("User-Agent")
                        if (existingUa.isNullOrBlank() || existingUa == "Mozilla/5.0") {
                            requestBuilder.header(
                                "User-Agent",
                                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                            )
                        }
                    }
                    val request = requestBuilder.build()
                    val isMangaDexImage = url.host != "uploads.mangadex.org" && (
                        url.host.contains("mangadex.network") ||
                            url.encodedPath.startsWith("/data/") ||
                            url.encodedPath.startsWith("/data-saver/")
                        )
                    val fallbackUrl = if (isMangaDexImage) {
                        url.newBuilder()
                            .scheme("https")
                            .host("uploads.mangadex.org")
                            .port(443)
                            .build()
                    } else {
                        null
                    }

                    var response: okhttp3.Response? = null
                    try {
                        response = chain.proceed(request)
                        if (
                            response.code == 404 &&
                            url.host == "uploads.mangadex.org" &&
                            url.encodedPath.startsWith("/covers/") &&
                            (url.encodedPath.endsWith(".512.jpg") || url.encodedPath.endsWith(".256.jpg"))
                        ) {
                            val originalCoverPath = url.encodedPath
                                .removeSuffix(".512.jpg")
                                .removeSuffix(".256.jpg")
                            val originalCoverUrl = url.newBuilder()
                                .encodedPath(originalCoverPath)
                                .build()
                            response.close()
                            response = chain.proceed(request.newBuilder().url(originalCoverUrl).build())
                        } else if (!response.isSuccessful && fallbackUrl != null) {
                            response.close()
                            response = chain.proceed(request.newBuilder().url(fallbackUrl).build())
                        }
                        response
                    } catch (e: IOException) {
                        response?.close()
                        if (fallbackUrl != null) {
                            chain.proceed(request.newBuilder().url(fallbackUrl).build())
                        } else {
                            throw e
                        }
                    }
                }
                .build()
                
            coil3.ImageLoader.Builder(context)
                .components {
                    add(coil3.network.okhttp.OkHttpNetworkFetcherFactory(callFactory = okHttpClient))
                    if (android.os.Build.VERSION.SDK_INT >= 28) {
                        add(coil3.gif.AnimatedImageDecoder.Factory())
                    } else {
                        add(coil3.gif.GifDecoder.Factory())
                    }
                }
                .build()
        }

        setContent {
            val themePreferences = remember { ThemePreferences(applicationContext) }
            val currentTheme by themePreferences.currentTheme.collectAsState()

            YohakuTheme(appTheme = currentTheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    MainNavigation(themePreferences = themePreferences)
                }
            }
        }
    }
}
