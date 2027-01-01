package dev.btkb

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

/** Shows the camera until it sees the receiver's QR code, then returns its text as [RESULT]. */
class ScanActivity : Activity(), SurfaceHolder.Callback {
    private val cameras by lazy { getSystemService(CameraManager::class.java) }
    private val worker = HandlerThread("scan").apply { start() }
    private val background = Handler(worker.looper)
    private lateinit var cameraId: String
    private lateinit var size: Size
    private lateinit var preview: SurfaceView
    private lateinit var hint: TextView

    private var surfaceReady = false
    private var opening = false
    private var camera: CameraDevice? = null
    private var reader: ImageReader? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        try {
            chooseCamera()
        } catch (e: Exception) { // Some phones throw undocumented ones here.
            fail(e)
            return
        }
        setContentView(buildLayout())
        if (!allowed()) requestPermissions(arrayOf(Manifest.permission.CAMERA), 0)
    }

    override fun onDestroy() {
        closeCamera()
        worker.quitSafely()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        // An empty answer means that the question was interrupted, for example by turning the phone.
        if (allowed()) openCamera() else if (grantResults.isNotEmpty()) giveUp(R.string.scan_permission)
    }

    private fun allowed() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun chooseCamera() {
        val ids = cameras.cameraIdList
        cameraId = ids.firstOrNull {
            cameras.getCameraCharacteristics(it)[CameraCharacteristics.LENS_FACING] == CameraCharacteristics.LENS_FACING_BACK
        } ?: ids.first()
        val sizes = cameras.getCameraCharacteristics(cameraId)[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]!!
        val shown = sizes.getOutputSizes(SurfaceHolder::class.java).toSet()
        size = sizes.getOutputSizes(ImageFormat.YUV_420_888).filter { it in shown }
            .minBy { abs(it.width * it.height - GOOD_WIDTH * GOOD_HEIGHT) }
    }

    private fun buildLayout() = FrameLayout(this).apply {
        setBackgroundColor(getColor(R.color.background))
        preview = SurfaceView(context).apply {
            holder.setFixedSize(size.width, size.height)
            holder.addCallback(this@ScanActivity)
        }
        addView(preview, FrameLayout.LayoutParams(1, 1, Gravity.CENTER))
        // The largest picture that fits without being stretched.
        addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val (w, h) = (right - left) to (bottom - top)
            val (long, short) = size.width to size.height
            val (pictureWidth, pictureHeight) = if (w >= h) long to short else short to long
            val scale = minOf(w.toFloat() / pictureWidth, h.toFloat() / pictureHeight)
            val params = preview.layoutParams
            val (newWidth, newHeight) = (pictureWidth * scale).toInt() to (pictureHeight * scale).toInt()
            if (params.width != newWidth || params.height != newHeight) {
                params.width = newWidth
                params.height = newHeight
                post { preview.layoutParams = params }
            }
        }
        val space = (16 * resources.displayMetrics.density).toInt()
        hint = TextView(context).apply {
            setText(R.string.scan_hint)
            setTextColor(Look.TEXT)
            setBackgroundColor(getColor(R.color.background))
            setPadding(space, space / 2, space, space / 2)
        }
        addView(hint, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = space })
        val cancel = Button(context).apply {
            setText(R.string.cancel)
            setOnClickListener { finish() }
        }
        addView(cancel, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = space })
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        // The camera accepts only the size it offered, which may arrive with the second call.
        surfaceReady = width == size.width && height == size.height
        openCamera()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
        closeCamera()
    }

    @SuppressLint("MissingPermission") // allowed() is that check.
    private fun openCamera() {
        if (!surfaceReady || !allowed() || opening || camera != null) return
        opening = true
        try {
            cameras.openCamera(cameraId, mainExecutor, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    opening = false
                    if (!surfaceReady) {
                        device.close()
                        return
                    }
                    camera = device
                    runCatching { startPreview(device) }.onFailure(::fail)
                }

                override fun onDisconnected(device: CameraDevice) {
                    opening = false
                    device.close()
                    if (surfaceReady) giveUp(R.string.scan_failed) // another app took the camera
                }

                override fun onError(device: CameraDevice, error: Int) {
                    opening = false
                    device.close()
                    fail(IllegalStateException("camera error $error"))
                }
            })
        } catch (e: Exception) {
            fail(e)
        }
    }

    private fun startPreview(device: CameraDevice) {
        val reader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2)
        this.reader = reader
        reader.setOnImageAvailableListener(::look, background)
        val targets = listOf(preview.holder.surface, reader.surface)
        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            targets.forEach(::addTarget)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }.build()
        device.createCaptureSession(
            SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR, targets.map(::OutputConfiguration), mainExecutor,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (camera !== device) return
                        runCatching { session.setRepeatingRequest(request, null, background) }.onFailure(::fail)
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) =
                        fail(IllegalStateException("camera session refused"))
                },
            ),
        )
    }

    /** Runs on the background thread for each picture it has time for. */
    private fun look(reader: ImageReader) {
        val text = try {
            reader.acquireLatestImage()?.use { image ->
                val plane = image.planes[0]
                val stride = plane.rowStride
                // The last row may be shorter in memory than the others.
                val pixels = ByteArray(stride * image.height)
                plane.buffer.get(pixels, 0, minOf(pixels.size, plane.buffer.remaining()))
                LumaFrame(pixels, stride, image.width, image.height).readQr()
            }
        } catch (e: IllegalStateException) {
            null // closed meanwhile
        } ?: return
        runOnUiThread {
            if (isFinishing) return@runOnUiThread
            if (PairingCode.parse(text) == null) {
                hint.setText(R.string.scan_other)
            } else {
                setResult(RESULT_OK, Intent().putExtra(RESULT, text))
                finish()
            }
        }
    }

    private fun closeCamera() {
        camera?.close()
        camera = null
        reader?.close()
        reader = null
    }

    private fun fail(e: Throwable) {
        Log.w("BTKB", "scan", e)
        giveUp(R.string.scan_failed)
    }

    private fun giveUp(reason: Int) {
        if (isFinishing) return
        Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
        finish()
    }

    companion object {
        const val RESULT = "text"
        private const val GOOD_WIDTH = 1280
        private const val GOOD_HEIGHT = 720
    }
}
