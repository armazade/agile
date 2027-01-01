package dev.offlinemaps

import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryLookTest {
    private val looks = Category.entries.map { it.look }

    @Test fun `every category has its own label, icon and colour`() {
        for (part in listOf(looks.map { it.label }, looks.map { it.icon }, looks.map { it.color })) {
            assertEquals(Category.entries.size, part.toSet().size)
        }
    }

    // 3 to 1 is what WCAG asks for icons.
    @Test fun `the white icons can be seen on every colour`() {
        for (category in Category.entries) assertTrue("$category", 1.05 / (luminance(category.look.color) + 0.05) >= 3)
    }

    private fun luminance(color: Int): Double {
        fun part(shift: Int): Double {
            val c = (color shr shift and 0xff) / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * part(16) + 0.7152 * part(8) + 0.0722 * part(0)
    }
}
