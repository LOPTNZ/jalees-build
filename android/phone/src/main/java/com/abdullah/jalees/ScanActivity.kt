package com.abdullah.jalees

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import jalees.base.Words
import jalees.ui.*
import java.util.concurrent.Executors

/** The camera on a book's barcode; «many»: book after book, until «إنهاء». */
class ScanActivity : ComponentActivity() {
    private val many by lazy { intent.getBooleanExtra("many", false) }
    private var codes by mutableStateOf(listOf<String>()); private var torch by mutableStateOf(false); private var flash by mutableStateOf(false)
    private lateinit var view: PreviewView; private var camera: Camera? = null; private var scanner: BarcodeScanner? = null; private val exec = Executors.newSingleThreadExecutor(); private var over = false
    private val asked = registerForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) start() else { Toasts.shared.say("اسمح لجليس باستخدام الكاميرا من الإعدادات"); end(null) } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0)); view = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        setContent { Jalees { Over1() } }
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start() else asked.launch(Manifest.permission.CAMERA)
    }
    @Composable private fun Over1() = Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTransformGestures { _, _, z, _ -> camera?.let { c -> c.cameraInfo.zoomState.value?.let { s -> c.cameraControl.setZoomRatio((s.zoomRatio * z).coerceIn(s.minZoomRatio, s.maxZoomRatio)) } } } }) {
        val dark = Color.Black.copy(alpha = 0.5f); val white = Color.White
        // (a run of scans is never lost to Back: it ends with what was scanned)
        BackHandler { end(codes.takeIf { many && it.isNotEmpty() }) }
        AndroidView({ view }, Modifier.fillMaxSize()); Box(Modifier.align(Alignment.Center).size(290.dp, 170.dp).border(3.dp, white.copy(alpha = 0.85f), RoundedCornerShape(18.dp)))
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = LocalInsets.current.top + 12.dp).padding(horizontal = 16.dp), Arrangement.SpaceBetween) { Box(Modifier.press { end(null) }.clip(Corner.pill).background(dark).height(42.dp).padding(horizontal = 20.dp), Alignment.Center) { T("إلغاء", body(16, color = white)) }
            if (flash) Box(Modifier.press(label = "الكشاف") { torch = !torch; camera?.cameraControl?.enableTorch(torch) }.size(42.dp).clip(Corner.pill).background(if (torch) hex("e9a23b") else dark), Alignment.Center) { Icon(Ic.Bolt, 20, white) } }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = LocalInsets.current.bottom + 24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            T(if (many) "امسح باركود كتاب ورا كتاب، وفي الآخر اضغط «إنهاء»" else "وجّه الكاميرا على الباركود اللي خلف الكتاب", body(15, Semi, white), Modifier.fillMaxWidth().clip(Corner.button).background(dark).padding(horizontal = 16.dp, vertical = 12.dp), align = TextAlign.Center)
            if (many) { T(if (codes.isEmpty()) "ما مسحت شي بعد" else "مسحت " + Words.cnt(codes.size, Words.books), body(16, Semi, white)); JButton("إنهاء", primary = true, on = codes.isNotEmpty()) { end(codes) } }
        }
    }
    private fun start() { val f = ProcessCameraProvider.getInstance(this); f.addListener({ if (!over) try {
        val sc = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E).build()); scanner = sc
        val look = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build().apply { setAnalyzer(exec) { read(sc, it) } }
        val p = f.get(); p.unbindAll(); camera = p.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }, look).also { flash = it.cameraInfo.hasFlashUnit() }
    } catch (_: Exception) { Toasts.shared.say("تعذّر تشغيل الكاميرا"); end(null) } }, ContextCompat.getMainExecutor(this)) }
    @androidx.annotation.OptIn(ExperimentalGetImage::class) private fun read(sc: BarcodeScanner, x: ImageProxy) { val img = x.image; if (img == null || over) { x.close(); return }
        sc.process(InputImage.fromMediaImage(img, x.imageInfo.rotationDegrees)).addOnSuccessListener { l -> l.firstNotNullOfOrNull { it.rawValue?.trim()?.takeIf(String::isNotEmpty) }?.let(::found) }.addOnCompleteListener { x.close() } }
    private fun found(v: String) { if (over || v in codes) return; host.tick("ok"); codes = codes + v; if (!many) end(codes) }
    private fun end(l: List<String>?) { if (over) return; over = true; if (l == null) setResult(Activity.RESULT_CANCELED) else setResult(Activity.RESULT_OK, Intent().putStringArrayListExtra("codes", ArrayList(l))); finish() }
    override fun onDestroy() { over = true; scanner?.close(); exec.shutdown(); super.onDestroy() }
}
