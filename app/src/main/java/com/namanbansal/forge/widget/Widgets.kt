package com.namanbansal.forge.widget

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import com.namanbansal.forge.MainActivity
import com.namanbansal.forge.R
import com.namanbansal.forge.core.RecentFilesStore
import com.namanbansal.forge.core.util.CurrencyRepository
import kotlinx.coroutines.runBlocking
import java.io.File

/** What a widget, tile or shortcut opens: MainActivity reads [MainActivity.EXTRA_LAUNCH]. */
fun launchIntent(context: Context, target: String): Intent = Intent(context, MainActivity::class.java)
    .setAction("com.namanbansal.forge.LAUNCH.$target") // distinct actions keep the PendingIntents apart
    .putExtra(MainActivity.EXTRA_LAUNCH, target)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

private fun pending(context: Context, target: String): PendingIntent =
    PendingIntent.getActivity(context, target.hashCode(), launchIntent(context, target), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

/** A small home-screen widget: an icon, a line or two, and one tap. */
abstract class ForgeWidget : AppWidgetProvider() {
    protected data class Face(val icon: Int, val title: String, val detail: String, val target: String)

    protected abstract fun face(context: Context): Face

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val f = face(context)
        val views = RemoteViews(context.packageName, R.layout.widget_forge).apply {
            setImageViewResource(R.id.widget_icon, f.icon)
            setTextViewText(R.id.widget_title, f.title)
            setTextViewText(R.id.widget_detail, f.detail)
            setOnClickPendingIntent(R.id.widget_root, pending(context, f.target))
        }
        manager.updateAppWidget(ids, views)
    }
}

class ScanWidget : ForgeWidget() {
    override fun face(context: Context) = Face(R.drawable.ic_shortcut_scan, "Scan QR", "", "D8")
}

class TorchWidget : ForgeWidget() {
    override fun face(context: Context) = Face(R.drawable.ic_tile_torch, "Torch", "", "D6")
}

class LevelWidget : ForgeWidget() {
    override fun face(context: Context) = Face(R.drawable.ic_shortcut_level, "Level", "", "D1")
}

class CurrencyWidget : ForgeWidget() {
    override fun face(context: Context): Face {
        val rates = CurrencyRepository.create(context).saved()
        val inr = rates?.convert(1.0, "USD", "INR")
        return Face(R.drawable.ic_shortcut_currency, if (inr == null) "Currency" else "$1 = ₹%.2f".format(inr), rates?.let { CurrencyRepository.asOf(it, System.currentTimeMillis()) }.orEmpty(), "U2")
    }
}

class RecentPdfWidget : ForgeWidget() {
    override fun face(context: Context): Face {
        val store = RecentFilesStore(File(context.filesDir, "recent_files.json"))
        runBlocking { store.load() } // a few kilobytes
        val pdf = store.entries.value.firstOrNull { it.mime == "application/pdf" }
        return Face(R.drawable.ic_shortcut_file, pdf?.name ?: "Recent PDF", if (pdf == null) "Open a file" else "Tap to read", if (pdf == null) RECENT_NONE else RECENT_PDF)
    }

    companion object {
        const val RECENT_PDF = "recent_pdf"
        private const val RECENT_NONE = "open_file"

        /** Redraw after the list of recent files changed. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, RecentPdfWidget::class.java))
            if (ids.isNotEmpty()) RecentPdfWidget().onUpdate(context, manager, ids)
        }
    }
}

/** A Quick Settings tile that opens one tool. */
abstract class OpenToolTile(private val target: String) : TileService() {
    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    override fun onClick() {
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(pending(this, target)) else startActivityAndCollapse(launchIntent(this, target))
    }
}

class ScanTileService : OpenToolTile("D8")

class MagnifierTileService : OpenToolTile("D7")
