package app.metromayhem

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.serialization.json.*

@Composable expect fun MapSurface(html:String,modifier:Modifier)

@Composable fun CheckpointMap(points:List<Checkpoint>,origin:Origin,modifier:Modifier) {
    val html=remember(points,origin) {
        val data=buildJsonArray {
            for(p in points) {
                val pos=StationDistances.position(p.station,p.stationLabel) ?: continue
                add(buildJsonObject {
                    put("name",p.name);put("lat",pos.first);put("lon",pos.second)
                    put("radius",p.radiusMetres.coerceIn(10,5000));put("done",p.done)
                })
            }
        }.toString().replace("<","\\u003c")
        val here=StationDistances.position(origin.id,origin.name)?.let { "[${it.first},${it.second}]" } ?: "null"
        MAP_HTML.replace("__POINTS__",data).replace("__HERE__",here)
    }
    MapSurface(html,modifier)
}

private val MAP_HTML = """
<!doctype html><html><head>
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
<style>
*{box-sizing:border-box}html,body,#map{margin:0;width:100%;height:100%;overflow:hidden;background:#dce5e9;font:14px sans-serif}
#map{position:relative;touch-action:none;cursor:grab}
#tiles,#overlay{position:absolute;inset:0;pointer-events:none}
.tile{position:absolute;width:256px;height:256px;max-width:none;user-select:none}
.radius{position:absolute;border:2px solid #007c71;background:#26bda633;border-radius:50%;transform:translate(-50%,-50%);pointer-events:none}
.radius.done{border-color:#65717b;background:#65717b33}
.pin{position:absolute;transform:translate(-50%,-50%);width:22px;height:22px;border:2px solid white;border-radius:50%;background:#007c71;box-shadow:0 1px 4px #3338;pointer-events:auto;cursor:pointer}
.pin.done{background:#687682}.here{position:absolute;transform:translate(-50%,-50%);width:15px;height:15px;background:#2166e8;border:2px solid white;border-radius:50%;box-shadow:0 0 0 3px #2166e844}
#controls{position:absolute;top:10px;right:10px;display:grid;gap:4px}
#controls button{width:38px;height:38px;border:0;border-radius:6px;background:white;color:#16303b;font-size:22px;box-shadow:0 1px 4px #0005}
#credit{position:absolute;right:0;bottom:0;background:#ffffffe8;padding:3px 5px;color:#263742;font-size:10px}
#status{position:absolute;left:8px;bottom:22px;background:#fff;color:#263742;padding:6px 9px;border-radius:6px;display:none;font-size:12px}
#status button{border:0;background:transparent;color:#007c71;font-weight:bold}
#info{position:absolute;left:8px;right:8px;bottom:23px;padding:8px;background:white;color:#16303b;border-radius:6px;box-shadow:0 1px 5px #0005;display:none}
</style></head><body><div id="map"><div id="tiles"></div><div id="overlay"></div>
<div id="controls"><button id="plus" aria-label="Zoom in">+</button><button id="minus" aria-label="Zoom out">−</button><button id="fit" aria-label="Fit checkpoints">⌖</button></div>
<div id="info"></div><div id="status">Street map unavailable <button id="retry">Retry</button></div><div id="credit">© OpenStreetMap contributors</div></div>
<script>
const points=__POINTS__, here=__HERE__;
const map=document.getElementById('map'), tiles=document.getElementById('tiles'), overlay=document.getElementById('overlay'), info=document.getElementById('info');
let zoom=12, cx=0, cy=0, shown=new Map();
const statusBox=document.getElementById('status');
document.getElementById('retry').onclick=()=>{
 for(const [key,img] of shown)if(img.dataset.failed==='1'){img.remove();shown.delete(key);}
 statusBox.style.display='none';draw();
};
const clamp=(v,a,b)=>Math.max(a,Math.min(b,v));
function project(lat,lon,z){
 const size=256*Math.pow(2,z), s=Math.sin(clamp(lat,-85.0511,85.0511)*Math.PI/180);
 return [(lon+180)/360*size,(.5-Math.log((1+s)/(1-s))/(4*Math.PI))*size];
}
function fit(){
 const list=points.map(p=>[p.lat,p.lon]); if(here) list.push(here);
 if(!list.length) list.push([51.5074,-.1278]);
 const a=list.map(p=>project(p[0],p[1],0));
 const xs=a.map(p=>p[0]), ys=a.map(p=>p[1]);
 const minX=Math.min(...xs),maxX=Math.max(...xs),minY=Math.min(...ys),maxY=Math.max(...ys);
 const scale=Math.min((map.clientWidth-55)/Math.max(maxX-minX,.0001),(map.clientHeight-70)/Math.max(maxY-minY,.0001));
 zoom=clamp(Math.floor(Math.log2(Math.max(1,scale))),2,17);
 const k=Math.pow(2,zoom); cx=(minX+maxX)/2*k; cy=(minY+maxY)/2*k;
 draw();
}
function draw(){
 const w=map.clientWidth,h=map.clientHeight,size=256*Math.pow(2,zoom);
 cx=clamp(cx,0,size);cy=clamp(cy,0,size);
 const left=cx-w/2,top=cy-h/2,needed=new Set(),count=Math.pow(2,zoom);
 for(let x=Math.floor(left/256);x<=Math.floor((left+w)/256);x++)
 for(let y=Math.floor(top/256);y<=Math.floor((top+h)/256);y++){
   if(x<0||y<0||x>=count||y>=count)continue;
   const key=zoom+'/'+x+'/'+y;needed.add(key);
   let img=shown.get(key);
   if(!img){img=document.createElement('img');img.className='tile';img.draggable=false;img.onerror=()=>{img.dataset.failed='1';statusBox.style.display='block';};img.src='https://tile.openstreetmap.org/'+key+'.png';tiles.appendChild(img);shown.set(key,img);}
   img.style.left=(x*256-left)+'px';img.style.top=(y*256-top)+'px';
 }
 for(const [key,img] of shown)if(!needed.has(key)){img.remove();shown.delete(key);}
 overlay.replaceChildren();
 for(const p of points){
   const xy=project(p.lat,p.lon,zoom),x=xy[0]-left,y=xy[1]-top;
   const radius=p.radius/(156543.03392*Math.cos(p.lat*Math.PI/180)/Math.pow(2,zoom));
   const circle=document.createElement('div');circle.className='radius'+(p.done?' done':'');
   Object.assign(circle.style,{left:x+'px',top:y+'px',width:radius*2+'px',height:radius*2+'px'});overlay.appendChild(circle);
   const pin=document.createElement('button');pin.className='pin'+(p.done?' done':'');pin.setAttribute('aria-label',p.name);
   pin.style.left=x+'px';pin.style.top=y+'px';
   pin.onclick=e=>{e.stopPropagation();info.textContent=p.name+' · '+p.radius+' m radius'+(p.done?' · Completed':'');info.style.display='block';};
   overlay.appendChild(pin);
 }
 if(here){const xy=project(here[0],here[1],zoom),dot=document.createElement('div');dot.className='here';dot.style.left=(xy[0]-left)+'px';dot.style.top=(xy[1]-top)+'px';overlay.appendChild(dot);}
}
function change(z){const next=clamp(z,2,19),k=Math.pow(2,next-zoom);cx*=k;cy*=k;zoom=next;draw();}
document.getElementById('plus').onclick=()=>change(zoom+1);
document.getElementById('minus').onclick=()=>change(zoom-1);
document.getElementById('fit').onclick=fit;
let pointers=new Map(), pinch=0;
map.addEventListener('pointerdown',e=>{
 if(e.target.closest('button')||e.target.id==='info'||e.target.id==='credit')return;
 pointers.set(e.pointerId,[e.clientX,e.clientY]);map.setPointerCapture(e.pointerId);pinch=0;info.style.display='none';
});
map.addEventListener('pointermove',e=>{
 const old=pointers.get(e.pointerId);if(!old)return;
 pointers.set(e.pointerId,[e.clientX,e.clientY]);
 if(pointers.size===1){cx-=e.clientX-old[0];cy-=e.clientY-old[1];draw();}
 else if(pointers.size===2){
   const [a,b]=[...pointers.values()],d=Math.hypot(a[0]-b[0],a[1]-b[1]);
   if(!pinch)pinch=d;
   if(d>pinch*1.5){change(zoom+1);pinch=d;}else if(d<pinch/1.5){change(zoom-1);pinch=d;}
 }
});
for(const type of ['pointerup','pointercancel'])map.addEventListener(type,e=>{pointers.delete(e.pointerId);pinch=0;});
map.addEventListener('wheel',e=>{e.preventDefault();change(zoom+(e.deltaY<0?1:-1));},{passive:false});
window.addEventListener('resize',draw);fit();
</script></body></html>
""".trimIndent()
