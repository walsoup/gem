package com.walsoup.gemwallet.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import com.walsoup.gemwallet.R
import com.walsoup.gemwallet.data.Category
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/** Every cut a category can have. Shape plus symbol is what identifies one; colour only groups. */
val Cuts: Map<String, RoundedPolygon> by lazy {
    linkedMapOf(
        "circle" to MaterialShapes.Circle,
        "cookie4" to MaterialShapes.Cookie4Sided,
        "cookie6" to MaterialShapes.Cookie6Sided,
        "cookie7" to MaterialShapes.Cookie7Sided,
        "cookie9" to MaterialShapes.Cookie9Sided,
        "cookie12" to MaterialShapes.Cookie12Sided,
        "clover4" to MaterialShapes.Clover4Leaf,
        "clover8" to MaterialShapes.Clover8Leaf,
        "flower" to MaterialShapes.Flower,
        "sunny" to MaterialShapes.Sunny,
        "gem" to MaterialShapes.Gem,
        "pentagon" to MaterialShapes.Pentagon,
        "arch" to MaterialShapes.Arch,
        "slanted" to MaterialShapes.Slanted,
        "pill" to MaterialShapes.Pill,
        "square" to MaterialShapes.Square,
        "bun" to MaterialShapes.Bun,
        "ghostish" to MaterialShapes.Ghostish,
        "puffy" to MaterialShapes.Puffy,
        "softburst" to MaterialShapes.SoftBurst,
    )
}

fun cutOf(category: Category): RoundedPolygon =
    Cuts[category.shape] ?: Cuts.values.elementAt(category.id.hashCode().mod(Cuts.size))

private val fits = java.util.concurrent.ConcurrentHashMap<RoundedPolygon, Float>()
private val spreads = java.util.concurrent.ConcurrentHashMap<RoundedPolygon, Float>()

/** How much to shrink a cut so its corners stay inside a circle of the same size. */
fun RoundedPolygon.fitInCircle(): Float = fits.getOrPut(this) { .5f / reach() }

/** How much wider the circle around a cut is than a circle with the same area. 1 for a round one. */
fun RoundedPolygon.spread(): Float = spreads.getOrPut(this) { measureSpread() }

private fun RoundedPolygon.measureSpread(): Float {
    val points = outline()
    var doubled = 0f
    points.forEachIndexed { i, (x, y) -> points[(i + 1) % points.size].let { (nx, ny) -> doubled += x * ny - nx * y } }
    return (reach() / sqrt(abs(doubled) / 2 / PI.toFloat())).coerceAtLeast(1f)
}

private fun RoundedPolygon.reach(): Float = outline().maxOf { (x, y) -> hypot(x - .5f, y - .5f) }.coerceAtLeast(.5f)

private fun RoundedPolygon.outline(): List<Pair<Float, Float>> = cubics.flatMap { c ->
    listOf(0f, .25f, .5f, .75f).map { t ->
        val u = 1 - t
        val x = u * u * u * c.anchor0X + 3 * u * u * t * c.control0X + 3 * u * t * t * c.control1X + t * t * t * c.anchor1X
        val y = u * u * u * c.anchor0Y + 3 * u * u * t * c.control0Y + 3 * u * t * t * c.control1Y + t * t * t * c.anchor1Y
        x to y
    }
}

@Immutable
data class StoneColors(val container: Color, val content: Color)

const val TONES = 4

/** Pink cuts for money out, green for money in. */
@Composable
fun stoneColors(tone: Int, income: Boolean): StoneColors {
    val c = MaterialTheme.colorScheme
    return if (income) when (tone.mod(TONES)) {
        0 -> StoneColors(c.tertiary, c.onTertiary)
        1 -> StoneColors(c.tertiaryContainer, c.onTertiaryContainer)
        2 -> StoneColors(c.onTertiaryContainer, c.tertiaryContainer)
        else -> StoneColors(c.surfaceContainerHighest, c.tertiary)
    } else when (tone.mod(TONES)) {
        0 -> StoneColors(c.primary, c.onPrimary)
        1 -> StoneColors(c.primaryContainer, c.onPrimaryContainer)
        2 -> StoneColors(c.onPrimaryContainer, c.primaryContainer)
        else -> StoneColors(c.surfaceContainerHighest, c.primary)
    }
}

