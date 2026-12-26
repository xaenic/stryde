package com.dailyactive.wear.tile

import android.content.Context
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.degrees
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.DimensionBuilders.wrap
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.LayoutElementBuilders.Arc
import androidx.wear.protolayout.LayoutElementBuilders.ArcLine
import androidx.wear.protolayout.LayoutElementBuilders.Box
import androidx.wear.protolayout.LayoutElementBuilders.Column
import androidx.wear.protolayout.LayoutElementBuilders.FontStyle
import androidx.wear.protolayout.LayoutElementBuilders.Image
import androidx.wear.protolayout.LayoutElementBuilders.Row
import androidx.wear.protolayout.LayoutElementBuilders.Spacer
import androidx.wear.protolayout.LayoutElementBuilders.Text
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.dailyactive.wear.MainActivity
import com.dailyactive.wear.R
import com.dailyactive.wear.StrydeWearApp
import com.dailyactive.wear.data.WatchHome
import com.google.common.util.concurrent.ListenableFuture

/**
 * The Stryde tile: today's minutes as a ring around the edge, the streak with its flame, and Start,
 * which opens the activity list. It reads the watch's copy of the phone summary, so it works offline.
 */
class StrydeTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val home = (application as StrydeWearApp).store.home()
        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            // A new day resets the ring even when the phone sends nothing.
            .setFreshnessIntervalMillis(30 * 60_000L)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout(this, home)))
            .build()
        return done(tile)
    }

    @Deprecated("Kept for Wear OS hosts older than tiles 1.2")
    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        done(
            ResourceBuilders.Resources.Builder()
                .setVersion(RESOURCES_VERSION)
                .addIdToImageMapping(
                    FLAME,
                    ResourceBuilders.ImageResource.Builder()
                        .setAndroidResourceByResId(ResourceBuilders.AndroidImageResourceByResId.Builder().setResourceId(R.drawable.ic_flame).build())
                        .build(),
                )
                .build(),
        )

    companion object {
        private const val RESOURCES_VERSION = "1"
        private const val FLAME = "flame"

        private const val VOLT = 0xFFC4F24A.toInt()
        private const val VOLT_INK = 0xFF14200A.toInt()
        private const val SUNRISE = 0xFFFF8A3D.toInt()
        private const val EMBER = 0xFFFF5A36.toInt()
        private const val TEXT = 0xFFF4F6EC.toInt()
        private const val TEXT2 = 0xFFB8C0B6.toInt()
        private const val MUTED = 0xFF7D877F.toInt()
        private const val TRACK = 0xFF1B231F.toInt()

        private fun <T> done(value: T): ListenableFuture<T> = CallbackToFutureAdapter.getFuture { it.set(value); "stryde-tile" }

        fun layout(context: Context, home: WatchHome): LayoutElementBuilders.LayoutElement {
            val flameTint = when {
                home.streak > 0 && !home.atRisk -> SUNRISE
                home.streak > 0 -> EMBER
                else -> MUTED
            }
            val center = Column.Builder()
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                .addContent(
                    Row.Builder()
                        .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                        .addContent(
                            Image.Builder().setResourceId(FLAME).setWidth(dp(24f)).setHeight(dp(24f))
                                .setColorFilter(LayoutElementBuilders.ColorFilter.Builder().setTint(argb(flameTint)).build())
                                .build(),
                        )
                        .addContent(text(home.streak.toString(), 34f, TEXT, bold = true))
                        .build(),
                )
                .addContent(
                    text(
                        context.getString(if (home.streak == 1) R.string.day_streak_one else R.string.day_streak),
                        11f, TEXT2, bold = true,
                    ),
                )
                .addContent(Spacer.Builder().setHeight(dp(4f)).build())
                .addContent(
                    text(context.getString(R.string.today_minutes, home.todayMinutes, home.goalMinutes), 14f, if (home.reached) VOLT else TEXT, bold = true),
                )
                .addContent(Spacer.Builder().setHeight(dp(10f)).build())
                .addContent(startButton(context))
                .build()

            return Box.Builder()
                .setWidth(expand())
                .setHeight(expand())
                .setModifiers(ModifiersBuilders.Modifiers.Builder().setClickable(launch(context, "open", start = false)).build())
                .addContent(ring(360f, TRACK))
                .addContent(ring(360f * home.fraction, VOLT))
                .addContent(center)
                .build()
        }

        private fun ring(length: Float, color: Int) = Arc.Builder()
            .setAnchorAngle(degrees(0f))
            .setAnchorType(LayoutElementBuilders.ARC_ANCHOR_START)
            .addContent(ArcLine.Builder().setLength(degrees(length.coerceAtLeast(0f))).setThickness(dp(6f)).setColor(argb(color)).build())
            .build()

        private fun startButton(context: Context) = Box.Builder()
            .setWidth(wrap())
            .setHeight(dp(36f))
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setClickable(launch(context, "start", start = true))
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(argb(VOLT))
                            .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(18f)).build())
                            .build(),
                    )
                    .setPadding(ModifiersBuilders.Padding.Builder().setStart(dp(22f)).setEnd(dp(22f)).build())
                    .setSemantics(ModifiersBuilders.Semantics.Builder().setContentDescription(context.getString(R.string.start_activity)).build())
                    .build(),
            )
            .addContent(text(context.getString(R.string.start), 14f, VOLT_INK, bold = true))
            .build()

        private fun text(value: String, size: Float, color: Int, bold: Boolean) = Text.Builder()
            .setText(value)
            .setMaxLines(1)
            .setFontStyle(
                FontStyle.Builder()
                    .setSize(sp(size))
                    .setColor(argb(color))
                    .setWeight(if (bold) LayoutElementBuilders.FONT_WEIGHT_BOLD else LayoutElementBuilders.FONT_WEIGHT_NORMAL)
                    .build(),
            )
            .build()

        private fun launch(context: Context, id: String, start: Boolean) = ModifiersBuilders.Clickable.Builder()
            .setId(id)
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            .setPackageName(context.packageName)
                            .setClassName(MainActivity::class.java.name)
                            .addKeyToExtraMapping(MainActivity.EXTRA_START, ActionBuilders.AndroidBooleanExtra.Builder().setValue(start).build())
                            .build(),
                    )
                    .build(),
            )
            .build()
    }
}
