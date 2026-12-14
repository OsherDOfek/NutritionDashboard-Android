package com.osherdofek.nutritiondashboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

internal suspend fun compressImages(context: Context, uris: List<Uri>) = withContext(Dispatchers.IO) {
    require(uris.size in 1..4)
    uris.map { uri ->
        fun input() = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open image")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds=true }
        input().use { BitmapFactory.decodeStream(it,null,bounds) }
        var sample = 1
        while (max(bounds.outWidth,bounds.outHeight)/sample > 1600) sample *= 2
        val decoded = input().use { BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply { inSampleSize=sample }) }
            ?: throw IOException("Cannot decode image")
        val exif = try { input().use { ExifInterface(it) } } catch (_: IOException) { null }
        val matrix = Matrix().apply {
            if (exif?.isFlipped==true) postScale(-1f,1f)
            postRotate(exif?.rotationDegrees?.toFloat() ?: 0f)
        }
        val bitmap = if (matrix.isIdentity) decoded else Bitmap.createBitmap(decoded,0,0,decoded.width,decoded.height,matrix,true)
        try {
            val bytes = ByteArrayOutputStream()
            var quality = 88
            do {
                bytes.reset()
                bitmap.compress(Bitmap.CompressFormat.JPEG,quality,bytes)
                quality -= 8
            } while (bytes.size()>267_000 && quality>=40)
            if (bytes.size()>267_000) throw IOException("Image too large")
            Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP)
        } finally {
            if (bitmap !== decoded) bitmap.recycle()
            decoded.recycle()
        }
    }
}

@androidx.annotation.OptIn(markerClass = [androidx.camera.core.ExperimentalGetImage::class])
@Composable
internal fun CameraDialog(
    scan: Boolean, close: () -> Unit, onImage: (Uri) -> Unit, onBarcode: (String) -> Unit
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }
    val capture = remember { ImageCapture.Builder().build() }
    val latestCode by rememberUpdatedState(onBarcode)
    val latestPhoto by rememberUpdatedState(onImage)
    var ready by remember { mutableStateOf(false) }
    var taking by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    DisposableEffect(owner,scan) {
        val main = ContextCompat.getMainExecutor(context)
        val future = ProcessCameraProvider.getInstance(context)
        val executor = Executors.newSingleThreadExecutor()
        val accepted = AtomicBoolean(false)
        val disposed = AtomicBoolean(false)
        val detector = if (scan) BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_EAN_13,Barcode.FORMAT_EAN_8,
                Barcode.FORMAT_UPC_A,Barcode.FORMAT_UPC_E,Barcode.FORMAT_ITF).build()
        ) else null
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        val preview = Preview.Builder().build().apply { surfaceProvider=view.surfaceProvider }
        var provider: ProcessCameraProvider? = null
        if (detector != null) analysis.setAnalyzer(executor) { frame ->
            try {
                val media = frame.image
                if (disposed.get() || accepted.get() || media==null) frame.close()
                else detector.process(InputImage.fromMediaImage(media,frame.imageInfo.rotationDegrees))
                    .addOnSuccessListener(main) { codes ->
                        val value = codes.firstNotNullOfOrNull { it.rawValue?.takeIf(barcodePattern::matches) }
                        if (value!=null && !disposed.get() && accepted.compareAndSet(false,true)) latestCode(value)
                    }.addOnCompleteListener(main) { frame.close() }
            } catch (_: Exception) { frame.close() }
        }
        future.addListener({
            if (!disposed.get()) {
                try {
                    provider = future.get()
                    provider?.bindToLifecycle(owner,CameraSelector.DEFAULT_BACK_CAMERA,preview,if(scan) analysis else capture)
                    ready = true
                } catch (_: Exception) {
                    failure = "המצלמה אינה זמינה במכשיר הזה."
                }
            }
        },main)
        onDispose {
            disposed.set(true)
            analysis.clearAnalyzer()
            provider?.unbind(preview,analysis,capture)
            detector?.close()
            executor.shutdown()
        }
    }
    Dialog(onDismissRequest=close) {
        Surface(shape=RoundedCornerShape(22.dp),color=Surface) {
            Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                Text(if(scan) "סריקת ברקוד" else "צילום מזון",style=MaterialTheme.typography.titleLarge)
                AndroidView(factory={view},modifier=Modifier.fillMaxWidth().height(320.dp).clipToBounds())
                if (failure.isNotBlank()) Caption(failure)
                else if (scan) Caption("כוון את המצלמה אל הברקוד.")
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    if (!scan) Button(enabled=ready&&!taking,onClick={
                        taking = true
                        val file = File.createTempFile("nutrition-photo-",".jpg",context.cacheDir)
                        capture.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(),
                            ContextCompat.getMainExecutor(context),object: ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(result: ImageCapture.OutputFileResults) { latestPhoto(Uri.fromFile(file)) }
                                override fun onError(exception: ImageCaptureException) {
                                    file.delete()
                                    taking=false
                                    failure="הצילום נכשל. אפשר לנסות שוב."
                                }
                            })
                    }) { Text(if(taking) "מצלם…" else "צילום") }
                    TextButton(onClick=close,enabled=!taking) { Text("סגירה") }
                }
            }
        }
    }
}
