package dev.muse.home

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.widget.ImageView
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Draw the static orbital lines once per panel, at the current screen density.
internal fun HomePanel.dashboardArt(): Bitmap {
    val size = dp(72)
    val bitmap = Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(size/72f,size/72f)
    canvas.translate(36f,36f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = RadialGradient(0f,0f,36f,0x624f37d8,0x00221567,Shader.TileMode.CLAMP)
    canvas.drawCircle(0f,0f,36f,paint)
    paint.shader = null
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = .68f
    canvas.rotate(-28f)
    for (i in 0..29) {
        val t = i / 29.0
        val path = Path()
        for (j in 0..120) {
            val a = j * PI / 60
            val radius = 20 + 4.5 * sin(2*a + t*PI*1.8) + 2.5 * sin(3*a - PI*t)
            val x = (radius*cos(a)).toFloat()
            val y = (radius*sin(a)).toFloat()
            if (j == 0) path.moveTo(x,y) else path.lineTo(x,y)
        }
        paint.color = Color.argb(140,145 + i*3,126 + i*4,255)
        canvas.drawPath(path,paint)
    }
    return bitmap
}

internal fun HomePanel.dashboardCard(target: String) = row().apply {
    background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
        intArrayOf(0xff282443.toInt(),0xff1c1b30.toInt(),0xff191a29.toInt())).apply {
        cornerRadius = dp(26).toFloat()
        setStroke(dp(1),0x444e477e)
    }
    setPadding(dp(8),dp(9),dp(20),dp(9))
    put(ImageView(host).apply { setImageBitmap(orbitArt) },72,72)
    gap(6)
    val title = column()
    title.put(caption("Muse").apply { setTextColor(accent) })
    title.put(text("Open dashboard",19,ink,550),top=4)
    flex(title)
    addView(glyph("ChevronRight",19,accent))
    setOnClickListener { openDashboard(target) }
    setOnLongClickListener { briefingSetup(); true }
}

internal fun HomePanel.openDashboard(target: String) {
    val app = apps.firstOrNull { it.personal && it.info.componentName.packageName == MUSE_PACKAGE }
    if (app == null || pinnedSpaces().none { it.id == target }) {
        notice("Choose a dashboard shortcut in Home widget")
        briefingSetup()
    } else open(app,target)
}

internal fun HomePanel.openAllSpaces() {
    // Muse owns the library. Keep this intent inside the personal Muse app.
    val library = Intent(Intent.ACTION_VIEW,Uri.parse("https://muse.ai/library")).setPackage(MUSE_PACKAGE)
    if (apps.none { it.personal && it.info.componentName.packageName == MUSE_PACKAGE }) {
        spacesEditor()
        return
    }
    try {
        host.startActivity(library)
    } catch (_: RuntimeException) {
        notice("Open Library in Muse to see all Spaces")
        openMuse()
    }
}
