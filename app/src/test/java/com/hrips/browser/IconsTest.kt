package com.hrips.browser

import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Набор значков держится одних правил: сетка, толщина, круглые концы, поля по краям. */
class IconsTest {
    private val all: List<ImageVector> = HripsIcons::class.java.methods
        .filter { it.returnType == ImageVector::class.java && it.parameterCount == 0 }
        .sortedBy { it.name }
        .map { it.invoke(HripsIcons) as ImageVector }

    private fun paths(v: ImageVector) = v.root.filterIsInstance<VectorPath>()

    @Test fun setIsCompleteAndNamed() {
        assertTrue("значков ${all.size}", all.size >= 80)
        assertEquals(all.size, all.map { it.name }.toSet().size)
        all.forEach { assertTrue(it.name, paths(it).isNotEmpty() && paths(it).all { p -> p.pathData.size > 1 }) }
    }

    @Test fun oneGridAndOneWeight() = all.forEach { v ->
        assertEquals(v.name, 24f, v.viewportWidth, 0f)
        assertEquals(v.name, 24f, v.viewportHeight, 0f)
        paths(v).filter { it.stroke != null }.forEach { p ->
            assertEquals(v.name, ICON_STROKE, p.strokeLineWidth, 0f)
            assertEquals(v.name, StrokeCap.Round, p.strokeLineCap)
            assertEquals(v.name, StrokeJoin.Round, p.strokeLineJoin)
        }
    }

    @Test fun nothingTouchesTheEdge() = all.forEach { v ->
        paths(v).flatMap { ends(it.pathData) }.forEach { (x, y) ->
            assertTrue("${v.name}: $x $y", x in 2.5f..21.5f && y in 2.5f..21.5f)
        }
    }

    @Test fun variantKeepsTheDrawing() {
        val v = HripsIcons.ChevronBack.variant(2.2f)
        assertEquals(2.2f, paths(v).single().strokeLineWidth, 0f)
        assertEquals(paths(HripsIcons.ChevronBack).single().pathData, paths(v).single().pathData)
        assertTrue(v === HripsIcons.ChevronBack.variant(2.2f))
    }

    /** Число вкладок не касается рамки: внутри квадрата между линиями 14,2 из 24. */
    @Test fun tabsNumberFitsTheSquare() {
        assertEquals(listOf("0", "7", "42", "99", "99+"), listOf(0, 7, 42, 99, 100).map(::tabsLabel))
        listOf("8", "88", "99+").forEach { label ->
            val width = label.length * 0.6f * tabsLabelScale(label) * 24f
            assertTrue("$label: $width", width <= 12.6f)
        }
    }

    private fun ends(nodes: List<PathNode>): List<Pair<Float, Float>> {
        var x = 0f; var y = 0f; var sx = 0f; var sy = 0f
        val out = ArrayList<Pair<Float, Float>>()
        for (n in nodes) {
            when (n) {
                is PathNode.MoveTo -> { x = n.x; y = n.y; sx = x; sy = y }
                is PathNode.RelativeMoveTo -> { x += n.dx; y += n.dy; sx = x; sy = y }
                is PathNode.LineTo -> { x = n.x; y = n.y }
                is PathNode.RelativeLineTo -> { x += n.dx; y += n.dy }
                is PathNode.HorizontalTo -> x = n.x
                is PathNode.RelativeHorizontalTo -> x += n.dx
                is PathNode.VerticalTo -> y = n.y
                is PathNode.RelativeVerticalTo -> y += n.dy
                is PathNode.CurveTo -> { x = n.x3; y = n.y3 }
                is PathNode.RelativeCurveTo -> { x += n.dx3; y += n.dy3 }
                is PathNode.ReflectiveCurveTo -> { x = n.x2; y = n.y2 }
                is PathNode.RelativeReflectiveCurveTo -> { x += n.dx2; y += n.dy2 }
                is PathNode.QuadTo -> { x = n.x2; y = n.y2 }
                is PathNode.RelativeQuadTo -> { x += n.dx2; y += n.dy2 }
                is PathNode.ArcTo -> { x = n.arcStartX; y = n.arcStartY }
                is PathNode.RelativeArcTo -> { x += n.arcStartDx; y += n.arcStartDy }
                PathNode.Close -> { x = sx; y = sy }
                else -> error("узел $n")
            }
            out += x to y
        }
        return out
    }
}
