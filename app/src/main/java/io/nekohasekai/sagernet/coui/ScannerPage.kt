package io.nekohasekai.sagernet.coui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.coui.kit.EmptyState
import io.nekohasekai.sagernet.coui.kit.KitIcons
import java.util.concurrent.Executors

/**
 * QR scanner: CameraX preview + zxing decode of the Y plane. On a hit, [onResult] gets the text and the page pops.
 * Falls back to the image picker when there is no camera.
 */
@Composable
fun ScannerPage(onBack: () -> Unit, onResult: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var delivered by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }

    val executor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) { onDispose { executor.shutdown() } }

    CouiPageScaffold(
        title = stringResource(R.string.add_profile_methods_scan_qr_code),
        modifier = modifier,
        onBack = onBack,
        topBarStyle = CouiTopBarStyle.Small,
        wide = isWideWindow(),
    ) { scope ->
        Box(
            Modifier.fillMaxSize().padding(scope.contentPadding),
            contentAlignment = Alignment.Center,
        ) {
            if (granted) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val previewView = PreviewView(ctx)
                        val providerFuture = ProcessCameraProvider.getInstance(ctx)
                        providerFuture.addListener({
                            val provider = providerFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                            val reader = MultiFormatReader()
                            analysis.setAnalyzer(executor) { proxy ->
                                val text = decode(proxy, reader)
                                proxy.close()
                                if (text != null) {
                                    previewView.post {
                                        if (!delivered) {
                                            delivered = true
                                            onResult(text)
                                        }
                                    }
                                }
                            }
                            provider.unbindAll()
                            provider.bindToLifecycle(
                                lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis
                            )
                        }, ContextCompat.getMainExecutor(ctx))
                        previewView
                    },
                )
            } else {
                EmptyState(
                    icon = KitIcons.Shield,
                    title = stringResource(R.string.coui_camera_permission_title),
                    subtitle = stringResource(R.string.coui_camera_permission_body),
                    actionText = stringResource(R.string.coui_camera_permission_action),
                    onActionClick = { permission.launch(Manifest.permission.CAMERA) },
                )
            }
        }
    }
}

private fun decode(proxy: ImageProxy, reader: MultiFormatReader): String? {
    val plane = proxy.planes[0]
    val buffer = plane.buffer
    val data = ByteArray(buffer.remaining())
    buffer.get(data)
    val width = proxy.width
    val height = proxy.height
    val rowStride = plane.rowStride
    // Crop to the row stride so the luminance source is tight.
    val tight = if (rowStride == width) data else ByteArray(width * height).also { out ->
        for (y in 0 until height) System.arraycopy(data, y * rowStride, out, y * width, width)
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
