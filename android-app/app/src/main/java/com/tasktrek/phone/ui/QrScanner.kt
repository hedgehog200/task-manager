// QR-сканер для мгновенного подключения к ПК: CameraX + ML Kit Barcode (без NDK).
package com.tasktrek.phone.ui

import android.net.Uri
import android.util.Log
import android.view.ViewGroup
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Разбирает `tasktrek://sync?url=...&token=...` (или голый http-адрес). */
fun parseSyncQr(raw: String): Pair<String, String>? {
    val trimmed = raw.trim()
    if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed to "dev-token-v1"
    val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
    val url = uri.getQueryParameter("url")
    val token = uri.getQueryParameter("token")?.takeIf { it.isNotBlank() } ?: "dev-token-v1"
    return if (!url.isNullOrBlank() && (url.startsWith("http://") || url.startsWith("https://"))) url to token else null
}

@OptIn(ExperimentalGetImage::class)
@Composable
fun QrScanner(onResult: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        )
    }
    val executor: ExecutorService = remember { Executors.newSingleThreadExecutor() }
    val handled = remember { AtomicBoolean(false) }

    AndroidView(
        factory = { previewView.apply { layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) } },
        modifier = modifier.fillMaxSize(),
    )

    LaunchedEffect(Unit) {
        runCatching {
            val provider = ProcessCameraProvider.getInstance(context).get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { a ->
                    a.setAnalyzer(executor) { proxy ->
                        val media = proxy.image
                        if (media != null && !handled.get()) {
                            val image = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
                            scanner.process(image)
                                .addOnSuccessListener { codes ->
                                    val value = codes.firstOrNull()?.rawValue
                                    if (!value.isNullOrBlank() && handled.compareAndSet(false, true)) onResult(value)
                                }
                                .addOnFailureListener { Log.w("TaskTrekQR", "barcode", it) }
                                .addOnCompleteListener { proxy.close() }
                        } else proxy.close()
                    }
                }
            provider.unbindAll()
            provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }.onFailure { Log.e("TaskTrekQR", "camera", it) }
    }

    DisposableEffect(Unit) {
        onDispose {
            executor.shutdownNow()
            scanner.close()
        }
    }
}

/** Рамка сканера поверх превью — чисто декоративная, без лишних глифов. */
@Composable
fun ScannerOverlay(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize())
}
