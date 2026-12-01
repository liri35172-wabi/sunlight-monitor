package org.wabi.sunlight.wear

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
import org.wabi.sunlight.shared.SunlightStore

/** A black, centered, glanceable tile backed only by locally cached state. */
class SunlightTileService : TileService() {
    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val state = SunlightStore.read(this)
        val minutes = state.sunlightSeconds / 60
        val fraction = (minutes.toFloat() / state.goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
        val arc = LayoutElementBuilders.Arc.Builder()
            .setAnchorAngle(DimensionBuilders.degrees(-90f))
            .setAnchorType(LayoutElementBuilders.ARC_ANCHOR_CENTER)
            .addContent(LayoutElementBuilders.ArcLine.Builder()
                .setLength(DimensionBuilders.degrees(360f))
                .setThickness(DimensionBuilders.dp(5f))
                .setColor(ColorBuilders.argb(0xFF353535.toInt())).build())
            .apply {
                if (fraction > 0f) addContent(LayoutElementBuilders.ArcLine.Builder()
                    .setLength(DimensionBuilders.degrees(360f * fraction))
                    .setThickness(DimensionBuilders.dp(5f))
                    .setColor(ColorBuilders.argb(0xFF63D6A0.toInt())).build())
            }
            .build()
        val ring = LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.dp(88f)).setHeight(DimensionBuilders.dp(88f))
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .addContent(arc)
            .addContent(LayoutElementBuilders.Text.Builder().setText("${(fraction * 100).toInt()}%").build())
            .build()
        val background = ModifiersBuilders.Background.Builder()
            .setColor(ColorBuilders.argb(Color.BLACK)).build()
        val content = LayoutElementBuilders.Column.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.expand())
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
