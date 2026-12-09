package com.yogeshpaliyal.halo.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.core.content.res.ResourcesCompat
import org.xmlpull.v1.XmlPullParser
import java.util.concurrent.ConcurrentHashMap

data class IconPackInfo(
    val packageName: String,
    val label: String
)

class IconPackManager(private val context: Context) {

    private val pm: PackageManager = context.packageManager
    private var loadedPackage: String? = null
    private var packResources: Resources? = null
    private val componentMap = ConcurrentHashMap<String, String>()
    private val drawableCache = ConcurrentHashMap<String, Drawable>()

    private val iconBacks = mutableListOf<Bitmap>()
    private var iconMask: Bitmap? = null
    private var iconUpon: Bitmap? = null
    private var iconScale: Float = 1.0f

    fun getInstalledIconPacks(): List<IconPackInfo> {
        val intent = Intent("org.adw.launcher.THEMES")
        val resolveInfos = pm.queryIntentActivities(intent, PackageManager.GET_META_DATA)
        return resolveInfos.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = info.loadLabel(pm)?.toString() ?: pkg
            IconPackInfo(pkg, label)
        }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
    }

    @Synchronized
    fun loadIconPack(iconPackPackage: String?) {
        if (iconPackPackage.isNullOrBlank()) {
            loadedPackage = null
            packResources = null
            componentMap.clear()
            drawableCache.clear()
            iconBacks.clear()
            iconMask = null
            iconUpon = null
            iconScale = 1.0f
            return
        }
        if (iconPackPackage == loadedPackage && packResources != null) return

        componentMap.clear()
        drawableCache.clear()
        iconBacks.clear()
        iconMask = null
        iconUpon = null
        iconScale = 1.0f

        try {
            val res = pm.getResourcesForApplication(iconPackPackage)
            packResources = res
            loadedPackage = iconPackPackage

            val xmlId = res.getIdentifier("appfilter", "xml", iconPackPackage)
            if (xmlId == 0) return

            val parser = res.getXml(xmlId)
            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "item" -> {
                            val comp = parser.getAttributeValue(null, "component")
                            val drawable = parser.getAttributeValue(null, "drawable")
                            if (!comp.isNullOrBlank() && !drawable.isNullOrBlank()) {
                                componentMap[comp] = drawable
                            }
                        }
                        "iconback" -> {
                            for (i in 0 until parser.attributeCount) {
                                val name = parser.getAttributeValue(i)
                                loadBitmapByName(res, iconPackPackage, name)?.let { iconBacks.add(it) }
                            }
                        }
                        "iconmask" -> {
                            val name = parser.getAttributeValue(null, "img1")
                            iconMask = loadBitmapByName(res, iconPackPackage, name)
                        }
                        "iconupon" -> {
                            val name = parser.getAttributeValue(null, "img1")
                            iconUpon = loadBitmapByName(res, iconPackPackage, name)
                        }
                        "scale" -> {
                            parser.getAttributeValue(null, "factor")?.toFloatOrNull()?.let {
                                iconScale = it
                            }
                        }
                    }
                }
                eventType = parser.next()
            }
            parser.close()
        } catch (_: Exception) {
            loadedPackage = null
            packResources = null
        }
    }

    fun getIconForApp(targetPackage: String, fallback: Drawable): Drawable {
        val pkg = loadedPackage ?: return fallback
        val res = packResources ?: return fallback

        drawableCache[targetPackage]?.let { return it }

        val launchIntent = pm.getLaunchIntentForPackage(targetPackage)
        val componentKey = launchIntent?.component?.let {
            "ComponentInfo{${it.packageName}/${it.className}}"
        }

        val drawableName = componentKey?.let { componentMap[it] }
            ?: componentMap.entries.firstOrNull { it.key.startsWith("ComponentInfo{$targetPackage/") }?.value

        val resolved = if (drawableName != null) {
            loadDrawableByName(res, pkg, drawableName)
        } else {
            null
        }

        val finalDrawable = resolved ?: applyIconMaskFallback(res, fallback, targetPackage)
        drawableCache[targetPackage] = finalDrawable
        return finalDrawable
    }

    private fun loadDrawableByName(res: Resources, pkg: String, name: String): Drawable? {
        val id = res.getIdentifier(name, "drawable", pkg)
        if (id == 0) return null
        return try {
            ResourcesCompat.getDrawable(res, id, null)
        } catch (_: Exception) {
            null
        }
    }

    private fun loadBitmapByName(res: Resources, pkg: String, name: String?): Bitmap? {
        if (name.isNullOrBlank()) return null
        val d = loadDrawableByName(res, pkg, name) ?: return null
        return drawableToBitmap(d, 192)
    }

    private fun applyIconMaskFallback(res: Resources, fallback: Drawable, seedKey: String): Drawable {
        if (iconBacks.isEmpty() && iconMask == null && iconUpon == null) return fallback
        val size = 192
        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        if (iconBacks.isNotEmpty()) {
            val back = iconBacks[Math.abs(seedKey.hashCode()) % iconBacks.size]
            canvas.drawBitmap(Bitmap.createScaledBitmap(back, size, size, true), 0f, 0f, paint)
        }

        val scaledSize = (size * iconScale).toInt().coerceIn(48, size)
        val offset = (size - scaledSize) / 2f
        val appBmp = drawableToBitmap(fallback, scaledSize)
        canvas.drawBitmap(appBmp, offset, offset, paint)

        iconMask?.let { mask ->
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            canvas.drawBitmap(Bitmap.createScaledBitmap(mask, size, size, true), 0f, 0f, paint)
            paint.xfermode = null
        }

        iconUpon?.let { upon ->
            canvas.drawBitmap(Bitmap.createScaledBitmap(upon, size, size, true), 0f, 0f, paint)
        }

        return BitmapDrawable(res, result)
    }

    private fun drawableToBitmap(drawable: Drawable, size: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return Bitmap.createScaledBitmap(drawable.bitmap, size, size, true)
        }
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bmp
    }
}
