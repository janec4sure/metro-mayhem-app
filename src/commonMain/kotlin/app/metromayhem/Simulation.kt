package app.metromayhem

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*

private fun monthDays(y:Int,m:Int)=when(m) {
    2 -> if(y%4==0 && (y%100!=0 || y%400==0)) 29 else 28
    4,6,9,11 -> 30
    else -> 31
}

/** London civil time for the current era. TfL accepts local date and time. */
fun londonNow(millis:Long=epochMillis()):String {
    var days=(millis/86_400_000L).toInt()
    val minute=((millis%86_400_000L)/60_000).toInt()
    var y=1970
    while(days>=if(monthDays(y,2)==29) 366 else 365) {
        days-=if(monthDays(y,2)==29) 366 else 365
        y++
    }
    var m=1
    while(days>=monthDays(y,m)) { days-=monthDays(y,m);m++ }
    val d=days+1
    fun sunday(day:Int,month:Int):Int {
        var total=0
        for(year in 1970 until y) total+=if(monthDays(year,2)==29) 366 else 365
        for(monthIndex in 1 until month) total+=monthDays(y,monthIndex)
        return (total+day-1+4)%7
    }
    val start=31-sunday(31,3)
    val end=31-sunday(31,10)
    val summer=(m in 4..9) || (m==3 && (d>start || d==start && minute>=60)) ||
        (m==10 && (d<end || d==end && minute<60))
    val utc="${y.toString().padStart(4,'0')}-${m.toString().padStart(2,'0')}-${d.toString().padStart(2,'0')}T${(minute/60).toString().padStart(2,'0')}:${(minute%60).toString().padStart(2,'0')}"
    return if(summer) addLocalMinutes(utc,60) else utc
}

fun validSimulationTime(value:String):Boolean {
    if(!Regex("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}").matches(value)) return false
    val y=value.substring(0,4).toIntOrNull() ?: return false
    val m=value.substring(5,7).toIntOrNull() ?: return false
    val d=value.substring(8,10).toIntOrNull() ?: return false
    return y in 1970..2099 && m in 1..12 && d in 1..monthDays(y,m) &&
        value.substring(11,13).toInt() in 0..23 && value.substring(14,16).toInt() in 0..59
}

@Composable fun SimulationDialog(initial:String,minutes:Int,onDismiss:()->Unit,onStart:(String,Int)->Unit) {
    var date by remember { mutableStateOf(initial.replace('T',' ')) }
    var duration by remember { mutableStateOf(minutes.toString()) }
    val iso=date.trim().replace(' ','T')
    val valid=validSimulationTime(iso) && duration.toIntOrNull() in 1..1440
    AlertDialog(onDismissRequest=onDismiss,title={Text("Simulation clock")},
        text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("London local time · TfL schedules are requested for the simulated departure.")
            OutlinedTextField(date,{date=it},label={Text("YYYY-MM-DD HH:mm")},singleLine=true)
            OutlinedTextField(duration,{duration=it.filter(Char::isDigit).take(4)},label={Text("Minutes remaining")},singleLine=true)
            if(!valid) Text("Enter a valid date, time and 1–1440 minutes.",color=coral,fontSize=12.sp)
            Text("Simulation changes are discarded when you return to live mode.",fontSize=12.sp)
        }},
        confirmButton={TextButton(enabled=valid,onClick={onStart(iso,duration.toInt())}) {Text("Set clock",color=mint)}},
        dismissButton={TextButton(onClick=onDismiss) {Text("Cancel")}})
}

@Composable fun SimulationBar(time:String?,onStart:()->Unit,onExit:()->Unit,onEdit:()->Unit,onAdvance:(Int)->Unit) {
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(selected=time==null,onClick=onExit,label={Text("Live")},
                leadingIcon={Glyph("target",mint,16.dp)})
            FilterChip(selected=time!=null,onClick=onStart,label={Text("Simulation")},
                leadingIcon={Glyph("clock",violet,16.dp)})
        }
        if(time!=null) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Glyph("clock",violet,21.dp)
                Text(time.replace('T',' '),Modifier.weight(1f),color=violet,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold)
                TextButton(onClick=onEdit) {Text("Set time",color=violet)}
            }
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                listOf(5,15,60).forEach { n ->
                    OutlinedButton(onClick={onAdvance(n)}) {Text("+${n}m",color=violet)}
                }
            }
        }
    }
}
