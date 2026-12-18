package app.sucher

import android.Manifest
import android.animation.ValueAnimator
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.text.InputType
import android.util.Size
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ZoomState
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import app.sucher.OverlayView.St
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

class MainActivity : ComponentActivity() {

    private val colY = 0xFFFFD60A.toInt()
    private val colInk = 0xFFF5F5F2.toInt()
    private val colMut = 0xFF9B9B97.toInt()
    private val colPan = 0xFF1C1C1E.toInt()
    private val colPan2 = 0xFF2C2C2E.toInt()
    private val defaultModel = "claude-sonnet-5-5"
    private val aspects = listOf(3 to 4, 4 to 5, 1 to 1, 9 to 16, 4 to 3, 16 to 9)
    private var ai = 0

    // camera screen
    private lateinit var previewView: PreviewView
    private lateinit var stillView: ImageView
    private lateinit var overlay: OverlayView
    private lateinit var flashView: View
    private lateinit var chipsRow: LinearLayout
    private lateinit var chipsScroll: HorizontalScrollView
    private lateinit var zoomRow: LinearLayout
    private lateinit var whyText: TextView
    private lateinit var hintText: TextView
    private lateinit var actBtn: ImageView
    private lateinit var thumbBtn: ImageView
    private lateinit var shutter: ShutterView
    private lateinit var closeBtn: ImageView
    private lateinit var aspBtn: TextView
    private lateinit var gridBtn: ImageView
    private lateinit var camLayer: LinearLayout
    private lateinit var edLayer: LinearLayout

    // editor screen
    private lateinit var edImage: ImageView
    private lateinit var edInfo: TextView
    private lateinit var panel: FrameLayout
    private lateinit var undoBtn: ImageView
    private lateinit var redoBtn: ImageView
    private lateinit var saveBtn: TextView
    private lateinit var dateSwitch: Switch
    private val tabViews = ArrayList<TextView>()
    private val lookItems = HashMap<String, ImageView>()
    private val frameItems = HashMap<String, ImageView>()
    private val adjBars = ArrayList<SeekBar>()
    private val adjVals = ArrayList<TextView>()
    private val fxBars = ArrayList<SeekBar>()
    private val fxVals = ArrayList<TextView>()

    // camera state
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private val anaExec: ExecutorService = Executors.newSingleThreadExecutor()
    private val workExec: ExecutorService = Executors.newSingleThreadExecutor()
    private val tracker = Tracker()
    @Volatile private var trackOn = false
    @Volatile private var trackPauseUntil = 0L
    @Volatile private var vfWidth = 1f
    private var lastZoom = 0f
    private var preZoom = 1f
    private var zoomAnim: ValueAnimator? = null

    // composition state
    private var still: Bitmap? = null
    private var suggs = ArrayList<Sugg>()
    private var active: Sugg? = null
    private var touched = false
    private var scanGen = 0
    private val motion = PointF()
    private val scanSnap = PointF()
    private val scanBounds = RectF()
    private var centeredSince = 0L
    private var capturing = false
    private val main = Handler(Looper.getMainLooper())
    private val lockRun = Runnable { lockFrame() }

    // editor state
    private var edFull: Bitmap? = null
    private var edBase: Bitmap? = null
    private var edTiny: Bitmap? = null
    private var edDate = 0L
    private val es = EditState()
    private val hist = ArrayList<EditState>()
    private var hi = -1
    @Volatile private var renderGen = 0
    private var tab = 0
    private var savedKey: String? = null
    private var savedUri: Uri? = null

