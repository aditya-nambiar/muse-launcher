package dev.muse.home

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.text.format.DateFormat
import java.util.Date
import android.view.View
import android.widget.Button

// Only draw temperatures from a fresh Muse delivery. Samsung Weather owns the full forecast.
internal fun HomePanel.weatherShortcut(weather: Temperature? = null, iconSize: Int = 23) = object : View(host) {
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
        val scale = dp(iconSize) / 24f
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

// A single forecast target replaces the clock shortcut when the briefing slot is empty.
internal fun HomePanel.weatherCard(weather: Temperature) = row().apply {
    val time = DateFormat.getTimeFormat(host).format(Date(weather.expires - TEMPERATURE_LIFE))
    background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
        intArrayOf(0xff28243e.toInt(),0xff191a2b.toInt())).apply {
        cornerRadius = dp(24).toFloat()
        setStroke(dp(1),0xff403c56.toInt())
    }
    pad(16,14)
    put(weatherShortcut(iconSize=36).apply {
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    },42,48)
    gap(12)
    put(text("${weather.degrees}°F",30,ink,500),WRAP)
    gap(16)
    val detail = column()
    detail.put(text("Weather",16,ink,550))
    detail.put(text("Updated $time",13,muted),top=3)
    flex(detail)
    addView(glyph("ChevronRight",17,muted))
    contentDescription = "Weather, ${weather.degrees} degrees Fahrenheit, updated $time. Open forecast"
    setOnClickListener { openWeather() }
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
