package com.walsoup.gemwallet.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.walsoup.gemwallet.data.Category
import com.walsoup.gemwallet.domain.Circle
import com.walsoup.gemwallet.domain.Money
import com.walsoup.gemwallet.domain.Packing
import com.walsoup.gemwallet.ui.components.Glyph
import com.walsoup.gemwallet.ui.components.HIDDEN
import com.walsoup.gemwallet.ui.components.cutOf
import com.walsoup.gemwallet.ui.components.cutShape
import com.walsoup.gemwallet.ui.components.fitInCircle
import com.walsoup.gemwallet.ui.components.money
import com.walsoup.gemwallet.ui.components.spread
import com.walsoup.gemwallet.ui.components.stoneColors
import com.walsoup.gemwallet.ui.theme.LocalMoney
import com.walsoup.gemwallet.ui.theme.tabular
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private data class PackKey(val weights: List<Float>, val width: Float, val height: Float, val gap: Float, val spread: List<Float>)

private val layouts = LinkedHashMap<PackKey, List<Circle>>()

/** Scrolling Home away and back shouldn't pack the same stones again. */
private fun packed(weights: List<Float>, width: Float, height: Float, gap: Float, spread: List<Float>): List<Circle> {
    val key = PackKey(weights, width, height, gap, spread)
    layouts[key]?.let { return it }
    if (layouts.size >= 4) layouts.remove(layouts.keys.first())
    return Packing.pack(weights, width, height, gap, spread).also { layouts[key] = it }
}

/** The month's spending as a handful of stones, bigger where more went. Tap one to filter by it. */
@Composable
fun StoneCluster(spending: List<Pair<Category, Long>>, selectedId: String?, onSelect: (String?) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val circles = remember(spending, w, h) {
            packed(spending.map { it.second.toFloat() }, w, h, with(density) { 5.dp.toPx() }, spending.map { cutOf(it.first).spread() })
        }
        spending.forEachIndexed { i, (category, cents) ->
            val circle = circles.getOrNull(i) ?: return@forEachIndexed
            key(category.id) {
                StoneTile(category, cents, circle.x, circle.y, circle.r, i, selectedId, onSelect)
            }
        }
    }
}

@Composable
private fun StoneTile(
    category: Category, cents: Long, x: Float, y: Float, r: Float, order: Int,
    selectedId: String?, onSelect: (String?) -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    val cx by animateFloatAsState(x, motion.defaultSpatialSpec(), label = "x")
    val cy by animateFloatAsState(y, motion.defaultSpatialSpec(), label = "y")
    val radius by animateFloatAsState(r, motion.defaultSpatialSpec(), label = "r")
    val isSelected = selectedId == category.id
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val arrive = remember { Animatable(0f) }
    val spatial = motion.slowSpatialSpec<Float>()
    LaunchedEffect(Unit) { delay(order * 35L); arrive.animateTo(1f, spatial) }
    val scale by animateFloatAsState(if (pressed) .92f else 1f, motion.fastSpatialSpec(), label = "press")
    val turn by animateFloatAsState(if (isSelected) 30f else 0f, motion.slowSpatialSpec(), label = "turn")
    val dim by animateFloatAsState(if (selectedId == null || isSelected) 1f else .35f, motion.defaultEffectsSpec(), label = "dim")

    val colors = stoneColors(category.tone, category.isIncome)
    val cut = cutOf(category)
    val shape = cut.cutShape()
    val fit = remember(cut) { cut.fitInCircle() }
    val description = "${category.name}, ${money(cents)}"
    val short = if (LocalMoney.current.hidden) HIDDEN else Money.short(cents)
    val size = with(LocalDensity.current) { (r * 2).toDp() }

    Box(
        Modifier
            .offset { IntOffset((cx - r).roundToInt(), (cy - r).roundToInt()) }
            .size(size)
            .graphicsLayer {
                val grow = if (r > 0f) radius / r else 1f
                scaleX = arrive.value * scale * grow
                scaleY = arrive.value * scale * grow
                alpha = dim
            }
            .clearAndSetSemantics {
                contentDescription = description
                selected = isSelected
                role = Role.Button
                onClick("Show these entries") { onSelect(if (isSelected) null else category.id); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.matchParentSize().graphicsLayer { rotationZ = turn; scaleX = fit; scaleY = fit }.clip(shape).background(colors.container)
                .selectable(isSelected, source, ripple(color = colors.content)) { onSelect(if (isSelected) null else category.id) }
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            val type = MaterialTheme.typography
            Glyph(category.icon, if (size > 108.dp) 30.dp else if (size > 54.dp) 24.dp else size * .42f, colors.content)
            if (size > 108.dp) Text(
                category.name, Modifier.size(width = size * .74f, height = 20.dp), color = colors.content,
                style = type.labelLargeEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            if (size > 54.dp) Text(
                short, color = colors.content, maxLines = 1,
                style = (if (size > 108.dp) type.headlineSmallEmphasized else type.labelLargeEmphasized).tabular,
            )
        }
    }
}
