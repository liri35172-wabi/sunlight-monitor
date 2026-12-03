package com.suntime.wear.wear

import android.graphics.Color
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.ColorBuilders
import androidx.wear.protolayout.ModifiersBuilders
import com.google.common.util.concurrent.ListenableFuture
import com.suntime.wear.shared.SunlightStore

/** A black, centered, glanceable tile backed only by locally cached state. */
class SunlightTileService : TileService() {
    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val state = SunlightStore.read(this)
        val minutes = state.effectiveDaylightSeconds / 60
        val fraction = (minutes.toFloat() / state.goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
        fun arc(color: Int, length: Float) = LayoutElementBuilders.Arc.Builder()
            .setAnchorAngle(DimensionBuilders.degrees(0f))
            .setAnchorType(LayoutElementBuilders.ARC_ANCHOR_START)
            .addContent(LayoutElementBuilders.ArcLine.Builder()
                .setLength(DimensionBuilders.degrees(length))
                .setThickness(DimensionBuilders.dp(5f))
                .setColor(ColorBuilders.argb(color)).build())
            .build()
        val backgroundArc = arc(0xFF2A2A2A.toInt(), 360f)
        val ringBuilder = LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.dp(88f)).setHeight(DimensionBuilders.dp(88f))
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .addContent(backgroundArc)
        if (fraction > 0f) {
            ringBuilder.addContent(arc(0xFF00A862.toInt(), 360f * fraction))
        }
        ringBuilder.addContent(LayoutElementBuilders.Text.Builder().setText("${(fraction * 100).toInt()}%").build())
        val ring = ringBuilder.build()
        val background = ModifiersBuilders.Background.Builder()
            .setColor(ColorBuilders.argb(Color.BLACK)).build()
        val content = LayoutElementBuilders.Column.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.wrap())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(ring)
            .addContent(LayoutElementBuilders.Text.Builder().setText("$minutes / ${state.goalMinutes} 分钟").build())
            .addContent(LayoutElementBuilders.Text.Builder().setText("${state.latestLux.toInt()} lx").build())
            .build()
        val root = LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(ModifiersBuilders.Modifiers.Builder().setBackground(background).build())
            .addContent(content)
            .build()
        val layout = LayoutElementBuilders.Layout.Builder().setRoot(root).build()
        val timeline = TimelineBuilders.Timeline.Builder().addTimelineEntry(
            TimelineBuilders.TimelineEntry.Builder().setLayout(layout).build()).build()
        val tile = TileBuilders.Tile.Builder().setResourcesVersion("1")
            .setTileTimeline(timeline).setFreshnessIntervalMillis(15 * 60 * 1000L).build()
        return androidx.concurrent.futures.CallbackToFutureAdapter.getFuture { completer -> completer.set(tile); "sunlight-tile" }
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> {
        val resources = ResourceBuilders.Resources.Builder().setVersion("1").build()
        return androidx.concurrent.futures.CallbackToFutureAdapter.getFuture { completer -> completer.set(resources); "sunlight-tile-resources" }
    }
}