@Composable
fun Stone(
    category: Category,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = cutOf(category).cutShape(),
) {
    val colors = stoneColors(category.tone, category.isIncome)
    Box(modifier.size(size).clip(shape).background(colors.container), contentAlignment = Alignment.Center) {
        Glyph(category.icon, size * .46f, colors.content)
    }
}

/** A bundled symbol, or the plain emoji a category had before symbols existed. */
@Composable
fun Glyph(icon: String, size: Dp, tint: Color, modifier: Modifier = Modifier) {
    val symbol = symbolFor(icon)
    if (symbol != null) {
        Icon(painterResource(symbol), null, modifier.size(size), tint)
    } else {
        Text(icon, modifier, fontSize = with(LocalDensity.current) { (size * .8f).toSp() }, color = tint)
    }
}

@DrawableRes
fun symbolFor(icon: String): Int? = Symbols[icon.removePrefix("sym:")] ?: if (icon.startsWith("sym:")) R.drawable.ic_category else null

val Symbols: Map<String, Int> = linkedMapOf(
    "restaurant" to R.drawable.ic_restaurant,
    "local_cafe" to R.drawable.ic_local_cafe,
    "bakery_dining" to R.drawable.ic_bakery_dining,
    "icecream" to R.drawable.ic_icecream,
    "shopping_cart" to R.drawable.ic_shopping_cart,
    "shopping_bag" to R.drawable.ic_shopping_bag,
    "checkroom" to R.drawable.ic_checkroom,
    "storefront" to R.drawable.ic_storefront,
    "directions_bus" to R.drawable.ic_directions_bus,
    "directions_car" to R.drawable.ic_directions_car,
    "local_gas_station" to R.drawable.ic_local_gas_station,
    "flight" to R.drawable.ic_flight,
    "hotel" to R.drawable.ic_hotel,
    "cottage" to R.drawable.ic_cottage,
    "receipt_long" to R.drawable.ic_receipt_long,
    "bolt" to R.drawable.ic_bolt,
    "water_drop" to R.drawable.ic_water_drop,
    "wifi" to R.drawable.ic_wifi,
    "smartphone" to R.drawable.ic_smartphone,
    "subscriptions" to R.drawable.ic_subscriptions,
    "sports_esports" to R.drawable.ic_sports_esports,
    "sports_soccer" to R.drawable.ic_sports_soccer,
    "movie" to R.drawable.ic_movie,
    "music_note" to R.drawable.ic_music_note,
    "menu_book" to R.drawable.ic_menu_book,
    "celebration" to R.drawable.ic_celebration,
    "fitness_center" to R.drawable.ic_fitness_center,
    "medication" to R.drawable.ic_medication,
    "favorite" to R.drawable.ic_favorite,
    "content_cut" to R.drawable.ic_content_cut,
    "pets" to R.drawable.ic_pets,
    "child_care" to R.drawable.ic_child_care,
    "potted_plant" to R.drawable.ic_potted_plant,
    "school" to R.drawable.ic_school,
    "brush" to R.drawable.ic_brush,
    "handyman" to R.drawable.ic_handyman,
    "local_laundry_service" to R.drawable.ic_local_laundry_service,
    "mosque" to R.drawable.ic_mosque,
    "volunteer_activism" to R.drawable.ic_volunteer_activism,
    "smoking_rooms" to R.drawable.ic_smoking_rooms,
    "work" to R.drawable.ic_work,
    "rocket_launch" to R.drawable.ic_rocket_launch,
    "trending_up" to R.drawable.ic_trending_up,
    "savings" to R.drawable.ic_savings,
    "local_atm" to R.drawable.ic_local_atm,
    "payments" to R.drawable.ic_payments,
    "redeem" to R.drawable.ic_redeem,
    "tune" to R.drawable.ic_tune,
    "category" to R.drawable.ic_category,
    "more_horiz" to R.drawable.ic_more_horiz,
)

/** The Gem mark: a G cut like a slice of tourmaline, holding a stone. */
@Composable
fun Mark(size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size)) {
        Icon(painterResource(R.drawable.mark_ring), null, Modifier.size(size), MaterialTheme.colorScheme.tertiary)
        Icon(painterResource(R.drawable.mark_stone), null, Modifier.size(size), MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun Sym(@DrawableRes id: Int, description: String?, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = androidx.compose.material3.LocalContentColor.current) =
    Icon(painterResource(id), description, modifier.size(size), tint)
