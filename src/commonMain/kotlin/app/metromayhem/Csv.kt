package app.metromayhem

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch

/** RFC 4180-style CSV, including quoted commas, escaped quotes and line breaks. */
fun parseCsv(input:String):List<List<String>> {
    val rows=mutableListOf<List<String>>()
    var row=mutableListOf<String>()
    val field=StringBuilder()
    var quoted=false
    var i=0
    val s=input.removePrefix("\uFEFF")
    fun cell() { row.add(field.toString().trim());field.clear() }
    fun line() { cell(); if(row.any { it.isNotBlank() }) rows.add(row);row=mutableListOf() }
    while(i<s.length) {
        val c=s[i++]
        if(quoted) {
            if(c=='"') {
                if(i<s.length && s[i]=='"') { field.append('"');i++ } else quoted=false
            } else field.append(c)
        } else when(c) {
            '"' -> { require(field.isEmpty()) { "Unexpected quote in CSV" };quoted=true }
            ',' -> cell()
            '\n' -> line()
            '\r' -> { if(i<s.length && s[i]=='\n') i++;line() }
            else -> field.append(c)
        }
    }
    require(!quoted) { "Unclosed quoted CSV field" }
    if(field.isNotEmpty() || row.isNotEmpty()) line()
    return rows
}
data class CsvPoint(val name:String,val station:String,val points:Int,val bonus:Int,val service:Int)
fun readCsv(input:String):List<CsvPoint> {
    val rows=parseCsv(input)
    require(rows.size>=2) { "Include a header and at least one checkpoint." }
    fun norm(s:String)=s.lowercase().replace(" ","_").replace("-","_")
    val headers=rows.first().map(::norm)
    fun index(vararg names:String)=headers.indexOfFirst { it in names }
    val name=index("name","checkpoint","task")
    val station=index("station","station_id","location","naptan","coordinates")
    val points=index("points","base_points","score")
    val bonus=index("bonus","bonus_points")
    val service=index("service_minutes","task_minutes","service")
    require(name>=0 && station>=0 && points>=0) { "Required columns are name, station and points." }
    require(rows.size<=17) { "Import at most 16 checkpoints." }
    return rows.drop(1).mapIndexed { i,row ->
        fun value(col:Int)=row.getOrNull(col).orEmpty()
        fun number(col:Int,default:Int):Int {
            if(col<0 || value(col).isBlank()) return default
            return value(col).toIntOrNull()?.takeIf { it in 0..9999 }
                ?: error("Invalid number on row ${i+2}.")
        }
        require(value(name).isNotBlank() && value(station).isNotBlank()) { "Missing name or station on row ${i+2}." }
        require(value(points).isNotBlank()) { "Missing points on row ${i+2}." }
        CsvPoint(value(name),value(station),number(points,0),number(bonus,0),number(service,4))
    }
}

@Composable expect fun CsvFileAction(onRead:(String)->Unit,onError:(String)->Unit,label:String="Choose text or CSV file")

@Composable fun CsvDialog(api:Transit,existingCount:Int,onDismiss:()->Unit,onImport:(List<Checkpoint>,Boolean)->Unit) {
    var input by remember { mutableStateOf("name,station,points,bonus,service_minutes\n") }
    var preview by remember { mutableStateOf(emptyList<Checkpoint>()) }
    var fileLoaded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var replace by remember { mutableStateOf(true) }
    var confirmReplace by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    AlertDialog(onDismissRequest=onDismiss,containerColor=androidx.compose.ui.graphics.Color(0xff192633),
        title={Text("Import checkpoints")},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("Choose a CSV file or paste CSV below. Use station names, TfL stop IDs or quoted latitude,longitude.")
            CsvFileAction({input=it;fileLoaded=true;preview=emptyList();error=""},{error=it})
            if(fileLoaded) {
                Text("CSV file loaded · ${input.length} characters")
                TextButton(onClick={fileLoaded=false}) { Text("Edit CSV text") }
            } else {
                OutlinedTextField(input,{input=it;preview=emptyList();error=""},label={Text("CSV data")},minLines=3,maxLines=6)
            }
            Text("Optional columns: bonus, service_minutes.")
            Row { Checkbox(replace,{replace=it}); Text("Replace existing checkpoints",Modifier.padding(top=12.dp)) }
            if(error.isNotBlank()) Text(error,color=androidx.compose.ui.graphics.Color(0xffffc16b))
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(!replace && preview.size+existingCount>16) Text("Replace the existing list or remove checkpoints first. The limit is 16.")
            if(preview.isNotEmpty()) {
                Text("${preview.size} checkpoints ready to import")
                preview.take(3).forEach { Text("${it.name} · ${it.points+it.bonus} pts · ${it.stationLabel}") }
                if(preview.size>3) Text("And ${preview.size-3} more")
            }
            if(preview.isEmpty()) TextButton(enabled=!busy,onClick={
                scope.launch {
                    busy=true;error=""
                    try {
                        val rows=readCsv(input)
                        val resolved=mutableListOf<Checkpoint>()
                        rows.forEachIndexed { i,p ->
                            val raw=p.station.trim()
                            val coord=raw.split(",").map { it.trim().toDoubleOrNull() }
                            val isCoord=coord.size==2 && coord[0]!=null && coord[1]!=null &&
                                coord[0]!! in -90.0..90.0 && coord[1]!! in -180.0..180.0
                            val local=StationNames.resolve(raw)
                            val known=stations.find { it.id.equals(raw,true) || it.name.equals(raw,true) }
                            val station=when {
                                isCoord -> Origin("${coord[0]},${coord[1]}",raw)
                                known!=null -> known
                                local!=raw -> Origin(local,raw)
                                (raw.startsWith("HUB",true) || (raw.matches(Regex("[A-Za-z0-9]{8,}")) && raw.any { it.isDigit() })) -> Origin(raw,raw)
                                else -> {
                                    val matches=api.search(raw)
                                    matches.find { it.name.equals(raw,true) || it.name.removeSuffix(" Underground Station").equals(raw,true) }
                                        ?: matches.singleOrNull() ?: error("Ambiguous station on row ${i+2}: $raw. Use a TfL stop ID.")
                                }
                            }
                            resolved.add(Checkpoint("csv-${epochMillis()}-$i",p.name,station.id,p.points,p.bonus,false,station.name,p.service))
                        }
                        preview=resolved
                    } catch(e:Exception) { error=e.message ?: "Could not resolve stations." }
                    finally { busy=false }
                }
            }) { Text("Validate and preview") }
        }},
        confirmButton={TextButton(enabled=preview.isNotEmpty() && !busy && (replace || preview.size+existingCount<=16),onClick={if(replace && existingCount>0) confirmReplace=true else onImport(preview,replace)}) {Text("Import ${preview.size}")}},
        dismissButton={TextButton(onClick=onDismiss) {Text("Cancel")}})
    if(confirmReplace) AlertDialog(onDismissRequest={confirmReplace=false},
        title={Text("Replace checkpoints?")},
        text={Text("This will remove $existingCount existing checkpoints and their recorded completions.")},
        confirmButton={TextButton(onClick={confirmReplace=false;onImport(preview,true)}) {Text("Replace")}},
        dismissButton={TextButton(onClick={confirmReplace=false}) {Text("Cancel")}})
}
