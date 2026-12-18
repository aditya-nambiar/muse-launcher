package dev.muse.home

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.widget.Button

// Only draw temperatures from a fresh Muse delivery. Samsung Weather owns the full forecast.
internal fun HomePanel.weatherShortcut(weather: Temperature? = null) = object : View(host) {
    private val degrees = weather?.let { "${it.degrees}°" }
    private val number = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        textAlign = Paint.Align.CENTER
        textSize = dp(15).toFloat()
        typeface = font
    }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.7f
    }
    private val cloud = Path().apply {
        moveTo(7f,21f)
        cubicTo(1f,21f,1f,12.5f,6.5f,12.5f)
        cubicTo(8f,6f,17.3f,7f,17.8f,13f)
        cubicTo(23.6f,13f,23.5f,21f,18f,21f)
        close()
    }
    init {
        contentDescription = if (weather == null) "Open weather forecast"
            else "${weather.degrees} degrees Fahrenheit, open weather forecast"
        setOnClickListener { openWeather() }
    }
    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name
    override fun onDraw(canvas: Canvas) {
        canvas.save()
        if (degrees != null) canvas.drawText(degrees,width/2f,height/2f+dp(19),number)
        canvas.translate(width / 2f, height / 2f - if (degrees == null) 0f else dp(9).toFloat())
        val scale = dp(23) / 24f
        canvas.scale(scale,scale)
        canvas.translate(-12f,-12f)
        stroke.color = accent
        canvas.drawArc(12f,5f,20f,13f,212f,152f,false,stroke)
        canvas.drawLine(16f,1f,16f,2f,stroke)
        canvas.drawLine(10.4f,3.4f,11.2f,4.2f,stroke)
        canvas.drawLine(20.8f,4.2f,21.6f,3.4f,stroke)
        canvas.drawLine(22.5f,9f,23.5f,9f,stroke)
        stroke.color = ink
        canvas.drawPath(cloud,stroke)
        canvas.restore()
    }
}

private fun HomePanel.openWeather() {
    // Samsung exposes forecast details even when its app drawer icon is disabled.
    val samsung = Intent("com.samsung.android.weather.intent.action.DETAIL")
        .setPackage("com.sec.android.daemonapp")
    val standard = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN,Intent.CATEGORY_APP_WEATHER)
    for (intent in listOf(samsung,standard)) {
        try {
            host.startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            continue
        } catch (_: SecurityException) {
            continue
        }
    }
    notice("No weather app available")
}