    private val camPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startCamera() else {
            hintText.text = "Ohne Kamera-Erlaubnis kannst du Fotos aus der Galerie wählen."
            toast("Kamera nicht erlaubt")
        }
    }
    private val picker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) loadStill(uri)
    }

    // ------------------------------------------------------------------ setup

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        camLayer = buildCamera()
        edLayer = buildEditor()
        edLayer.visibility = View.GONE
        root.addView(camLayer, FrameLayout.LayoutParams(-1, -1))
        root.addView(edLayer, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                onBack()
            }
        })
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            camPerm.launch(Manifest.permission.CAMERA)
        }
        updateUi()
    }

    override fun onDestroy() {
        super.onDestroy()
        anaExec.shutdown()
        workExec.shutdown()
    }

    // ------------------------------------------------------------------ small UI helpers

    private fun dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density).roundToInt()

    private fun round(color: Int, r: Number, stroke: Int = 0, sw: Number = 0): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(r).toFloat()
        if (sw.toFloat() > 0f) g.setStroke(max(1, dp(sw)), stroke)
        return g
    }

    private fun pill(text: String, bg: Int, fg: Int = colInk): TextView {
        val t = TextView(this)
        t.text = text
        t.setTextColor(fg)
        t.textSize = 13.5f
        t.typeface = Typeface.DEFAULT_BOLD
        t.gravity = Gravity.CENTER
        t.setPadding(dp(14), 0, dp(14), 0)
        t.background = round(bg, 100)
        t.isSingleLine = true
        return t
    }

    private fun iconBtn(res: Int, tint: Int = colInk, size: Int = 44): ImageView {
        val iv = ImageView(this)
        iv.setImageResource(res)
        iv.imageTintList = ColorStateList.valueOf(tint)
        iv.scaleType = ImageView.ScaleType.CENTER
        iv.layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        val tv = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
        iv.setBackgroundResource(tv.resourceId)
        iv.isClickable = true
        return iv
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun fmtZ(v: Float): String {
        val r = v.roundToInt()
        if (abs(v - r) < 0.06f) return "$r×"
        val s = String.format(Locale.GERMANY, "%.1f×", v)
        return if (v < 1f) s.removePrefix("0") else s
    }

    private fun fmtV(v: Int): String = if (v > 0) "+$v" else "$v"

    private fun aspect(): Float = aspects[ai].first.toFloat() / aspects[ai].second

    // ------------------------------------------------------------------ camera screen layout

    private fun buildCamera(): LinearLayout {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL

        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(6), 0, dp(6), 0)
        val settings = iconBtn(R.drawable.ic_tune)
        settings.contentDescription = "Einstellungen"
        settings.setOnClickListener { openSettings() }
        closeBtn = iconBtn(R.drawable.ic_close)
        closeBtn.contentDescription = "Zurück zur Kamera"
        closeBtn.visibility = View.GONE
        closeBtn.setOnClickListener { backToLive() }
        aspBtn = pill("3:4", colPan)
        aspBtn.contentDescription = "Seitenverhältnis"
        aspBtn.setOnClickListener { cycleAspect() }
        val title = TextView(this)
        title.text = "Sucher."
        title.setTextColor(colInk)
        title.textSize = 17f
        title.typeface = Typeface.DEFAULT_BOLD
        title.gravity = Gravity.CENTER
        gridBtn = iconBtn(R.drawable.ic_grid, colY)
        gridBtn.contentDescription = "Raster ein/aus"
        gridBtn.setOnClickListener {
            overlay.grid = !overlay.grid
            gridBtn.imageTintList = ColorStateList.valueOf(if (overlay.grid) colY else colMut)
            overlay.invalidate()
        }
        top.addView(settings)
        top.addView(closeBtn)
        top.addView(aspBtn, LinearLayout.LayoutParams(-2, dp(34)).apply { marginStart = dp(4) })
        top.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(gridBtn)
        col.addView(top, LinearLayout.LayoutParams(-1, dp(56)))

        val holder = FrameLayout(this)
        val box = AspectBox(this, 0.75f)
        box.setBackgroundColor(0xFF0B0B0B.toInt())
        box.clipToOutline = true
        box.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, dp(16).toFloat())
            }
        }
        previewView = PreviewView(this)
        previewView.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        previewView.scaleType = PreviewView.ScaleType.FILL_CENTER
        stillView = ImageView(this)
        stillView.scaleType = ImageView.ScaleType.FIT_CENTER
        stillView.setBackgroundColor(Color.BLACK)
        stillView.visibility = View.GONE
        overlay = OverlayView(this)
        flashView = View(this)
        flashView.setBackgroundColor(Color.WHITE)
        flashView.alpha = 0f
        box.addView(previewView, FrameLayout.LayoutParams(-1, -1))
        box.addView(stillView, FrameLayout.LayoutParams(-1, -1))
        box.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        box.addView(flashView, FrameLayout.LayoutParams(-1, -1))
        chipsRow = LinearLayout(this)
        chipsRow.orientation = LinearLayout.HORIZONTAL
        chipsRow.setPadding(dp(10), 0, dp(10), 0)
        chipsScroll = HorizontalScrollView(this)
        chipsScroll.isHorizontalScrollBarEnabled = false
        chipsScroll.addView(chipsRow)
        chipsScroll.visibility = View.GONE
        box.addView(chipsScroll, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = dp(10) })
        zoomRow = LinearLayout(this)
        zoomRow.orientation = LinearLayout.HORIZONTAL
        zoomRow.background = round(0xA8121212.toInt(), 100)
        zoomRow.setPadding(dp(3), dp(3), dp(3), dp(3))
        box.addView(zoomRow, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(12) })
        holder.addView(box, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER).apply { leftMargin = dp(6); rightMargin = dp(6) })
        col.addView(holder, LinearLayout.LayoutParams(-1, 0, 1f))

        overlay.onTouchStart = {
            main.removeCallbacks(lockRun)
            touched = true
            if (active != null) {
                active = null
                renderChips()
            }
            updateHint()
        }
        overlay.onRelease = {
            updateHint()
            main.postDelayed(lockRun, 950)
        }
        overlay.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            vfWidth = max(1f, v.width.toFloat())
            overlay.bounds.set(imageRect())
        }

        whyText = TextView(this)
        whyText.setTextColor(0xFFECECE8.toInt())
        whyText.textSize = 13.5f
        whyText.gravity = Gravity.CENTER
        hintText = TextView(this)
        hintText.setTextColor(colY)
        hintText.textSize = 13f
        hintText.typeface = Typeface.DEFAULT_BOLD
        hintText.gravity = Gravity.CENTER
        val cap = LinearLayout(this)
        cap.orientation = LinearLayout.VERTICAL
        cap.gravity = Gravity.CENTER
        cap.setPadding(dp(20), dp(6), dp(20), dp(2))
        cap.addView(whyText)
        cap.addView(hintText)
        col.addView(cap, LinearLayout.LayoutParams(-1, dp(60)))

        val ctrl = FrameLayout(this)
        ctrl.setPadding(dp(28), 0, dp(28), dp(12))
        thumbBtn = ImageView(this)
        thumbBtn.scaleType = ImageView.ScaleType.CENTER_CROP
        thumbBtn.background = round(colPan2, 12, 0x47FFFFFF, 1.5f)
        thumbBtn.clipToOutline = true
        thumbBtn.setImageResource(R.drawable.ic_photo)
        thumbBtn.imageTintList = ColorStateList.valueOf(colInk)
        thumbBtn.scaleType = ImageView.ScaleType.CENTER
        thumbBtn.contentDescription = "Foto aus der Galerie wählen"
        thumbBtn.setOnClickListener { pick() }
        shutter = ShutterView(this)
        shutter.isClickable = true
        shutter.contentDescription = "Auslöser"
        shutter.setOnClickListener { shoot() }
        actBtn = ImageView(this)
        actBtn.scaleType = ImageView.ScaleType.CENTER
        actBtn.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF3A3100.toInt()) }
        actBtn.imageTintList = ColorStateList.valueOf(colY)
        actBtn.setOnClickListener { onAction() }
        ctrl.addView(thumbBtn, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.START or Gravity.CENTER_VERTICAL))
        ctrl.addView(shutter, FrameLayout.LayoutParams(dp(78), dp(78), Gravity.CENTER))
        ctrl.addView(actBtn, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.END or Gravity.CENTER_VERTICAL))
        col.addView(ctrl, LinearLayout.LayoutParams(-1, dp(112)))
        return col
    }

    // ------------------------------------------------------------------ camera

    private fun startCamera() {
        val fut = ProcessCameraProvider.getInstance(this)
        fut.addListener({
            try {
                provider = fut.get()
                previewView.post { bindCamera() }
            } catch (e: Exception) {
                toast("Kamera nicht verfügbar")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCamera() {
        val p = provider ?: return
        val rs43 = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()
        val preview = Preview.Builder().setResolutionSelector(rs43).build()
        preview.setSurfaceProvider(previewView.surfaceProvider)
        val cap = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setResolutionSelector(rs43)
            .build()
        val anaSel = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .build()
        val ana = ImageAnalysis.Builder()
            .setResolutionSelector(anaSel)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        ana.setAnalyzer(anaExec) { img -> analyze(img) }
        try {
            camera?.cameraInfo?.zoomState?.removeObservers(this)
            p.unbindAll()
            val vp = previewView.viewPort
            val cam = if (vp != null) {
                val group = UseCaseGroup.Builder().setViewPort(vp).addUseCase(preview).addUseCase(cap).addUseCase(ana).build()
                p.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, group)
            } else {
                p.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, cap, ana)
            }
            camera = cam
            imageCapture = cap
            lastZoom = 0f
            cam.cameraInfo.zoomState.observe(this) { zs -> onZoom(zs) }
            trackOn = still == null && edLayer.visibility != View.VISIBLE
        } catch (e: Exception) {
            toast("Kamera konnte nicht gestartet werden")
        }
    }

    private fun analyze(img: ImageProxy) {
        try {
            if (!trackOn || SystemClock.uptimeMillis() < trackPauseUntil) {
                tracker.reset()
                return
            }
            val pl = img.planes[0]
            val d = tracker.step(pl.buffer, pl.rowStride, pl.pixelStride, img.width, img.height) ?: return
            val rot = img.imageInfo.rotationDegrees
            val cr = img.cropRect
            val cw = max(1, if (rot % 180 == 0) cr.width() else cr.height())
            val k = vfWidth / cw
            val vx: Float
            val vy: Float
            when (rot) {
                90 -> { vx = -d[1]; vy = d[0] }
                180 -> { vx = -d[0]; vy = -d[1] }
                270 -> { vx = d[1]; vy = -d[0] }
                else -> { vx = d[0]; vy = d[1] }
            }
            val mx = vx * k
            val my = vy * k
            main.post { onMotion(mx, my) }
        } catch (e: Exception) {
            // ignore a bad frame
        } finally {
            img.close()
        }
    }

    private fun onMotion(dx: Float, dy: Float) {
        if (still != null) return
        motion.offset(dx, dy)
        val f = overlay.frame ?: return
        if (!overlay.dragging && overlay.state != St.NONE) {
            f.offset(dx, dy)
            overlay.invalidate()
        }
        if (overlay.state == St.LOCKED) {
            val cx = overlay.width / 2f
            val cy = overlay.height / 2f
            val dist = hypot(f.centerX() - cx, f.centerY() - cy)
            val now = SystemClock.uptimeMillis()
            if (dist < overlay.width * 0.06f) {
                if (centeredSince == 0L) centeredSince = now
                else if (now - centeredSince > 250) autoZoom()
            } else {
                centeredSince = 0L
            }
        }
    }

    private fun onZoom(zs: ZoomState) {
        val z = zs.zoomRatio
        if (lastZoom > 0f && abs(z - lastZoom) > 0.001f) {
            overlay.scaleFrame(z / lastZoom)
            trackPauseUntil = SystemClock.uptimeMillis() + 300
        }
        lastZoom = z
        updateZoomRow()
        if (overlay.state == St.ZOOMED) updateHint()
    }

    private fun animateZoom(from: Float, to: Float) {
        val cam = camera ?: return
        zoomAnim?.cancel()
        if (abs(from - to) < 0.01f || from <= 0f || to <= 0f) {
            cam.cameraControl.setZoomRatio(to)
            return
        }
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 450
        a.interpolator = DecelerateInterpolator()
        a.addUpdateListener { va ->
            val t = va.animatedValue as Float
            cam.cameraControl.setZoomRatio(exp(ln(from) + (ln(to) - ln(from)) * t))
        }
        a.start()
        zoomAnim = a
    }

    private fun autoZoom() {
        val f = overlay.frame ?: return
        val cam = camera ?: return
        val zs = cam.cameraInfo.zoomState.value ?: return
        val w = overlay.width.toFloat()
        val h = overlay.height.toFloat()
        val k = min(
            (w / 2f) / (abs(f.centerX() - w / 2f) + f.width() / 2f),
            (h / 2f) / (abs(f.centerY() - h / 2f) + f.height() / 2f)
        )
        val target = (zs.zoomRatio * k).coerceIn(zs.minZoomRatio, max(zs.minZoomRatio, zs.maxZoomRatio))
        preZoom = zs.zoomRatio
        centeredSince = 0L
        overlay.state = St.ZOOMED
        animateZoom(zs.zoomRatio, target)
        updateUi()
    }

    private fun updateZoomRow() {
        val zs = camera?.cameraInfo?.zoomState?.value
        if (still != null || zs == null) {
            zoomRow.visibility = View.GONE
            return
        }
        zoomRow.visibility = View.VISIBLE
        val z = zs.zoomRatio
        val vals = ArrayList<Float>()
        if (zs.minZoomRatio < 0.95f) vals.add(zs.minZoomRatio)
        for (v in floatArrayOf(1f, 2f, 5f)) if (v <= zs.maxZoomRatio + 0.01f) vals.add(v)
        var on = vals.indexOfFirst { abs(it - z) < 0.06f }
        if (on < 0) {
            vals.add(z)
            vals.sort()
            on = vals.indexOf(z)
        }
        val key = vals.joinToString { fmtZ(it) } + "#" + on
        if (zoomRow.tag == key) return
        zoomRow.tag = key
        zoomRow.removeAllViews()
        vals.forEachIndexed { i, v ->
            val t = TextView(this)
            t.text = fmtZ(v)
            t.textSize = 13f
            t.typeface = Typeface.DEFAULT_BOLD
            t.gravity = Gravity.CENTER
            t.setTextColor(if (i == on) colY else 0xFFDDDDDD.toInt())
            t.background = if (i == on) round(0x1AFFFFFF, 100) else null
            t.setPadding(dp(8), 0, dp(8), 0)
            t.minWidth = dp(42)
            t.setOnClickListener {
                val c = camera?.cameraInfo?.zoomState?.value
                if (c != null) animateZoom(c.zoomRatio, v)
            }
            zoomRow.addView(t, LinearLayout.LayoutParams(-2, dp(36)))
        }
    }

    private fun flash() {
        flashView.animate().cancel()
        flashView.alpha = 0.75f
        flashView.animate().alpha(0f).setDuration(320).start()
    }

    // ------------------------------------------------------------------ composition

    private fun imageRect(): RectF {
        val vw = overlay.width.toFloat()
        val vh = overlay.height.toFloat()
        val b = still ?: return RectF(0f, 0f, vw, vh)
        if (vw <= 0f || vh <= 0f) return RectF()
        val s = min(vw / b.width, vh / b.height)
        val w = b.width * s
        val h = b.height * s
        return RectF((vw - w) / 2f, (vh - h) / 2f, (vw + w) / 2f, (vh + h) / 2f)
    }

    private fun scan() {
        val src = still ?: previewView.bitmap
        if (src == null || overlay.width == 0) {
            toast("Kamera ist noch nicht bereit")
            return
        }
        main.removeCallbacks(lockRun)
        val b = imageRect()
        overlay.bounds.set(b)
        overlay.aspect = aspect()
        scanBounds.set(b)
        scanSnap.set(motion.x, motion.y)
        suggs = ArrayList(Composer.local(src, aspect()))
        touched = false
        overlay.state = St.FRAME
        applySugg(suggs[0])
        val gen = ++scanGen
        val prefs = getSharedPreferences("sucher", MODE_PRIVATE)
        val key = (prefs.getString("key", "") ?: "").trim()
        if (prefs.getBoolean("ai", false) && key.isNotEmpty()) {
            overlay.scanning = true
            val model = (prefs.getString("model", defaultModel) ?: defaultModel).trim().ifEmpty { defaultModel }
            val (aw, ah) = aspects[ai]
            val k = min(1f, 1024f / max(src.width, src.height))
            val small = Bitmap.createScaledBitmap(src, max(1, (src.width * k).roundToInt()), max(1, (src.height * k).roundToInt()), true)
            val copy = if (small === src) src.copy(Bitmap.Config.ARGB_8888, false) else small
            Thread {
                try {
                    val r = Composer.claude(copy, aw, ah, key, model)
                    main.post { onClaude(gen, r, null) }
                } catch (e: Exception) {
                    main.post { onClaude(gen, null, e) }
                }
            }.start()
        }
        updateUi()
    }

    private fun onClaude(gen: Int, r: List<Sugg>?, e: Exception?) {
        if (gen != scanGen) return
        overlay.scanning = false
        if (r != null && r.isNotEmpty()) {
            suggs = ArrayList(r + suggs.filter { !it.ai })
            if (overlay.state == St.FRAME && !touched) applySugg(r[0])
            toast(if (r.size == 1) "1 Motiv gefunden" else "${r.size} Motive gefunden")
        } else if (e is ClaudeException) {
            toast(
                when (e.code) {
                    401, 403 -> "API-Schlüssel ungültig – prüfe die Einstellungen"
                    429, 529 -> "Claude ist gerade ausgelastet"
                    0 -> "Claude hat keine lesbare Antwort geschickt"
                    else -> "Claude-Analyse fehlgeschlagen (${e.code})"
                }
            )
        } else if (e != null) {
            toast("Keine Verbindung zu Claude")
        } else {
            toast("Claude hat kein Motiv gefunden")
        }
        updateUi()
    }

    private fun applySugg(s: Sugg) {
        active = s
        val b = scanBounds
        var cx = b.left + s.cx * b.width()
        var cy = b.top + s.cy * b.height()
        if (still == null) {
            cx += motion.x - scanSnap.x
            cy += motion.y - scanSnap.y
        }
        val w = sqrt(max(0.0001f, s.area) * b.width() * b.height() * overlay.aspect)
        overlay.frame = overlay.fit(cx, cy, w)
        overlay.invalidate()
        renderChips()
        updateHint()
    }

    private fun lockFrame() {
        if (overlay.state != St.FRAME || overlay.frame == null) return
        overlay.state = St.LOCKED
        centeredSince = 0L
        updateUi()
    }

    private fun clearFrame() {
        main.removeCallbacks(lockRun)
        scanGen++
        overlay.scanning = false
        overlay.frame = null
        overlay.state = St.NONE
        suggs.clear()
        active = null
        updateUi()
    }

    private fun resetFrame() {
        if (overlay.state == St.ZOOMED) {
            val c = camera?.cameraInfo?.zoomState?.value
            if (c != null) animateZoom(c.zoomRatio, preZoom)
        }
        clearFrame()
    }

    private fun onAction() {
        when (overlay.state) {
            St.NONE -> scan()
            St.FRAME -> clearFrame()
            St.LOCKED, St.ZOOMED -> resetFrame()
        }
    }

    private fun cycleAspect() {
        ai = (ai + 1) % aspects.size
        val (a, b) = aspects[ai]
        aspBtn.text = "$a:$b"
        main.removeCallbacks(lockRun)
        overlay.setAspectKeepArea(a.toFloat() / b)
        if (overlay.state == St.LOCKED) main.postDelayed(lockRun, 10)
    }

    private fun renderChips() {
        chipsRow.removeAllViews()
        if (overlay.state != St.FRAME || suggs.isEmpty()) {
            chipsScroll.visibility = View.GONE
            return
        }
        chipsScroll.visibility = View.VISIBLE
        if (overlay.scanning) {
            val c = chip("✦ Claude scannt …", false)
            c.alpha = 0.7f
            chipsRow.addView(c)
        }
        for (s in suggs) {
            val c = chip((if (s.ai) "✦ " else "") + s.title, s === active)
            c.setOnClickListener {
                main.removeCallbacks(lockRun)
                touched = true
                applySugg(s)
            }
            chipsRow.addView(c)
        }
    }

    private fun chip(text: String, on: Boolean): TextView {
        val c = pill(text, if (on) colY else 0xBD121212.toInt(), if (on) 0xFF111111.toInt() else colInk)
        c.layoutParams = LinearLayout.LayoutParams(-2, dp(34)).apply { marginEnd = dp(6) }
        return c
    }

    private fun updateUi() {
        when (overlay.state) {
            St.NONE -> {
                actBtn.setImageResource(R.drawable.ic_spark)
                actBtn.contentDescription = "Szene scannen"
            }
            St.FRAME -> {
                actBtn.setImageResource(R.drawable.ic_close)
                actBtn.contentDescription = "Rahmen entfernen"
            }
            St.LOCKED, St.ZOOMED -> {
                actBtn.setImageResource(R.drawable.ic_reset)
                actBtn.contentDescription = "Zurücksetzen"
            }
        }
        renderChips()
        updateHint()
        updateZoomRow()
    }

    private fun updateHint() {
        val st = overlay.state
        whyText.text = if (st == St.NONE) "" else (active?.why ?: "")
        hintText.text = when (st) {
            St.NONE -> if (still != null) "Tippe auf ✦ für Vorschläge." else "Tippe auf ✦, um die Szene zu scannen."
            St.FRAME -> when {
                overlay.dragging -> "Beim Loslassen wird der Rahmen fixiert."
                overlay.scanning -> "Claude sucht die stärksten Motive …"
                else -> "Rahmen ziehen, Ecke greifen, mit zwei Fingern zoomen."
            }
            St.LOCKED -> if (still != null) "Fixiert – drück den Auslöser." else "Richte das + auf die Mitte des Rahmens."
            St.ZOOMED -> "Ausgerichtet · ${fmtZ(lastZoom)} – drück den Auslöser."
        }
    }

    // ------------------------------------------------------------------ photos

    private fun pick() {
        picker.launch(PickVisualMediaRequest.Builder().setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly).build())
    }

    private fun loadStill(uri: Uri) {
        workExec.execute {
            try {
                val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { dec, info, _ ->
                    dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val k = min(1.0, sqrt(16e6 / (w.toDouble() * h)))
                    if (k < 1.0) dec.setTargetSize(max(1, (w * k).toInt()), max(1, (h * k).toInt()))
                }
                main.post { showStill(bmp) }
            } catch (e: Exception) {
                main.post { toast("Foto konnte nicht geöffnet werden") }
            }
        }
    }

    private fun showStill(b: Bitmap) {
        clearFrame()
        still = b
        trackOn = false
        stillView.setImageBitmap(b)
        stillView.visibility = View.VISIBLE
        previewView.visibility = View.INVISIBLE
        closeBtn.visibility = View.VISIBLE
        overlay.guide = false
        setThumb(b)
        overlay.post {
            overlay.bounds.set(imageRect())
            scan()
        }
        updateUi()
    }

    private fun backToLive() {
        clearFrame()
        still = null
        stillView.setImageDrawable(null)
        stillView.visibility = View.GONE
        previewView.visibility = View.VISIBLE
        closeBtn.visibility = View.GONE
        overlay.guide = true
        overlay.bounds.set(imageRect())
        trackOn = true
        updateUi()
    }

    private fun setThumb(b: Bitmap) {
        val k = 160f / max(b.width, b.height)
        val t = Bitmap.createScaledBitmap(b, max(1, (b.width * k).roundToInt()), max(1, (b.height * k).roundToInt()), true)
        thumbBtn.imageTintList = null
        thumbBtn.scaleType = ImageView.ScaleType.CENTER_CROP
        thumbBtn.setImageBitmap(t)
    }

    private fun viewToImage(f: RectF, area: RectF, iw: Int, ih: Int): Rect {
        val sx = iw / area.width()
        val sy = ih / area.height()
        val l = ((f.left - area.left) * sx).roundToInt().coerceIn(0, iw - 1)
        val t = ((f.top - area.top) * sy).roundToInt().coerceIn(0, ih - 1)
        val r = ((f.right - area.left) * sx).roundToInt().coerceIn(l + 1, iw)
        val b = ((f.bottom - area.top) * sy).roundToInt().coerceIn(t + 1, ih)
        return Rect(l, t, r, b)
    }

    private fun centerCrop(iw: Int, ih: Int): Rect {
        val a = aspect()
        var w = iw.toFloat()
        var h = w / a
        if (h > ih) {
            h = ih.toFloat()
            w = h * a
        }
        val l = ((iw - w) / 2f).roundToInt().coerceIn(0, iw - 1)
        val t = ((ih - h) / 2f).roundToInt().coerceIn(0, ih - 1)
        return Rect(l, t, min(iw, l + max(1, w.roundToInt())), min(ih, t + max(1, h.roundToInt())))
    }

    private fun toBitmap(image: ImageProxy): Bitmap {
        val buf = image.planes[0].buffer
        buf.rewind()
        val bytes = ByteArray(buf.remaining())
        buf.get(bytes)
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while ((bounds.outWidth / sample).toLong() * (bounds.outHeight / sample) > 26_000_000L) sample *= 2
        val opts = BitmapFactory.Options()
        opts.inSampleSize = sample
        var b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: throw IllegalStateException("decode")
        val cr = image.cropRect
        val r = Rect(cr.left / sample, cr.top / sample, cr.right / sample, cr.bottom / sample)
        if (r.intersect(0, 0, b.width, b.height) && r.width() > 0 && r.height() > 0 &&
            (r.width() < b.width || r.height() < b.height)
        ) {
            val c = Bitmap.createBitmap(b, r.left, r.top, r.width(), r.height())
            if (c !== b) {
                b.recycle()
                b = c
            }
        }
        val rot = image.imageInfo.rotationDegrees
        if (rot != 0) {
            val m = Matrix()
            m.postRotate(rot.toFloat())
            val c = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
            if (c !== b) {
                b.recycle()
                b = c
            }
        }
        return b
    }

    private fun shoot() {
        if (capturing || edLayer.visibility == View.VISIBLE) return
        main.removeCallbacks(lockRun)
        val f = overlay.frame?.let { RectF(it) }
        val st = still
        if (st != null) {
            flash()
            val crop = if (f != null) viewToImage(f, imageRect(), st.width, st.height) else centerCrop(st.width, st.height)
            openEditor(Bitmap.createBitmap(st, crop.left, crop.top, crop.width(), crop.height()))
            return
        }
        val cap = imageCapture
        if (cap == null) {
            toast("Kamera ist noch nicht bereit")
            return
        }
        capturing = true
        flash()
        val vw = overlay.width.toFloat()
        val vh = overlay.height.toFloat()
        cap.takePicture(workExec, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                var bmp: Bitmap? = null
                try {
                    bmp = toBitmap(image)
                } catch (e: Throwable) {
                    bmp = null
                } finally {
                    image.close()
                }
                val b = bmp
                if (b == null) {
                    main.post {
                        capturing = false
                        toast("Foto konnte nicht verarbeitet werden")
                    }
                    return
                }
                val crop = if (f != null) viewToImage(f, RectF(0f, 0f, vw, vh), b.width, b.height) else centerCrop(b.width, b.height)
                val out = if (crop.width() == b.width && crop.height() == b.height) b
                else Bitmap.createBitmap(b, crop.left, crop.top, crop.width(), crop.height())
                main.post {
                    capturing = false
                    openEditor(out)
                }
            }

            override fun onError(exception: ImageCaptureException) {
                main.post {
                    capturing = false
                    toast("Aufnahme fehlgeschlagen")
                }
            }
        })
    }

    // ------------------------------------------------------------------ settings

    private fun openSettings() {
        val prefs = getSharedPreferences("sucher", MODE_PRIVATE)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(22), dp(8), dp(22), 0)
        val sw = Switch(this)
        sw.text = "Bildanalyse mit Claude"
        sw.textSize = 16f
        sw.isChecked = prefs.getBoolean("ai", false)
        val key = EditText(this)
        key.hint = "Anthropic-API-Schlüssel (sk-ant-…)"
        key.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        key.setText(prefs.getString("key", ""))
        val model = EditText(this)
        model.hint = "Modell"
        model.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        model.setText(prefs.getString("model", defaultModel))
        val info = TextView(this)
        info.text = "Ohne Schlüssel findet Sucher Motive offline auf dem Handy. Mit Schlüssel schaut sich Claude jede Szene an – das wird über dein Anthropic-API-Konto abgerechnet (console.anthropic.com). Der Schlüssel bleibt nur auf diesem Gerät."
        info.textSize = 13f
        info.setPadding(0, dp(10), 0, 0)
        box.addView(sw)
        box.addView(key)
        box.addView(model)
        box.addView(info)
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Einstellungen")
            .setView(box)
            .setPositiveButton("Speichern") { _, _ ->
                prefs.edit()
                    .putBoolean("ai", sw.isChecked)
                    .putString("key", key.text.toString().trim())
                    .putString("model", model.text.toString().trim().ifEmpty { defaultModel })
                    .apply()
                if (sw.isChecked && key.text.isBlank()) toast("Ohne Schlüssel bleibt die Analyse offline")
            }
            .setNegativeButton("Abbrechen", null)
            .show()
    }

    // ------------------------------------------------------------------ editor layout

    private fun buildEditor(): LinearLayout {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setBackgroundColor(Color.BLACK)
        col.isClickable = true

        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(6), 0, dp(14), 0)
        val back = iconBtn(R.drawable.ic_back)
        back.contentDescription = "Zurück zum Sucher"
        back.setOnClickListener { closeEditor() }
        val title = TextView(this)
        title.text = "Bearbeiten"
        title.setTextColor(colInk)
        title.textSize = 17f
        title.typeface = Typeface.DEFAULT_BOLD
        title.gravity = Gravity.CENTER
        edInfo = TextView(this)
        edInfo.setTextColor(colMut)
        edInfo.textSize = 12f
        top.addView(back)
        top.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(edInfo)
        col.addView(top, LinearLayout.LayoutParams(-1, dp(56)))

        edImage = ImageView(this)
        edImage.scaleType = ImageView.ScaleType.FIT_CENTER
        edImage.setPadding(dp(18), dp(6), dp(18), dp(6))
        col.addView(edImage, LinearLayout.LayoutParams(-1, 0, 1f))

        val tabs = LinearLayout(this)
        tabs.orientation = LinearLayout.HORIZONTAL
        tabs.gravity = Gravity.CENTER
        tabs.setPadding(0, dp(10), 0, dp(4))
        listOf("Looks", "Anpassen", "Effekte", "Rahmen").forEachIndexed { i, s ->
            val t = TextView(this)
            t.text = s
            t.textSize = 14f
            t.typeface = Typeface.DEFAULT_BOLD
            t.gravity = Gravity.CENTER
            t.setPadding(dp(13), 0, dp(13), 0)
            t.setOnClickListener { showTab(i) }
            tabViews.add(t)
            tabs.addView(t, LinearLayout.LayoutParams(-2, dp(36)).apply { marginEnd = dp(2) })
        }
        col.addView(tabs)

        panel = FrameLayout(this)
        panel.addView(buildLooksPanel(), FrameLayout.LayoutParams(-1, -1))
        panel.addView(buildAdjPanel(), FrameLayout.LayoutParams(-1, -1))
        panel.addView(buildFxPanel(), FrameLayout.LayoutParams(-1, -1))
        panel.addView(buildFramesPanel(), FrameLayout.LayoutParams(-1, -1))
        col.addView(panel, LinearLayout.LayoutParams(-1, dp(176)))

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(10), dp(8), dp(14), dp(16))
        undoBtn = iconBtn(R.drawable.ic_undo)
        undoBtn.contentDescription = "Rückgängig"
        undoBtn.setOnClickListener { undo() }
        redoBtn = iconBtn(R.drawable.ic_redo)
        redoBtn.contentDescription = "Wiederholen"
        redoBtn.setOnClickListener { redo() }
        bar.addView(undoBtn)
        bar.addView(redoBtn)
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val share = pill("Teilen", colPan2)
        share.setOnClickListener { save(true) }
        bar.addView(share, LinearLayout.LayoutParams(-2, dp(44)).apply { marginEnd = dp(8) })
        saveBtn = pill("✓  Sichern", colY, 0xFF111111.toInt())
        saveBtn.setPadding(dp(20), 0, dp(20), 0)
        saveBtn.setOnClickListener { save(false) }
        bar.addView(saveBtn, LinearLayout.LayoutParams(-2, dp(44)))
        col.addView(bar)
        return col
    }

    private fun thumbItem(label: String, onClick: () -> Unit): Pair<LinearLayout, ImageView> {
        val item = LinearLayout(this)
        item.orientation = LinearLayout.VERTICAL
        item.gravity = Gravity.CENTER_HORIZONTAL
        item.setOnClickListener { onClick() }
        val iv = ImageView(this)
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        iv.clipToOutline = true
        iv.background = round(0xFF222222.toInt(), 9)
        val tv = TextView(this)
        tv.text = label
        tv.textSize = 11.5f
        tv.typeface = Typeface.DEFAULT_BOLD
        tv.gravity = Gravity.CENTER
        tv.setTextColor(colMut)
        item.addView(iv, LinearLayout.LayoutParams(dp(70), dp(88)))
        item.addView(tv, LinearLayout.LayoutParams(dp(80), -2).apply { topMargin = dp(6) })
        return item to iv
    }

    private fun buildLooksPanel(): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(dp(12), dp(8), dp(12), 0)
        for (l in LOOKS) {
            val (item, iv) = thumbItem(l.name) {
                es.look = l.id
                commit()
                refreshPanels()
                render()
            }
            lookItems[l.id] = iv
            row.addView(item, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(4) })
        }
        val sc = HorizontalScrollView(this)
        sc.isHorizontalScrollBarEnabled = false
        sc.addView(row)
        return sc
    }

    private fun buildFramesPanel(): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(dp(12), dp(8), dp(12), 0)
        for (f in FRAMES) {
            val (item, iv) = thumbItem(f.name) {
                es.frame = f.id
                commit()
                refreshPanels()
                render()
            }
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            iv.setPadding(dp(5), dp(5), dp(5), dp(5))
            frameItems[f.id] = iv
            row.addView(item, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(4) })
        }
        val sc = HorizontalScrollView(this)
        sc.isHorizontalScrollBarEnabled = false
        sc.addView(row)
        return sc
    }

    private fun sliderRow(name: String, lo: Int, onValue: (Int) -> Unit, bars: ArrayList<SeekBar>, vals: ArrayList<TextView>): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val lab = TextView(this)
        lab.text = name
        lab.setTextColor(colInk)
        lab.textSize = 14f
        val value = TextView(this)
        value.setTextColor(colMut)
        value.textSize = 13f
        value.gravity = Gravity.END
        val sb = SeekBar(this)
        sb.max = 100 - lo
        sb.progressTintList = ColorStateList.valueOf(colInk)
        sb.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        sb.progressBackgroundTintList = ColorStateList.valueOf(0xFF3A3A3C.toInt())
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val v = progress + lo
                onValue(v)
                value.text = fmtV(v)
                render()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) {}

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                commit()
            }
        })
        bars.add(sb)
        vals.add(value)
        row.addView(lab, LinearLayout.LayoutParams(dp(96), -2))
        row.addView(sb, LinearLayout.LayoutParams(0, dp(42), 1f))
        row.addView(value, LinearLayout.LayoutParams(dp(40), -2))
        return row
    }

    private fun buildAdjPanel(): View {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(18), dp(2), dp(18), dp(8))
        ADJ.forEachIndexed { i, pair ->
            val lo = if (pair.first == "fade") 0 else -100
            col.addView(sliderRow(pair.second, lo, { v -> es.adj[i] = v }, adjBars, adjVals))
        }
        val reset = pill("Alles zurücksetzen", colPan, colMut)
        reset.setOnClickListener {
            es.adj.fill(0)
            commit()
            refreshPanels()
            render()
        }
        col.addView(reset, LinearLayout.LayoutParams(-2, dp(36)).apply { topMargin = dp(6) })
        val sc = ScrollView(this)
        sc.addView(col)
        return sc
    }

    private fun buildFxPanel(): View {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(18), dp(2), dp(18), dp(8))
        FX.forEachIndexed { i, pair ->
            col.addView(sliderRow(pair.second, 0, { v -> es.fx[i] = v }, fxBars, fxVals))
        }
        dateSwitch = Switch(this)
        dateSwitch.text = "Datumsstempel"
        dateSwitch.setTextColor(colInk)
        dateSwitch.textSize = 14f
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        dateSwitch.thumbTintList = ColorStateList(states, intArrayOf(colY, 0xFFDDDDDD.toInt()))
        dateSwitch.trackTintList = ColorStateList(states, intArrayOf(0x99FFD60A.toInt(), 0xFF555555.toInt()))
        dateSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked != es.date) {
                es.date = checked
                commit()
                render()
            }
        }
        col.addView(dateSwitch, LinearLayout.LayoutParams(-1, dp(46)))
        val sc = ScrollView(this)
        sc.addView(col)
        return sc
    }

    // ------------------------------------------------------------------ editor logic

    private fun openEditor(b: Bitmap) {
        edFull = b
        edDate = System.currentTimeMillis()
        val k = min(1f, 1280f / max(b.width, b.height))
        edBase = if (k < 1f) Bitmap.createScaledBitmap(b, max(1, (b.width * k).roundToInt()), max(1, (b.height * k).roundToInt()), true) else b
        val kt = min(1f, 120f / max(b.width, b.height))
        edTiny = Bitmap.createScaledBitmap(b, max(1, (b.width * kt).roundToInt()), max(1, (b.height * kt).roundToInt()), true)
        edInfo.text = "${b.width}×${b.height}"
        hist.clear()
        hist.add(es.copy())
        hi = 0
        updUR()
        savedKey = null
        savedUri = null
        trackOn = false
        edImage.setImageBitmap(edBase)
        edLayer.visibility = View.VISIBLE
        setThumb(b)
        showTab(tab)
        render()
        buildLookThumbs()
    }

    private fun closeEditor() {
        edLayer.visibility = View.GONE
        renderGen++
        trackOn = still == null
    }

    private fun render() {
        val base = edBase ?: return
        val gen = ++renderGen
        val st = es.copy()
        val date = edDate
        workExec.execute {
            if (gen != renderGen) return@execute
            val out = try {
                Proc.render(base, params(st), frameById(st.frame), date, 1)
            } catch (e: Throwable) {
                null
            }
            if (out != null) main.post { if (gen == renderGen) edImage.setImageBitmap(out) }
        }
    }

    private fun buildLookThumbs() {
        val tiny = edTiny ?: return
        val st = es.copy()
        workExec.execute {
            for (l in LOOKS) {
                val bm = try {
                    Proc.render(tiny, params(st, l.id, true), FRAMES[0], 0L, 1)
                } catch (e: Throwable) {
                    null
                }
                if (bm != null) main.post { lookItems[l.id]?.setImageBitmap(bm) }
            }
        }
    }

    private fun buildFrameThumbs() {
        val tiny = edTiny ?: return
        val st = es.copy()
        workExec.execute {
            for (f in FRAMES) {
                val bm = try {
                    Proc.render(tiny, params(st), f, edDate, 1)
                } catch (e: Throwable) {
                    null
                }
                if (bm != null) main.post { frameItems[f.id]?.setImageBitmap(bm) }
            }
        }
    }

    private fun showTab(i: Int) {
        tab = i
        tabViews.forEachIndexed { j, t ->
            t.setTextColor(if (j == i) colInk else colMut)
            t.background = if (j == i) round(colPan2, 100) else null
        }
        for (j in 0 until panel.childCount) panel.getChildAt(j).visibility = if (j == i) View.VISIBLE else View.GONE
        if (i == 3) buildFrameThumbs()
        refreshPanels()
    }

    private fun refreshPanels() {
        for ((id, iv) in lookItems) {
            iv.background = if (id == es.look) round(0xFF222222.toInt(), 9, colY, 2) else round(0xFF222222.toInt(), 9)
            iv.setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        for ((id, iv) in frameItems) {
            iv.background = if (id == es.frame) round(0xFF151515.toInt(), 9, colY, 2) else round(0xFF151515.toInt(), 9)
        }
        for (i in ADJ.indices) {
            val lo = if (ADJ[i].first == "fade") 0 else -100
            adjBars[i].progress = es.adj[i] - lo
            adjVals[i].text = fmtV(es.adj[i])
        }
        for (i in FX.indices) {
            fxBars[i].progress = es.fx[i]
            fxVals[i].text = fmtV(es.fx[i])
        }
        if (dateSwitch.isChecked != es.date) dateSwitch.isChecked = es.date
    }

    private fun commit() {
        if (hi >= 0 && hist[hi].key() == es.key()) return
        while (hist.size > hi + 1) hist.removeAt(hist.size - 1)
        hist.add(es.copy())
        hi = hist.size - 1
        updUR()
    }

    private fun undo() {
        if (hi <= 0) return
        hi--
        es.assign(hist[hi])
        afterHistory()
    }

    private fun redo() {
        if (hi >= hist.size - 1) return
        hi++
        es.assign(hist[hi])
        afterHistory()
    }

    private fun afterHistory() {
        refreshPanels()
        render()
        updUR()
        if (tab == 3) buildFrameThumbs()
    }

    private fun updUR() {
        undoBtn.alpha = if (hi > 0) 1f else 0.3f
        redoBtn.alpha = if (hi < hist.size - 1) 1f else 0.3f
    }

    private fun save(share: Boolean) {
        val full = edFull ?: return
        val cached = savedUri
        if (share && cached != null && savedKey == es.key()) {
            shareUri(cached)
            return
        }
        saveBtn.isEnabled = false
        toast(if (share) "Wird vorbereitet …" else "Wird gesichert …")
        val st = es.copy()
        val date = edDate
        workExec.execute {
            try {
                val k = min(1.0, min(4096.0 / max(full.width, full.height), sqrt(12e6 / (full.width.toDouble() * full.height))))
                val src = if (k < 1.0) {
                    Bitmap.createScaledBitmap(full, max(1, (full.width * k).toInt()), max(1, (full.height * k).toInt()), true)
                } else {
                    full
                }
                val out = Proc.render(src, params(st), frameById(st.frame), date, max(1, max(src.width, src.height) / 1280))
                if (src !== full) src.recycle()
                val uri = writeToGallery(out)
                out.recycle()
                main.post {
                    saveBtn.isEnabled = true
                    savedUri = uri
                    savedKey = st.key()
                    if (share) shareUri(uri) else toast("In der Galerie gesichert (Bilder/Sucher)")
                }
            } catch (e: Throwable) {
                main.post {
                    saveBtn.isEnabled = true
                    toast("Sichern fehlgeschlagen")
                }
            }
        }
    }

    private fun writeToGallery(b: Bitmap): Uri {
        val name = "Sucher_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date()) + ".jpg"
        val values = ContentValues()
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name)
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Sucher")
        values.put(MediaStore.Images.Media.IS_PENDING, 1)
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("insert")
        val os = contentResolver.openOutputStream(uri) ?: throw IllegalStateException("stream")
        os.use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        contentResolver.update(uri, values, null, null)
        return uri
    }

    private fun shareUri(u: Uri) {
        val i = Intent(Intent.ACTION_SEND)
        i.type = "image/jpeg"
        i.putExtra(Intent.EXTRA_STREAM, u)
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, "Foto teilen"))
    }

    // ------------------------------------------------------------------ back

    private fun onBack() {
        when {
            edLayer.visibility == View.VISIBLE -> closeEditor()
            overlay.state != St.NONE -> onAction()
            still != null -> backToLive()
            else -> finish()
        }
    }
}
