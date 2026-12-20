package app.metromayhem

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

@Composable fun ConnectionDetails(api:Transit,hasBackup:Boolean) {
    val stats by api.stats.collectAsState()
    var window by remember { mutableStateOf("1 min") }
    var now by remember { mutableStateOf(epochMillis()) }
    LaunchedEffect(Unit) { while(true) { now=epochMillis();delay(5000) } }
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("Active · ${stats.active}",color=mint,fontWeight=FontWeight.Bold)
        stats.cooldowns.filterValues { it>now }.forEach { (slot,until) ->
            Text("$slot limited · retry in ${(until-now+999)/1000}s",
                color=coral,fontWeight=FontWeight.Bold)
        }
        if(hasBackup && stats.active=="Backup") {
            TextButton(onClick={api.retryPrimary()}) { Text("Prefer primary again",color=mint) }
        }
        Text("Request activity",color=mint,fontWeight=FontWeight.Bold)
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf("1 min","15 min","Session").forEach { range ->
                FilterChip(selected=window==range,onClick={window=range},label={Text(range)})
            }
        }
        val slots=if(hasBackup) listOf("Primary","Backup") else
            listOf(if(stats.active=="Anonymous") "Anonymous" else "Primary")
        slots.forEach { slot ->
            val count=if(window=="Session") stats.totals[slot] ?: RequestCount() else {
                val age=if(window=="1 min") 60_000 else 900_000
                val events=stats.recent.filter { it.slot==slot && now-it.at<age }
                RequestCount(events.count { it.ok },events.count { it.limited },
                    events.count { !it.ok && !it.limited })
            }
            Text(slot,color=sky,fontWeight=FontWeight.Bold)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Text("${count.success} successful",color=mint,fontSize=13.sp)
                Text("${count.limited} limited",color=coral,fontSize=13.sp)
                Text("${count.otherErrors} other errors",color=sky,fontSize=13.sp)
            }
        }
        if(stats.activity.isNotEmpty()) {
            Text("Recent events",color=mint,fontWeight=FontWeight.Bold)
            stats.activity.asReversed().take(5).forEach { event ->
                Text("${londonDateTime(event.at).replace('T',' ')} · ${event.message}",
                    color=sky,fontSize=12.sp)
            }
        }
        Text("Counts cover this connection session. Each key follows its own retry delay.",
            color=sky,fontSize=12.sp)
    }
}
