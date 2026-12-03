package com.zoomcam.nativeapp

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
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
        val bg = 0xff0e1013.toInt()
        val card = 0xdd181b20.toInt()
        val line = 0xff343941.toInt()
        val accent = 0xfff0b73a.toInt()
        val white = 0xffece8e1.toInt()
        val muted = 0xff9aa0a8.toInt()
        fun rounded(color: Int, radius: Float, stroke: Int = 0): android.graphics.drawable.GradientDrawable =
            android.graphics.drawable.GradientDrawable().apply {
                setColor(color); cornerRadius = radius
                if (stroke != 0) setStroke(dp(1), stroke)
            }
        fun label(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
            text = value; textSize = size; setTextColor(color); gravity = Gravity.CENTER
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        fun pill(value: String, selected: Boolean = false, onClick: () -> Unit): TextView =
            label(value, 14f, if (selected) 0xff1b1d20.toInt() else white, true).apply {
                setPadding(dp(18), 0, dp(18), 0)
                background = rounded(if (selected) accent else card, dp(24).toFloat(), if (selected) accent else line)
                setOnClickListener { onClick() }
            }

        val root = FrameLayout(this).apply { setBackgroundColor(bg) }
        preview = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = rounded(0xdd0e1013.toInt(), dp(18).toFloat())
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
        brand.addView(label("ZOOMCAM", 19f, white, true))
        brand.addView(label("MOBILE CAMERA", 9f, muted, true))
        header.addView(brand, LinearLayout.LayoutParams(0, dp(48), 1f))
        val hdr = pill("HDR", false) {
            Toast.makeText(this, "HDR enhancement is not available in this capture mode yet", Toast.LENGTH_SHORT).show()
        }
        header.addView(hdr, LinearLayout.LayoutParams(-2, dp(38)).apply { setMargins(0, 0, dp(8), 0) })
        val gallery = pill("PHOTOS") {
            Toast.makeText(this, "Photos are saved in Pictures/ZoomCam", Toast.LENGTH_SHORT).show()
        }
        header.addView(gallery, LinearLayout.LayoutParams(-2, dp(38)))
        val topParams = FrameLayout.LayoutParams(-1, dp(68), Gravity.TOP)
        topParams.setMargins(dp(12), dp(12), dp(12), 0)
        root.addView(header, topParams)

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(18))
            background = rounded(0xf20e1013.toInt(), dp(26).toFloat(), 0xff30343a.toInt())
        }
        modeText = label("PHOTO MODE  •  READY", 11f, muted, true)
        panel.addView(modeText, LinearLayout.LayoutParams(-1, dp(25)))

        val zoomRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf(1f, 2f, 3f, 4f).forEach { factor ->
            val b = label("${factor.toInt()}×", 14f, white, true).apply {
                background = rounded(card, dp(22).toFloat(), line)
                setOnClickListener { setZoom(factor) }
            }
            zoomRow.addView(b, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
        panel.addView(zoomRow, LinearLayout.LayoutParams(-1, dp(50)))

        zoomText = label("1.0×", 16f, accent, true)
        panel.addView(zoomText, LinearLayout.LayoutParams(-1, dp(28)))
        zoomSlider = SeekBar(this).apply {
            max = 300; progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) { if (user) setZoom(1f + p / 100f) }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        panel.addView(zoomSlider, LinearLayout.LayoutParams(-1, dp(34)))
        hardwareText = label("CAMERA READY  •  CHECKING CAPABILITIES", 9f, muted)
        panel.addView(hardwareText, LinearLayout.LayoutParams(-1, dp(22)))

        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
        val flip = label("↻", 28f, white, false).apply {
            background = rounded(card, dp(30).toFloat(), line)
            setOnClickListener { front = !front; startCamera() }
        }
        val shot = FrameLayout(this).apply {
            background = rounded(white, dp(40).toFloat())
            val inner = View(this@MainActivity).apply { background = rounded(white, dp(32).toFloat(), bg) }
            addView(inner, FrameLayout.LayoutParams(dp(58), dp(58), Gravity.CENTER))
            setOnClickListener { takePhoto() }
        }
        var modeButton: TextView? = null
        modeButton = pill(if (portrait) "PORTRAIT" else "PHOTO") {
            portrait = !portrait
            modeText.text = if (portrait) "PORTRAIT MODE  •  SOFT BACKGROUND" else "PHOTO MODE  •  READY"
            modeButton?.text = if (portrait) "PORTRAIT" else "PHOTO"
        }
        controls.addView(flip, LinearLayout.LayoutParams(dp(58), dp(58)))
        controls.addView(shot, LinearLayout.LayoutParams(dp(76), dp(76)).apply { setMargins(dp(34), 0, dp(34), 0) })
        controls.addView(modeButton, LinearLayout.LayoutParams(dp(104), dp(48)))
        panel.addView(controls, LinearLayout.LayoutParams(-1, dp(82)))

        val bottomParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        bottomParams.setMargins(dp(10), 0, dp(10), dp(10))
        root.addView(panel, bottomParams)
        setContentView(root)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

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