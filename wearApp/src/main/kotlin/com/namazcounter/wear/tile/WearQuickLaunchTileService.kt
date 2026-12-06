package com.namazcounter.wear.tile

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.DimensionBuilders.wrap
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import com.namazcounter.domain.Prayers
import com.namazcounter.platform.AppPreferences
import com.namazcounter.wear.WearMainActivity
import com.namazcounter.wear.session.WearSettingsStore
import com.namazcounter.wear.ui.WearLocalization

/**
 * Lightweight Wear OS Quick-Launch Tile opening W1 Prayer Picker in 1 tap.
 *
 * Uses [CallbackToFutureAdapter] (`androidx.concurrent:concurrent-futures`) instead of heavy Guava
 * to keep `:wearApp` release APK lean and 100% standalone offline.
 */
class WearQuickLaunchTileService : TileService() {

    override fun onTileRequest(
        requestParams: RequestBuilders.TileRequest,
    ): ListenableFuture<TileBuilders.Tile> = CallbackToFutureAdapter.getFuture { completer ->
        AppPreferences.init(applicationContext)
        val settings = WearSettingsStore.load()
        val strings = WearLocalization.forLanguage(settings.language)
        val lastPrayer = when {
            settings.lastPrayerId == "witr" ->
                Prayers.all.first { it.id == "witr" }.copy(rakats = settings.witrRakats)
            settings.lastPrayerId == "taraweeh" ->
                Prayers.all.first { it.id == "taraweeh" }.copy(rakats = settings.taraweehSetSize)
            settings.lastPrayerId.startsWith("custom_") ->
                Prayers.custom(settings.customRakats)
            else -> Prayers.all.firstOrNull { it.id == settings.lastPrayerId }
                ?: Prayers.all.first()
        }
        val lastPrayerLabel = strings.prayerName(lastPrayer.id, lastPrayer.name)

        val launchW1Action = ActionBuilders.LaunchAction.Builder()
            .setAndroidActivity(
                ActionBuilders.AndroidActivity.Builder()
                    .setPackageName(packageName)
                    .setClassName(WearMainActivity::class.java.name)
                    .build(),
            )
            .build()

        val tapClickable = ModifiersBuilders.Clickable.Builder()
            .setId("open_w1_picker")
            .setOnClick(launchW1Action)
            .build()

        val rootLayout = LayoutElementBuilders.Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(argb(OLED_BLACK))
                            .build(),
                    )
                    .setClickable(tapClickable)
                    .setSemantics(
                        ModifiersBuilders.Semantics.Builder()
                            .setContentDescription("${strings.appTitle} — ${strings.quickStart}")
                            .build(),
                    )
                    .build(),
            )
            .addContent(
                LayoutElementBuilders.Column.Builder()
                    .setWidth(wrap())
                    .setHeight(wrap())
                    .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                    .addContent(
                        LayoutElementBuilders.Text.Builder()
                            .setText(strings.appTitle)
                            .setFontStyle(
                                LayoutElementBuilders.FontStyle.Builder()
                                    .setSize(sp(14f))
                                    .setColor(argb(CYAN_PRIMARY))
                                    .setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD)
                                    .build(),
                            )
                            .build(),
                    )
                    .addContent(
                        LayoutElementBuilders.Spacer.Builder()
                            .setHeight(dp(8f))
                            .build(),
                    )
                    .addContent(
                        LayoutElementBuilders.Box.Builder()
                            .setWidth(dp(138f))
                            .setHeight(dp(50f))
                            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                            .setModifiers(
                                ModifiersBuilders.Modifiers.Builder()
                                    .setBackground(
                                        ModifiersBuilders.Background.Builder()
                                            .setColor(argb(CYAN_PRIMARY))
                                            .setCorner(
                                                ModifiersBuilders.Corner.Builder()
                                                    .setRadius(dp(25f))
                                                    .build(),
                                            )
                                            .build(),
                                    )
                                    .setClickable(tapClickable)
                                    .build(),
                            )
                            .addContent(
                                LayoutElementBuilders.Text.Builder()
                                    .setText(strings.quickStart)
                                    .setFontStyle(
                                        LayoutElementBuilders.FontStyle.Builder()
                                            .setSize(sp(15f))
                                            .setColor(argb(OLED_BLACK))
                                            .setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD)
                                            .build(),
                                    )
                                    .build(),
                            )
                            .build(),
                    )
                    .addContent(
                        LayoutElementBuilders.Spacer.Builder()
                            .setHeight(dp(6f))
                            .build(),
                    )
                    .addContent(
                        LayoutElementBuilders.Text.Builder()
                            .setText("$lastPrayerLabel • ${lastPrayer.rakats}")
                            .setFontStyle(
                                LayoutElementBuilders.FontStyle.Builder()
                                    .setSize(sp(12f))
                                    .setColor(argb(TEXT_SECONDARY))
                                    .build(),
                            )
                            .build(),
                    )
                    .build(),
            )
            .build()

        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setTileTimeline(
                TimelineBuilders.Timeline.Builder()
                    .addTimelineEntry(
                        TimelineBuilders.TimelineEntry.Builder()
                            .setLayout(
                                LayoutElementBuilders.Layout.Builder()
                                    .setRoot(rootLayout)
                                    .build(),
                            )
                            .build(),
                    )
                    .build(),
            )
            .build()

        completer.set(tile)
        "wear_quick_launch_tile"
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> = CallbackToFutureAdapter.getFuture { completer ->
        val resources = ResourceBuilders.Resources.Builder()
            .setVersion(RESOURCES_VERSION)
            .build()
        completer.set(resources)
        "wear_quick_launch_tile_resources"
    }

    companion object {
        private const val RESOURCES_VERSION = "1"
        private const val OLED_BLACK: Int = 0xFF000000.toInt()
        private const val CYAN_PRIMARY: Int = 0xFF38BDF8.toInt()
        private const val TEXT_SECONDARY: Int = 0xFF94A3B8.toInt()

        fun requestTileUpdate(context: android.content.Context) {
            try {
                getUpdater(context.applicationContext).requestUpdate(WearQuickLaunchTileService::class.java)
            } catch (_: Throwable) {
                // Safe no-op if Wear Tiles service is unavailable
            }
        }
    }
}
