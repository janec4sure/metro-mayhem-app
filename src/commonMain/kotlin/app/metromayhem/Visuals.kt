package app.metromayhem

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

internal val mint=Color(0xff6ce6ce)
internal val sky=Color(0xff83baff)
internal val gold=Color(0xffffc76e)
internal val coral=Color(0xffff9587)
internal val violet=Color(0xffc4a8ff)

/** Small, consistent line icons drawn in a 24-unit grid. */
@Composable internal fun Glyph(kind:String, tint:Color, size:Dp=22.dp, description:String?=null) {
    val semantics=if(description==null) Modifier else Modifier.semantics { contentDescription=description }
    Canvas(Modifier.size(size).then(semantics)) {
        val sx=this.size.width/24f
        val sy=this.size.height/24f
        fun line(vararg xy:Float) {
            val p=Path()
            p.moveTo(xy[0]*sx,xy[1]*sy)
            for(i in 2 until xy.size step 2) p.lineTo(xy[i]*sx,xy[i+1]*sy)
            drawPath(p,tint,style=Stroke(width=1.8f*sx,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
        fun circle(x:Float,y:Float,r:Float) {
            drawCircle(tint,r*sx,Offset(x*sx,y*sy),style=Stroke(1.8f*sx))
        }
        fun dot(x:Float,y:Float,r:Float=1f) { drawCircle(tint,r*sx,Offset(x*sx,y*sy)) }
        fun box(x:Float,y:Float,w:Float,h:Float) {
            drawRect(tint,Offset(x*sx,y*sy),Size(w*sx,h*sy),style=Stroke(1.8f*sx))
        }
        when(kind.lowercase()) {
            "clock" -> { circle(12f,12f,9f);line(12f,6f,12f,12f,16f,14f) }
            "score" -> { line(13f,2f,5f,13f,11f,13f,10f,22f,19f,10f,13f,10f,13f,2f) }
            "pin" -> { line(12f,22f,5f,13f,4f,9f,6f,5f,9f,3f,15f,3f,18f,5f,20f,9f,19f,13f,12f,22f);circle(12f,9f,3f) }
            "flag" -> { line(5f,22f,5f,3f,12f,3f,15f,5f,20f,5f,20f,14f,15f,14f,12f,12f,5f,12f) }
            "target" -> { circle(12f,12f,8f);circle(12f,12f,3f);line(12f,1f,12f,5f);line(12f,19f,12f,23f);line(1f,12f,5f,12f);line(19f,12f,23f,12f) }
            "route" -> { circle(5f,18f,2.5f);circle(19f,5f,2.5f);line(7.5f,18f,15f,18f,18f,15f,18f,11f,15f,9f,8f,9f,5f,6f,5f,3f) }
            "edit" -> { line(4f,20f,5f,15f,16f,4f,20f,8f,9f,19f,4f,20f);line(13f,7f,17f,11f) }
            "task" -> { box(5f,4f,14f,17f);line(8f,12f,11f,15f,16f,9f);line(9f,2f,15f,2f) }
            "check" -> line(4f,12f,10f,18f,21f,5f)
            "train","tube","rail","overground","elizabeth-line","dlr" -> {
                box(6f,3f,12f,15f);line(6f,10f,18f,10f);dot(9f,14f);dot(15f,14f)
                line(9f,18f,5f,22f);line(15f,18f,19f,22f)
            }
            "bus","tram" -> { box(5f,3f,14f,16f);line(5f,10f,19f,10f);dot(8f,15f);dot(16f,15f);line(8f,19f,8f,22f);line(16f,19f,16f,22f) }
            "walking" -> { circle(14f,4f,2.5f);line(13f,8f,10f,14f,15f,17f,17f,22f);line(10f,14f,7f,21f);line(6f,12f,10f,9f,15f,9f,19f,13f) }
            "warning" -> { line(12f,3f,22f,21f,2f,21f,12f,3f);line(12f,9f,12f,14f);dot(12f,18f) }
            "list" -> { for(y in listOf(6f,12f,18f)) { dot(4f,y,1.5f);line(8f,y,21f,y) } }
            "settings" -> { line(4f,6f,20f,6f);line(4f,12f,20f,12f);line(4f,18f,20f,18f);circle(9f,6f,2f);circle(15f,12f,2f);circle(10f,18f,2f) }
            "metro" -> { line(3f,19f,3f,5f,12f,14f,21f,5f,21f,19f);line(7f,19f,7f,14f);line(17f,19f,17f,14f) }
            else -> { circle(12f,12f,8f);dot(12f,12f,2f) }
        }
    }
}

internal fun modeColor(mode:String):Color=when(mode.lowercase()) {
    "tube","train","elizabeth-line","overground","rail" -> sky
    "bus","tram" -> gold
    "walking" -> mint
    "dlr" -> violet
    else -> Color(0xffa5b7c5)
}

@Composable internal fun ModeChip(mode:String) {
    val c=modeColor(mode)
    Row(Modifier.background(c.copy(alpha=.14f),RoundedCornerShape(30.dp)).padding(horizontal=9.dp,vertical=5.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        Glyph(mode,c,16.dp)
        Text(if(mode.equals("dlr",true)) "DLR" else mode.replaceFirstChar { it.uppercase() },color=c,fontSize=12.sp,fontWeight=FontWeight.Bold)
    }
}

@Composable internal fun StatTile(icon:String, value:String, caption:String, color:Color, modifier:Modifier=Modifier) {
    Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        Box(Modifier.size(36.dp).background(color.copy(alpha=.15f),RoundedCornerShape(11.dp)),contentAlignment=Alignment.Center) {
            Glyph(icon,color,20.dp)
        }
        Column {
            Text(value,color=color,fontSize=22.sp,fontWeight=FontWeight.ExtraBold,maxLines=1)
            Text(caption,color=Color(0xffa5b7c5),fontSize=11.sp,maxLines=1)
        }
    }
}

@Composable internal fun PointBadge(points:Int, done:Boolean=false) {
    val c=if(done) mint else gold
    Row(Modifier.background(c.copy(alpha=.14f),RoundedCornerShape(20.dp)).padding(horizontal=9.dp,vertical=5.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        Glyph(if(done) "check" else "score",c,15.dp)
        Text(if(done) "Done" else "$points pts",color=c,fontSize=12.sp,fontWeight=FontWeight.Bold)
    }
}

@Composable internal fun MiniStat(icon:String,value:String,caption:String,color:Color,modifier:Modifier=Modifier) {
    Column(modifier,verticalArrangement=Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            Glyph(icon,color,19.dp)
            Text(value,color=color,fontSize=21.sp,fontWeight=FontWeight.ExtraBold,maxLines=1)
        }
        Text(caption,color=Color(0xffa5b7c5),fontSize=11.sp,maxLines=1)
    }
}

@Composable internal fun SectionHeading(icon:String,title:String,color:Color) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        Glyph(icon,color,21.dp)
        Text(title,color=Color(0xffedf4f4),fontWeight=FontWeight.Bold)
    }
}
