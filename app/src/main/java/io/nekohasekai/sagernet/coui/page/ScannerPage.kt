package io.nekohasekai.sagernet.coui.page

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.coui.ui.CouiPageScaffold
import io.nekohasekai.sagernet.coui.ui.CouiTopBarStyle
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.R
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * QR scanner: CameraX preview + zxing decode of the Y plane. On a hit, [onResult] gets the text and the page pops.
 * Falls back to the image picker when there is no camera, permission is denied, or the camera fails to start.
 */
@Composable
fun ScannerPage(onBack: () -> Unit, onResult: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hasCamera = remember {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (hasCamera && !granted) permission.launch(Manifest.permission.CAMERA) }

    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanned = remember { AtomicBoolean(false) }
    val disposed = remember { AtomicBoolean(false) }
    val providerHolder = remember { arrayOfNulls<ProcessCameraProvider>(1) }
    var cameraFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val decodeScratch = remember { DecodeScratch() }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching { decodeImageUri(context, uri) }.getOrNull()
                }
                if (!text.isNullOrBlank()) {
                    if (scanned.compareAndSet(false, true)) onResult(text)
                } else {
                    snackbar.showSnackbar(context.getString(R.string.action_import_err))
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            disposed.set(true)
            runCatching { providerHolder[0]?.unbindAll() }
            providerHolder[0] = null
            runCatching { executor.shutdownNow() }
        }
    }

    CouiPageScaffold(
        title = stringResource(R.string.add_profile_methods_scan_qr_code),
        modifier = modifier,
        onBack = onBack,
        topBarStyle = CouiTopBarStyle.Small,
        wide = isWideWindow(),
        snackbarHostState = snackbar,
    ) { scope ->
        Box(Modifier.fillMaxSize().padding(scope.contentPadding)) {
            when {
                !hasCamera -> ScannerFallback(
                    message = stringResource(R.string.scanner_no_camera),
                    onPickImage = { imagePicker.launch("image/*") },
                )
                !granted -> ScannerFallback(
                    message = stringResource(R.string.scanner_camera_permission_denied),
                    onRetry = { permission.launch(Manifest.permission.CAMERA) },
                    onPickImage = { imagePicker.launch("image/*") },
                )
                cameraFailed -> ScannerFallback(
                    message = stringResource(R.string.scanner_no_camera),
                    onRetry = { cameraFailed = false },
                    onPickImage = { imagePicker.launch("image/*") },
                )
                else -> AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val previewView = PreviewView(ctx)
                        try {
                            val providerFuture = ProcessCameraProvider.getInstance(ctx)
                            providerFuture.addListener({
                                if (disposed.get()) return@addListener
                                try {
                                    val provider = providerFuture.get()
                                    if (disposed.get()) {
                                        runCatching { provider.unbindAll() }
                                        return@addListener
                                    }
                                    providerHolder[0] = provider
                                    val preview = Preview.Builder().build().also {
                                        it.surfaceProvider = previewView.surfaceProvider
                                    }
                                    val analysis = ImageAnalysis.Builder()
                                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                        .build()
                                    val reader = MultiFormatReader()
                                    analysis.setAnalyzer(executor) { proxy ->
                                        try {
                                            if (!disposed.get() && !scanned.get()) {
                                                val text = decode(proxy, reader, decodeScratch)
                                                if (text != null && scanned.compareAndSet(false, true)) {
                                                    previewView.post {
                                                        runCatching { analysis.clearAnalyzer() }
                                                        runCatching { provider.unbindAll() }
                                                        if (!disposed.get()) onResult(text)
                                                    }
                                                }
                                            }
                                        } catch (_: Exception) {
                                        } finally {
                                            proxy.close()
                                        }
                                    }
                                    provider.unbindAll()
                                    provider.bindToLifecycle(
                                        lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis
                                    )
                                } catch (e: Throwable) {
                                    Logs.w(e)
                                    runCatching { providerHolder[0]?.unbindAll() }
                                    previewView.post { cameraFailed = true }
                                }
                            }, ContextCompat.getMainExecutor(ctx))
                        } catch (e: Throwable) {
                            Logs.w(e)
                            previewView.post { cameraFailed = true }
                        }
                        previewView
                    },
                )
            }
        }
    }
}

@Composable
private fun ScannerFallback(
    message: String,
    onRetry: (() -> Unit)? = null,
    onPickImage: () -> Unit,
) {
    val colors = COUITheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = message,
            style = COUITheme.textStyles.bodyM,
            color = colors.labelSecondary,
        )
        Spacer(Modifier.height(16.dp))
        if (onRetry != null) {
            TextButton(
                text = stringResource(R.string.coui_update_retry),
                onClick = onRetry,
            )
            Spacer(Modifier.height(8.dp))
        }
        TextButton(
            text = stringResource(R.string.scanner_select_image),
            onClick = onPickImage,
        )
    }
}

/** Reusable Y-plane buffers for [decode]: the analyzer runs per frame, so avoid allocating each time. */
private class DecodeScratch {
    var data = ByteArray(0)
    var tight = ByteArray(0)
}

private fun decode(proxy: ImageProxy, reader: MultiFormatReader, scratch: DecodeScratch): String? {
    val plane = proxy.planes[0]
    val buffer = plane.buffer
    val width = proxy.width
    val height = proxy.height
    if (width <= 0 || height <= 0) return null
    val rowStride = plane.rowStride
    val size = buffer.remaining()
    if (size <= 0) return null
    if (scratch.data.size < size) scratch.data = ByteArray(size)
    val data = scratch.data
    buffer.get(data, 0, size)
    // Crop to the row stride so the luminance source is tight; reject malformed planes instead of overrunning.
    val tight: ByteArray
    if (rowStride == width) {
        if (size < width * height) return null
        tight = data
    } else {
        val needed = (height - 1) * rowStride + width
        if (rowStride < width || needed > size) return null
        val tightSize = width * height
        if (scratch.tight.size < tightSize) scratch.tight = ByteArray(tightSize)
        tight = scratch.tight
        for (y in 0 until height) System.arraycopy(data, y * rowStride, tight, y * width, width)
    }
    val source = PlanarYUVLuminanceSource(tight, width, height, 0, 0, width, height, false)
    return try {
        reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
    } catch (_: Exception) {
        null
    } finally {
        reader.reset()
    }
}

/** Decodes a QR code from an image picked by the user; runs on IO (BitmapFactory + pure zxing). */
private fun decodeImageUri(context: Context, uri: Uri): String? {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
    while (maxSide / sample > 1024) sample *= 2
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
    return try {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) {
            null
        } else {
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val source = RGBLuminanceSource(width, height, pixels)
            val reader = MultiFormatReader()
            reader.setHints(
                mapOf(
                    DecodeHintType.TRY_HARDER to true,
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                )
            )
            try {
                reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
            } catch (_: Exception) {
                null
            } finally {
                reader.reset()
            }
        }
    } finally {
        bitmap.recycle()
    }
}
