package com.zoomcam.nativeapp

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.camera2.interop.Camera2CameraInfo
import android.hardware.camera2.CameraCharacteristics
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

class MainActivity : AppCompatActivity() {
    private lateinit var preview: PreviewView
    private lateinit var capture: ImageCapture
    private lateinit var cameraExecutor: ExecutorService
    private var camera: Camera? = null
    private var front = false
    private var portrait = false
    private var zoom = 1f
    private lateinit var zoomText: TextView
    private lateinit var hardwareText: TextView
    private lateinit var zoomSlider: SeekBar
    private var maxSupportedZoom = 1f
    private lateinit var modeText: TextView
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) startCamera() else Toast.makeText(this, "Camera permission is required", Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraExecutor = Executors.newSingleThreadExecutor()
        buildUi()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else permission.launch(Manifest.permission.CAMERA)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xff101216.toInt()); setPadding(18, 22, 18, 18) }
        val header = TextView(this).apply { text = "ZOOMCAM"; textSize = 22f; setTextColor(-1); gravity = Gravity.CENTER; letterSpacing = .18f }
        root.addView(header, LinearLayout.LayoutParams(-1, 48))
        preview = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; scaleType = PreviewView.ScaleType.FILL_CENTER }
        root.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(0, 12, 0, 16) })
        modeText = TextView(this).apply { text = "PHOTO MODE"; textSize = 12f; setTextColor(0xffb9c2d0.toInt()); gravity = Gravity.CENTER }
        root.addView(modeText, LinearLayout.LayoutParams(-1, 28))
        val presets = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
        listOf(1f, 2f, 3f, 4f).forEach { factor ->
            val b = Button(this).apply { text = "${factor.toInt()}×"; setTextColor(-1); setBackgroundColor(0xff242a33.toInt()); setOnClickListener { setZoom(factor) } }
            presets.addView(b, LinearLayout.LayoutParams(0, 48, 1f).apply { setMargins(4, 4, 4, 4) })
        }
        root.addView(presets)
        zoomText = TextView(this).apply { text = "1.0×"; setTextColor(-1); gravity = Gravity.CENTER }
        root.addView(zoomText, LinearLayout.LayoutParams(-1, 30))
        hardwareText = TextView(this).apply { text = "Checking camera capability…"; textSize = 11f; setTextColor(0xff8993a2.toInt()); gravity = Gravity.CENTER }
        root.addView(hardwareText, LinearLayout.LayoutParams(-1, 22))
        zoomSlider = SeekBar(this).apply { max = 0; progress = 0; setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) { if (user) setZoom(1f + p / 100f) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        }) }
        root.addView(zoomSlider, LinearLayout.LayoutParams(-1, 38))
        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
        val switch = Button(this).apply { text = "FLIP"; setOnClickListener { front = !front; startCamera() } }
        val mode = Button(this).apply { text = "PORTRAIT"; setOnClickListener { portrait = !portrait; modeText.text = if (portrait) "PORTRAIT • SOFT BACKGROUND" else "PHOTO MODE"; text = if (portrait) "PHOTO" else "PORTRAIT" } }
        val shot = Button(this).apply { text = "●"; textSize = 25f; setTextColor(0xff101216.toInt()); setBackgroundColor(0xfff4f4f4.toInt()); setOnClickListener { takePhoto() } }
        controls.addView(switch, LinearLayout.LayoutParams(0, 58, 1f))
        controls.addView(shot, LinearLayout.LayoutParams(0, 64, 1.2f).apply { setMargins(10, 0, 10, 0) })
        controls.addView(mode, LinearLayout.LayoutParams(0, 58, 1f))
        root.addView(controls, LinearLayout.LayoutParams(-1, 72))
        setContentView(root)
    }

    private fun setZoom(value: Float) {
        val state = camera?.cameraInfo?.zoomState?.value ?: return
        maxSupportedZoom = state.maxZoomRatio.coerceAtLeast(1f)
        zoom = value.coerceIn(1f, maxSupportedZoom)
        camera?.cameraControl?.setZoomRatio(zoom)
        zoomText.text = String.format(Locale.US, "%.1f×  /  %.1f× max", zoom, maxSupportedZoom)
        if (::zoomSlider.isInitialized) zoomSlider.progress = ((zoom - 1f) * 100f).toInt().coerceIn(0, zoomSlider.max)
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            val p = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
            capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
            try {
                provider.unbindAll()
                camera = provider.bindToLifecycle(this, selector, p, capture)
                // CameraX remains usable on LIMITED devices; query capability instead of requiring FULL.
                val hardwareLevel = try {
                    val id = Camera2CameraInfo.from(camera!!.cameraInfo).getCameraCharacteristic(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
                    when (id) {
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                        else -> "UNKNOWN"
                    }
                } catch (_: Exception) { "CameraX compatible mode" }
                val actualMax = camera!!.cameraInfo.zoomState.value?.maxZoomRatio ?: 1f
                hardwareText.text = "Camera2: $hardwareLevel  •  Zoom supported: up to %.1f×".format(Locale.US, actualMax)
                zoomSlider.max = ((actualMax - 1f) * 100f).toInt().coerceAtLeast(0)
                setZoom(1f)
            } catch (e: Exception) { Toast.makeText(this, "Camera unavailable: ${e.message}", Toast.LENGTH_LONG).show() }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun takePhoto() {
        if (!::capture.isInitialized) return
        val file = File(cacheDir, "zoomcam_${System.currentTimeMillis()}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(file).build()
        capture.takePicture(options, cameraExecutor, object: ImageCapture.OnImageSavedCallback {
            override fun onError(exc: ImageCaptureException) { runOnUiThread { Toast.makeText(this@MainActivity, "Capture failed", Toast.LENGTH_SHORT).show() } }
            override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                if (portrait) applyPortrait(file) else saveAndOpen(file)
            }
        })
    }

    private fun applyPortrait(file: File) {
        try {
            val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return saveAndOpen(file)
            val options = SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build()
            val segmenter = Segmentation.getClient(options)
            segmenter.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { mask ->
                    val buffer = mask.buffer
                    buffer.rewind()
                    val mw = mask.width; val mh = mask.height
                    val scaledMask = android.graphics.Bitmap.createScaledBitmap(android.graphics.Bitmap.createBitmap(mw, mh, android.graphics.Bitmap.Config.ALPHA_8).apply {
                        copyPixelsFromBuffer(buffer)
                    }, bitmap.width, bitmap.height, true)
                    val blurred = android.graphics.Bitmap.createScaledBitmap(bitmap, max(1, bitmap.width / 18), max(1, bitmap.height / 18), true)
                    val background = android.graphics.Bitmap.createScaledBitmap(blurred, bitmap.width, bitmap.height, true)
                    val output = android.graphics.Bitmap.createBitmap(bitmap.width, bitmap.height, android.graphics.Bitmap.Config.ARGB_8888)
                    val canvas = android.graphics.Canvas(output)
                    canvas.drawBitmap(background, 0f, 0f, null)
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC) }
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    val maskPixels = IntArray(bitmap.width * bitmap.height)
                    scaledMask.getPixels(maskPixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    for (i in pixels.indices) if ((maskPixels[i] ushr 24) > 100) {
                        val x = i % bitmap.width; val y = i / bitmap.width
                        canvas.drawPoint(x.toFloat(), y.toFloat(), android.graphics.Paint().apply { color = pixels[i] })
                    }
                    file.outputStream().use { output.compress(android.graphics.Bitmap.CompressFormat.JPEG, 94, it) }
                    scaledMask.recycle(); blurred.recycle(); background.recycle(); output.recycle(); bitmap.recycle()
                    segmenter.close()
                    saveAndOpen(file)
                }.addOnFailureListener { segmenter.close(); saveAndOpen(file) }
        } catch (_: Exception) { saveAndOpen(file) }
    }

    private fun saveAndOpen(file: File) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "ZoomCam_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(java.util.Date())}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ZoomCam")
            }
            contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)?.let { uri ->
                contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            }
            runOnUiThread {
                Toast.makeText(this, "Saved to Pictures/ZoomCam", Toast.LENGTH_SHORT).show()
                startActivity(android.content.Intent(this, PhotoActivity::class.java).putExtra("path", file.absolutePath))
            }
        } catch (e: Exception) { runOnUiThread { Toast.makeText(this, "Save failed", Toast.LENGTH_SHORT).show() } }
    }

    override fun onDestroy() { super.onDestroy(); cameraExecutor.shutdown() }
}