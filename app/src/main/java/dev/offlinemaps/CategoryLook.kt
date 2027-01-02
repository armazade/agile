package dev.offlinemaps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt

/** How a category looks everywhere: on the map, in the search and in lists. [color] is an Android colour. */
data class CategoryLook(@param:StringRes val label: Int, @param:DrawableRes val icon: Int, val color: Int)

/** Every icon is white, and every colour dark enough for it. */
val Category.look get() = when (this) {
    Category.COFFEE -> CategoryLook(R.string.category_coffee, R.drawable.category_coffee, 0xff7b4b2a.toInt())
    Category.RESTAURANT -> CategoryLook(R.string.category_restaurant, R.drawable.category_restaurant, 0xffd9480f.toInt())
    Category.FAST_FOOD -> CategoryLook(R.string.category_fast_food, R.drawable.category_fast_food, 0xffb91c1c.toInt())
    Category.BAR -> CategoryLook(R.string.category_bar, R.drawable.category_bar, 0xffbe185d.toInt())
    Category.SUPERMARKET -> CategoryLook(R.string.category_supermarket, R.drawable.category_supermarket, 0xff7c3aed.toInt())
    Category.BAKERY -> CategoryLook(R.string.category_bakery, R.drawable.category_bakery, 0xffa16207.toInt())
    Category.PHARMACY -> CategoryLook(R.string.category_pharmacy, R.drawable.category_pharmacy, 0xff00806f.toInt())
    Category.DOCTOR -> CategoryLook(R.string.category_doctor, R.drawable.category_doctor, 0xff0369a1.toInt())
    Category.CASH -> CategoryLook(R.string.category_cash, R.drawable.category_cash, 0xff4d7c0f.toInt())
    Category.TOILET -> CategoryLook(R.string.category_toilet, R.drawable.category_toilet, 0xff475569.toInt())
    Category.DRINKING_WATER -> CategoryLook(R.string.category_drinking_water, R.drawable.category_drinking_water, 0xff0886a5.toInt())
    Category.HOTEL -> CategoryLook(R.string.category_hotel, R.drawable.category_hotel, 0xff3730a3.toInt())
    Category.PARK -> CategoryLook(R.string.category_park, R.drawable.category_park, 0xff15803d.toInt())
    Category.CULTURE -> CategoryLook(R.string.category_culture, R.drawable.category_culture, 0xffa21caf.toInt())
    Category.BIKE -> CategoryLook(R.string.category_bike, R.drawable.category_bike, 0xff1f2937.toInt())
}

/** For example "Cafés" or "Cafés in Kreuzberg". */
@Composable
fun CategoryOffer.label(): String {
    val category = stringResource(category.look.label)
    return area?.let { stringResource(R.string.category_in, category, it) } ?: category
}

/** The icon of [category] on a disc in its colour, or a grey pin for a place that has none. */
@Composable
fun CategoryBadge(category: Category?, size: Dp, modifier: Modifier = Modifier) {
    val look = category?.look
    val color = look?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline
    Box(modifier.size(size).background(color, CircleShape), contentAlignment = Alignment.Center) {
        Icon(painterResource(look?.icon ?: R.drawable.ic_place), null, Modifier.size(size * ICON_SHARE), tint = Color.White)
    }
}

/** The same badge for the map, with a white edge. [size] is in dp. */
fun Category.marker(context: Context, size: Float) = marker(context, look.icon, look.color, android.graphics.Color.WHITE, size)

/** The icon on a disc in [color] with a white edge. */
fun marker(context: Context, @DrawableRes icon: Int, color: Int, iconColor: Int, size: Float): Bitmap {
    val metrics = context.resources.displayMetrics
    val px = (size * metrics.density).roundToInt()
    val bitmap = Bitmap.createBitmap(metrics, px, px, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val middle = px / 2f
    val edge = size / 18 * metrics.density
    paint.color = android.graphics.Color.WHITE
    canvas.drawCircle(middle, middle, middle, paint)
    paint.color = color
    canvas.drawCircle(middle, middle, middle - edge, paint)
    val inset = ((px - (px - 2 * edge) * ICON_SHARE) / 2).roundToInt()
    checkNotNull(context.getDrawable(icon)).mutate().apply {
        setTint(iconColor)
        setBounds(inset, inset, px - inset, px - inset)
    }.draw(canvas)
    return bitmap
}

const val ICON_SHARE = 0.62f
