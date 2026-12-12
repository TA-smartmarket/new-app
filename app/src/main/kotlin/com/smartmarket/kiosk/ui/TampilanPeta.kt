// PENJELASAN FILE: Menggambar denah, rak, jalur, rute, dan penanda posisi pada layar peta menggunakan kanvas Android.
package com.smartmarket.kiosk.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.smartmarket.kiosk.R
import com.smartmarket.kiosk.data.model_data.MapGraph
import com.smartmarket.kiosk.data.model_data.Node
import com.smartmarket.kiosk.data.model_data.Route
import com.smartmarket.kiosk.data.model_data.Shelf

/** Menggambar denah demo 9 × 6 meter, titik, rute, dan penanda troli pada kanvas. */
class TampilanPeta @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private var graph: MapGraph? = null
    private var route: Route? = null
    private var routeNodes: List<Node> = emptyList()
    private var liveMode = false
    private val defaultNodeColor = color(R.color.sm_green_dark)
    private val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(14f)
        color = color(R.color.sm_muted)
        textAlign = Paint.Align.CENTER
    }

    // Posisi troli simulasi (null berarti navigasi demo tidak aktif).
    private var simX: Float? = null
    private var simY: Float? = null

    // Posisi UWB nyata (null berarti tidak tersedia).
    private var realX: Float? = null
    private var realY: Float? = null

    // Ukuran ruangan dalam meter untuk mengubah posisi nyata menjadi koordinat logis.
    private var roomW = 0f
    private var roomH = 0f
    private var originX = 0f
    private var originY = 0f

    private val pathPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(4f)
        color = Color.rgb(241, 138, 37)
        strokeCap = Paint.Cap.ROUND
    }
    private val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = color(R.color.sm_green_dark)
    }
    private val shelfPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(176, 190, 197)
    }
    private val shelfStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = Color.rgb(96, 125, 139)
    }
    private val roomBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = color(R.color.sm_green_dark)
    }
    private val nodeLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(11f)
        color = Color.BLACK
        textAlign = Paint.Align.LEFT
    }
    private val trolleyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(21, 101, 192)
    }

    private val shelfRect = RectF()

    // Pengaturan perubahan koordinat dihitung sekali setiap penggambaran.
    private var scale = 1f
    private var offsetX = 0f
    private var offsetY = 0f

    init {
        setBackgroundColor(Color.rgb(245, 248, 246))
        // Android Studio perlu data denah agar desain peta terlihat di preview.
        if (isInEditMode) setGraph(com.smartmarket.kiosk.data.data_demo.DataPetaDemo.graph)
    }

    // Sesuaikan ukuran dan posisi denah setiap kali ukuran area peta berubah.
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateTransform()
    }

    // Memasang data denah dan titik untuk digambar di peta.
    fun setGraph(value: MapGraph) {
        if (graph == value) return
        graph = value
        routeNodes = route?.nodeIds?.mapNotNull { value.nodeById[it] }.orEmpty()
        invalidate()
    }

    // Memasang rute yang akan digambar pada peta.
    fun setRoute(value: Route?) {
        if (route == value) return
        route = value
        routeNodes = value?.nodeIds?.mapNotNull { graph?.nodeById?.get(it) }.orEmpty()
        invalidate()
    }

    /** Lokasi troli simulasi pada navigasi demo. */
    // Memperbarui posisi penanda troli simulasi pada peta.
    fun setSimPosition(x: Float, y: Float) {
        if (simX == x && simY == y) return
        simX = x
        simY = y
        invalidate()
    }

    fun clearSimPosition() {
        if (simX == null && simY == null) return
        simX = null
        simY = null
        invalidate()
    }

    /** Posisi UWB nyata dalam meter sesuai koordinat ruangan. */
    // Memperbarui posisi UWB nyata yang akan ditampilkan bila tersedia.
    fun setRealPosition(x: Float?, y: Float?) {
        if (realX == x && realY == y) return
        realX = x
        realY = y
        invalidate()
    }

    /** Gambar area UWB terpisah dari denah simulasi yang belum terkalibrasi. */
    fun setLiveMode(enabled: Boolean) {
        if (liveMode == enabled) return
        liveMode = enabled
        updateTransform()
        invalidate()
    }

    /** Dimensi dan origin area UWB dari server, semuanya dalam meter. */
    fun setLiveArea(widthM: Float, heightM: Float, xM: Float, yM: Float) {
        if (roomW == widthM && roomH == heightM && originX == xM && originY == yM) return
        roomW = widthM
        roomH = heightM
        originX = xM
        originY = yM
        updateTransform()
        invalidate()
    }

    // Menggambar isi peta pada kanvas saat Android meminta tampilan diperbarui.
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (liveMode) {
            drawLiveArea(canvas)
            return
        }
        val g = graph ?: run {
            drawPlaceholder(canvas)
            return
        }

        // Denah berbentuk 9 × 6 meter, dengan tiga rak seperti referensi.
        canvas.drawRect(offsetX, offsetY, mapX(900f), mapY(600f), roomBorderPaint)
        drawShelves(canvas, g)
        drawRoute(canvas, g)
        drawNodes(canvas, g)
        drawTrolley(canvas, g)
    }

    private fun updateTransform() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        // Pertahankan rasio denah contoh atau ukuran area UWB yang sebenarnya.
        val padPx = dp(24f)
        val contentW = (w - 2 * padPx).coerceAtLeast(1f)
        val contentH = (h - 2 * padPx).coerceAtLeast(1f)
        val logicalW = if (liveMode && roomW > 0f) roomW * 100f else 900f
        val logicalH = if (liveMode && roomH > 0f) roomH * 100f else 600f
        scale = minOf(contentW / logicalW, contentH / logicalH)
        offsetX = (w - logicalW * scale) / 2f
        offsetY = (h - logicalH * scale) / 2f
    }

    private fun mapX(x: Float): Float {
        if (scale <= 0f) updateTransform()
        return x * scale + offsetX
    }

    private fun mapY(y: Float): Float {
        if (scale <= 0f) updateTransform()
        // Denah demo memakai koordinat seperti layar (Y ke bawah), sehingga digambar langsung.
        return y * scale + offsetY
    }

    private fun drawPlaceholder(canvas: Canvas) {
        canvas.drawText(
            "Map unavailable",
            width / 2f,
            height / 2f,
            placeholderPaint,
        )
    }

    private fun drawShelves(canvas: Canvas, g: MapGraph) {
        shelfRect.setEmpty()
        for (s in g.shelves) {
            drawShelf(canvas, s)
        }
    }

    private fun drawShelf(canvas: Canvas, s: Shelf) {
        val left = mapX(s.left)
        val top = mapY(s.top)
        val right = mapX(s.right)
        val bottom = mapY(s.bottom)
        shelfRect.set(left, top, right, bottom)
        canvas.drawRect(shelfRect, shelfPaint)
        canvas.drawRect(shelfRect, shelfStrokePaint)
    }

    private fun drawRoute(canvas: Canvas, g: MapGraph) {
        val nodes = routeNodes
        if (nodes.size < 2) return
        for (i in 0 until nodes.lastIndex) {
            val a = nodes[i]
            val b = nodes[i + 1]
            canvas.drawLine(mapX(a.x), mapY(a.y), mapX(b.x), mapY(b.y), pathPaint)
        }
    }

    private fun drawNodes(canvas: Canvas, g: MapGraph) {
        for (n in g.nodes) {
            drawNode(canvas, n)
        }
    }

    private fun drawNode(canvas: Canvas, n: Node) {
        val x = mapX(n.x)
        val y = mapY(n.y)
        nodePaint.color = when {
            n.id == "4" -> Color.rgb(233, 30, 99)
            route?.nodeIds?.lastOrNull() == n.id -> Color.rgb(255, 152, 0)
            else -> defaultNodeColor
        }
        canvas.drawCircle(x, y, dp(5f), nodePaint)
        canvas.drawText(n.id, x + dp(5f), y - dp(5f), nodeLabelPaint)
    }

    private fun drawTrolley(canvas: Canvas, g: MapGraph) {
        // Denah contoh hanya menampilkan posisi simulasi.
        val markerX = simX
        val markerY = simY
        val ux = markerX ?: g.nodeById[g.startNodeId]?.x ?: return
        val uy = markerY ?: g.nodeById[g.startNodeId]?.y ?: return

        val px = mapX(ux)
        val py = mapY(uy)
        val radius = dp(9f)
        trolleyPaint.color = if (markerX != null && markerY != null) Color.rgb(21, 101, 192) else Color.GRAY
        canvas.drawCircle(px, py, radius, trolleyPaint)
    }

    private fun drawLiveArea(canvas: Canvas) {
        if (roomW <= 0f || roomH <= 0f || !roomW.isFinite() || !roomH.isFinite()) {
            canvas.drawText("Area UWB belum tersedia", width / 2f, height / 2f, placeholderPaint)
            return
        }
        canvas.drawRect(mapX(0f), mapY(0f), mapX(roomW * 100f), mapY(roomH * 100f), roomBorderPaint)
        val x = realX ?: return
        val y = realY ?: return
        val point = proyeksiUwb(x, y, roomW, roomH, originX, originY) ?: return
        trolleyPaint.color = Color.rgb(21, 101, 192)
        canvas.drawCircle(mapX(point.first * 100f), mapY(point.second * 100f), dp(9f), trolleyPaint)
    }

    private fun color(res: Int) = ContextCompat.getColor(context, res)

    private fun dp(value: Float): Float =
        value * resources.displayMetrics.density

    private fun sp(value: Float): Float =
        value * resources.displayMetrics.scaledDensity
}
