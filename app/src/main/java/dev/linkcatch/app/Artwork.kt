package dev.linkcatch.app

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal fun color(hex: String) = Color.parseColor("#" + hex)
internal val ink = color("171C34")
internal val muted = color("707A94")
internal val blue = color("4558ED")
internal val white = Color.WHITE

internal enum class Icon { SETTINGS, PASTE, DOWN, NEXT, CROSS, LINK, BACK, SHARE, HISTORY, CHECK, HELP }

internal class Art(context: Context, private val symbol: Any) : View(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private lateinit var c: Canvas
    private fun fill(tint: Int) {
        pen.style = Paint.Style.FILL
        pen.shader = null
        pen.color = tint
    }
    private fun stroke(tint: Int, w: Float) {
        fill(tint)
        pen.style = Paint.Style.STROKE
        pen.strokeWidth = w
    }
    private fun gradient(x: Float, y: Float, x2: Float, y2: Float, vararg stops: String) {
        fill(white)
        pen.shader = LinearGradient(x,y,x2,y2,stops.map(::color).toIntArray(),null, Shader.TileMode.CLAMP)
    }
    private fun path(block: Path.() -> Unit) = c.drawPath(Path().apply(block),pen)
    private fun box(left: Float, top: Float, right: Float, bottom: Float, radius: Float) =
        c.drawRoundRect(left,top,right,bottom,radius,radius,pen)
    private fun circle(x: Float,y: Float,r: Float) = c.drawCircle(x,y,r,pen)
    private fun line(x: Float,y: Float,u: Float,v: Float) = c.drawLine(x,y,u,v,pen)
    private fun fit(w: Int, h: Int) {
        val scale = minOf(width.toFloat() / w, height.toFloat() / h)
        c.translate((width-w*scale)/2,(height-h*scale)/2)
        c.scale(scale,scale)
    }

    override fun onDraw(canvas: Canvas) {
        c = canvas
        c.save()
        when (symbol) {
            "hero" -> { fit(142,104); hero() }
            "empty" -> { fit(104,66); emptyFolder() }
            is Site -> { fit(48,48); logo(symbol) }
            is Icon -> { fit(24,24); glyph(symbol) }
        }
        c.restore()
    }

    private fun sparkle(x: Float,y: Float,s: Float) = path {
        moveTo(x,y-s)
        quadTo(x+s*.15f,y-s*.15f,x+s,y)
        quadTo(x+s*.15f,y+s*.15f,x,y+s)
        quadTo(x-s*.15f,y+s*.15f,x-s,y)
        quadTo(x-s*.15f,y-s*.15f,x,y-s)
    }

    private fun hero() {
        fill(color("D4DEFF"))
        circle(75f,53f,43f)
        stroke(color("ABBFFA"),1.1f)
        pen.pathEffect = DashPathEffect(floatArrayOf(3f,4f),0f)
        path { moveTo(4f,76f); cubicTo(15f,108f,146f,36f,126f,24f); quadTo(119f,18f,102f,25f) }
        pen.pathEffect = null
        c.save()
        c.rotate(12f,89f,42f)
        gradient(62f,8f,100f,75f,"9EB3FF","6179FA")
        box(50f,16f,115f,70f,10f)
        fill(color("D6F3FF"))
        circle(99f,29f,5f)
        fill(color("C2D4FF"))
        path { moveTo(75f,50f); lineTo(91f,35f); quadTo(94f,32f,97f,35f); lineTo(112f,52f); close() }
        c.restore()
        c.save()
        c.rotate(-12f,66f,57f)
        fill(color("BABFFF"))
        box(25f,34f,102f,87f,12f)
        fill(white)
        box(25f,31f,102f,84f,12f)
        gradient(37f,32f,74f,80f,"94C9FF","6977FF","5860EF")
        box(30f,36f,97f,79f,8f)
        fill(color("9CB8FF"))
        circle(41f,46f,2f)
        fill(white)
        path {
            moveTo(58f,49f); quadTo(58f,46f,61f,48f); lineTo(74f,56f)
            quadTo(77f,58f,74f,60f); lineTo(61f,67f); quadTo(58f,69f,58f,66f); close()
        }
        c.restore()
        fill(color("E7EEFF")); circle(103f,75f,20f)
        gradient(93f,58f,115f,90f,"526BFF","343FDB")
        circle(103f,75f,17.7f)
        stroke(white,3.2f)
        line(103f,66f,103f,81f)
        path { moveTo(96f,75f); lineTo(103f,82f); lineTo(110f,75f) }
        fill(color("FFBD52")); sparkle(24f,27f,9.5f)
        fill(color("788DFA")); sparkle(131f,51f,5.5f)
        fill(white); sparkle(45f,13f,4f)
        fill(color("9CACFA")); circle(16f,62f,2.5f)
    }

    private fun emptyFolder() {
        fill(color("EFF2FF")); circle(50f,34f,32f)
        fill(color("CBD6FD"))
        path {
            moveTo(26f,48f); lineTo(26f,22f); quadTo(26f,18f,30f,18f); lineTo(43f,18f)
            lineTo(49f,24f); lineTo(72f,24f); quadTo(76f,24f,76f,28f); lineTo(76f,49f); close()
        }
        c.save(); c.rotate(-9f,51f,33f)
        fill(white); box(33f,15f,67f,46f,4f)
        stroke(color("BAC8F7"),2.5f)
        line(40f,22f,58f,22f); line(40f,28f,51f,28f)
        c.restore()
        gradient(52f,30f,52f,56f,"CFD9FF","AEBFF7")
        path {
            moveTo(24f,35f); quadTo(23f,31f,28f,31f); lineTo(75f,31f); quadTo(80f,31f,79f,35f)
            lineTo(76f,51f); quadTo(75f,55f,71f,55f); lineTo(32f,55f); quadTo(28f,55f,27f,51f); close()
        }
        stroke(white,2.6f); line(45f,40f,58f,40f)
        fill(color("B9C8F7")); sparkle(14f,33f,5f); sparkle(84f,14f,6f); circle(89f,44f,2f)
    }

    private fun glyph(icon: Icon) {
        stroke(ink,1.9f)
        when(icon) {
            Icon.SETTINGS -> {
                stroke(ink,1.8f)
                path {
                    repeat(6) { i ->
                        for ((degree,r) in listOf(-30 to 8.1, -16 to 8.1, -11 to 10.1, 11 to 10.1, 16 to 8.1)) {
                            val a = (i*60 + degree - 90) * PI/180
                            val x = (12+r*cos(a)).toFloat()
                            val y = (12+r*sin(a)).toFloat()
                            if (isEmpty) moveTo(x,y) else lineTo(x,y)
                        }
                    }
                    close()
                }
                circle(12f,12f,3.3f)
            }
            Icon.DOWN -> {
                stroke(white,2.1f)
                line(12f,3f,12f,15f)
                path { moveTo(6.5f,10f); lineTo(12f,15.5f); lineTo(17.5f,10f) }
                path { moveTo(3f,16f); lineTo(3f,19f); quadTo(3f,21f,5f,21f); lineTo(19f,21f); quadTo(21f,21f,21f,19f); lineTo(21f,16f) }
            }
            Icon.PASTE -> {
                stroke(blue,1.9f)
                path { moveTo(7.5f,5f); lineTo(6f,5f); quadTo(4f,5f,4f,7f); lineTo(4f,19f); quadTo(4f,21f,6f,21f); lineTo(18f,21f); quadTo(20f,21f,20f,19f); lineTo(20f,7f); quadTo(20f,5f,18f,5f); lineTo(16.5f,5f) }
                box(8f,2.5f,16f,7f,1.8f); line(8.5f,11.5f,15.5f,11.5f); line(8.5f,15.5f,13f,15.5f)
            }
            Icon.NEXT -> { stroke(muted,2f); path { moveTo(9f,5f); lineTo(16f,12f); lineTo(9f,19f) } }
            Icon.CROSS -> { stroke(blue,2f); line(6f,6f,18f,18f); line(18f,6f,6f,18f) }
            Icon.LINK -> {
                stroke(muted,2f); c.rotate(-45f,12f,12f)
                path { moveTo(9f,7f); lineTo(7f,7f); cubicTo(0f,7f,0f,17f,7f,17f); lineTo(9f,17f) }
                path { moveTo(15f,7f); lineTo(17f,7f); cubicTo(24f,7f,24f,17f,17f,17f); lineTo(15f,17f) }
                line(8f,12f,16f,12f)
            }
            Icon.SHARE -> {
                stroke(blue,2f); circle(6f,12f,3f); circle(18f,5f,3f); circle(18f,19f,3f)
                line(9f,10.5f,15f,6.5f); line(9f,13.5f,15f,17.5f)
            }
            Icon.BACK -> { line(3f,12f,21f,12f); path { moveTo(11f,4f); lineTo(3f,12f); lineTo(11f,20f) } }
            Icon.CHECK -> { stroke(blue,2f); path { moveTo(3f,12f); lineTo(9f,18f); lineTo(21f,6f) } }
            Icon.HELP -> { stroke(muted,1.8f); circle(12f,12f,9f); line(12f,11f,12f,16f); circle(12f,7.5f,.35f) }
            Icon.HISTORY -> { stroke(ink,1.8f); circle(12f,12f,9f); line(12f,7f,12f,12f); line(12f,12f,15.5f,14f) }
        }
    }

    private fun logo(site: Site) {
        when (site) {
            Site.DOUYIN, Site.TIKTOK -> {
                fill(color("101118")); box(0f,0f,48f,48f,13f)
                fun note(x: Float,y: Float,tint: Int) {
                    c.save(); c.translate(x,y); fill(tint)
                    path {
                        moveTo(25f,8f); lineTo(31f,8f); quadTo(32f,16f,39f,16f); lineTo(39f,22f)
                        quadTo(34f,22f,31f,19f); lineTo(31f,29f)
                        cubicTo(31f,43f,10f,44f,10f,30f); quadTo(10f,19f,22f,19f)
                        lineTo(22f,25f); cubicTo(15f,24f,14f,34f,20f,34f); quadTo(25f,34f,25f,29f); close()
                    }
                    c.restore()
                }
                note(-1.6f,-1f,color("24F4F0")); note(1.4f,1.4f,color("FA235A")); note(0f,0f,white)
            }
            Site.REDNOTE -> {
                fill(color("FF2542")); box(0f,0f,48f,48f,13f)
                fill(white); pen.textSize=13.8f; pen.typeface=Typeface.DEFAULT_BOLD; pen.isFakeBoldText=true
                pen.textAlign=Paint.Align.CENTER
                c.drawText("小红书",24f,29f,pen)
            }
            Site.INSTAGRAM -> {
                gradient(2f,47f,40f,0f,"FFDD63","FF6C30","F42464","BB28B8","6552E1")
                box(0f,0f,48f,48f,13f)
                stroke(white,3.4f); box(8.5f,8.5f,39.5f,39.5f,9f); circle(24f,24f,7.6f)
                fill(white); circle(33.3f,14.8f,2.2f)
            }
            Site.YOUTUBE -> {
                fill(color("FF0033")); box(0f,7f,48f,41f,9.5f)
                fill(white); path { moveTo(19f,16f); lineTo(32f,24f); lineTo(19f,32f); close() }
            }
            Site.BILIBILI -> {
                fill(color("FC78A0")); box(0f,0f,48f,48f,13f)
                stroke(white,3.4f); box(8f,14f,40f,37f,6f); line(14f,8f,20f,14f)
                line(34f,8f,28f,14f);line(17f,23f,17f,28f);line(31f,23f,31f,28f)
            }
            Site.X, Site.VIMEO -> {
                fill(if(site == Site.X) ink else color("1AB7EA")); box(0f,0f,48f,48f,13f)
                fill(white); pen.textSize=31f; pen.textAlign=Paint.Align.CENTER
                c.drawText(if(site == Site.X) "X" else "v",24f,35f,pen)
            }
        }
    }
}
