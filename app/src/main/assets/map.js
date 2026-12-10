/* Vector basemap using the OpenMapTiles schema. Positions always stay in WGS84. */
const DATA_HOST='https://tiles.openfreemap.org/planet';
let tileTemplate=sampleSource;
let templateRequest;
const vectorCache=new Map();
async function mapFetch(url,ms){
  const ctl=new AbortController();const timer=setTimeout(()=>ctl.abort(),ms);
  try {const r=await fetch(url,{signal:ctl.signal});if(!r.ok)throw Error('map');return await r.arrayBuffer();}
  finally{clearTimeout(timer);}
}
function refreshTemplate() {
  if(!templateRequest) templateRequest=mapFetch(DATA_HOST,5500).then(bytes=>JSON.parse(new TextDecoder().decode(bytes))).then(data=>{
    const u=data.tiles && data.tiles[0];
    if(u && u.startsWith('https://tiles.openfreemap.org/')) tileTemplate=u;
  }).catch(()=>{});
  return templateRequest;
}
async function loadVector(key) {
  if(vectorCache.has(key)) return vectorCache.get(key);
  const loading=(async()=>{
    let url;
    if(offlineTiles.has(key)) url='data/tiles/'+key+'.pbf';
    else {
      await refreshTemplate();
      const [z,x,y]=key.split('/');
      url=tileTemplate.replace('{z}',z).replace('{x}',x).replace('{y}',y);
    }
    const bytes=await mapFetch(url,11000);
    const tile=TileDecoder.decode(new Uint8Array(bytes));
    const data={};
    for(const name of ['landuse','landcover','park','water','waterway','building','transportation','transportation_name','place','poi','water_name']) {
      const layer=tile.layers[name];
      if(!layer) continue;
      data[name]=[];
      for(let i=0;i<layer.length;i++) {
        const feature=layer.feature(i);
        if(name==='poi' && Number(feature.properties.rank)>14) continue;
        data[name].push({p:feature.properties,b:feature.bbox(),lines:feature.loadGeometry(),extent:layer.extent,type:feature.type});
      }
    }
    return data;
  })();
  vectorCache.set(key,loading);
  if(vectorCache.size>40) vectorCache.delete(vectorCache.keys().next().value);
  try{return await loading;}catch(error){vectorCache.delete(key);throw error;}
}
function paintTile(canvas, data, c, nativeZ) {
  const ctx=canvas.getContext('2d');
  const dpr=canvas.width/256, zoom=c.z, factor=2**(zoom-nativeZ);
  const left=(c.x%factor)*256, top=(c.y%factor)*256;
  ctx.scale(dpr,dpr);ctx.fillStyle='#f3f1e6';ctx.fillRect(0,0,256,256);
  function each(layer,fn) {
    for(const f of data[layer]||[]) {
      const scale=256*factor/f.extent,b=f.b;
      if(b[2]*scale<left-14||b[0]*scale>left+270||b[3]*scale<top-14||b[1]*scale>top+270)continue;
      fn(f,scale);
    }
  }
  function path(f,s,color,width=0) {
    ctx.beginPath();
    for(const line of f.lines) {
      for(let j=0;j<line.length;j++){const v=line[j],x=v.x*s-left,y=v.y*s-top;
        if(j===0)ctx.moveTo(x,y);else ctx.lineTo(x,y);}
      if(f.type===3)ctx.closePath();
    }
    if(width){ctx.strokeStyle=color;ctx.lineWidth=width;ctx.stroke();}
    else{ctx.fillStyle=color;ctx.fill('evenodd');}
  }
  const greens=new Set(['park','grass','wood','forest','cemetery','recreation_ground','garden','national_park','grassland','vegetation']);
  each('landuse',(f,s)=>{if(f.type===3)path(f,s,greens.has(f.p.class)?'#c1d8ad':f.p.class==='residential'?'#eeeadd':'#e9e7db');});
  each('landcover',(f,s)=>{if(f.type===3)path(f,s,greens.has(f.p.class)||greens.has(f.p.subclass)?'#bdd7ac':'#e4e5cd');});
  each('park',(f,s)=>{if(f.type===3 && /park|garden|reserve/.test(f.p.class))path(f,s,'#bed9ad');});
  each('water',(f,s)=>{if(f.type===3)path(f,s,'#a9d4d8');});
  each('waterway',(f,s)=>{if(f.type===2)path(f,s,'#a9d4d8',zoom<11?1:2);});
  if(zoom>=15)each('building',(f,s)=>{if(f.type===3){path(f,s,'#e0dbcd');path(f,s,'#d4cebf',0.65);}});
  function width(c) {
    const base=({motorway:6,trunk:6,primary:5.3,secondary:4.6,tertiary:3.8,minor:3.1,service:1.8,path:1.2,track:1.2,rail:1.3})[c]||2;
    return base*Math.max(.45,Math.min(2.3,Math.pow(1.23,zoom-15)));
  }
  ctx.lineCap='round';ctx.lineJoin='round';
  for(const edge of [true,false])each('transportation',(f,s)=>{
    if(f.type!==2||f.p.class==='ferry'||f.p.brunnel==='tunnel')return;
    const c=f.p.class,w=width(c);
    const color=c==='rail'?'#b6b0a8':/motorway|trunk|primary/.test(c)?'#f8dda2':'#fffef5';
    path(f,s,edge?'#d9d4c6':color,edge?w+1.45:w);
  });
  const used=[];
  function label(f,s,kind) {
    const p=f.p;
    const name=p['name:zh-Hans']||p['name:zh']||p.name;
    if(!name||name.length>25)return;
    const line=f.lines[0];if(!line||!line.length)return;
    let pt=line[Math.floor(line.length/2)],angle=0;
    if(line.length>=2 && f.type===2){
      let length=0;for(let j=1;j<line.length;j++){const a=line[j-1],b=line[j],len=Math.hypot(b.x-a.x,b.y-a.y);
        if(len>length){length=len;pt={x:(a.x+b.x)/2,y:(a.y+b.y)/2};angle=Math.atan2(b.y-a.y,b.x-a.x);} }
      if(angle>Math.PI/2)angle-=Math.PI;if(angle< -Math.PI/2)angle+=Math.PI;
      if(Math.abs(angle)>1.1)angle=0;
    }
    if(kind==='water')angle=0;
    const x=pt.x*s-left,y=pt.y*s-top;
    const size=kind==='place'?13:kind==='water'?13:10.5;
    ctx.font=(kind==='place'?'600 ':'')+size+'px sans-serif';
    const w=ctx.measureText(name).width, hw=Math.abs(Math.cos(angle))*w/2+6, hh=Math.abs(Math.sin(angle))*w/2+8;
    if(x-hw<0||x+hw>256||y-hh<0||y+hh>256)return;
    if(used.some(r=>x+hw>r[0]&&x-hw<r[2]&&y+hh>r[1]&&y-hh<r[3]))return;
    used.push([x-hw-3,y-hh-3,x+hw+3,y+hh+3]);
    ctx.save();ctx.translate(x,y);ctx.rotate(angle);ctx.textAlign='center';ctx.textBaseline='middle';
    ctx.strokeStyle=kind==='water'?'#c8e3e4':'#faf8ed';ctx.lineWidth=2.6;ctx.strokeText(name,0,0);
    ctx.fillStyle=kind==='water'?'#487e84':kind==='place'?'#43584e':'#766f60';ctx.fillText(name,0,0);ctx.restore();
  }
  each('water_name',(f,s)=>label(f,s,'water'));
  each('place',(f,s)=>{if(zoom<14||['suburb','quarter','neighbourhood'].includes(f.p.class))label(f,s,'place');});
  if(zoom>=14)each('transportation_name',(f,s)=>{if(['primary','secondary','tertiary','minor'].includes(f.p.class))label(f,s,'road');});
  if(zoom>=16)each('poi',(f,s)=>{if(f.p.rank<=(zoom>16?6:3))label(f,s,'poi');});
}
let unavailable=false;
const StreetMap=L.GridLayer.extend({
  createTile(c,done){
    const t=document.createElement('canvas'),dpr=Math.min(2,window.devicePixelRatio||1);
    t.width=t.height=256*dpr;
    const z=Math.min(c.z,14),div=2**(c.z-z),key=[z,Math.floor(c.x/div),Math.floor(c.y/div)].join('/');
    loadVector(key).then(data=>{paintTile(t,data,c,z);done(null,t);}).catch(()=>{unavailable=true;done(null,t);});
    return t;
  }
});
function initMap(lat,lon) {
  const map=L.map('map',{zoomControl:false,attributionControl:false,preferCanvas:true,minZoom:2,maxZoom:19,worldCopyJump:true}).setView([lat,lon],3);
  map.createPane('worldBase').style.zIndex=150;
  const street=new StreetMap({keepBuffer:1,updateWhenIdle:true}).addTo(map);
  fetch('data/land.json').then(r=>r.json()).then(geo=>L.geoJSON(geo,{interactive:false,pane:'worldBase',style:{stroke:false,fillColor:'#ecebdc',fillOpacity:1},renderer:L.canvas({pane:'worldBase',padding:.15})}).addTo(map)).catch(()=>{});
  street.on('loading',()=>{unavailable=false;});
  street.on('load',()=>{document.querySelector('#mapError').hidden=!unavailable;});
  document.querySelector('#mapError').onclick=()=>{templateRequest=null;unavailable=false;street.redraw();};
  L.control.scale({position:'bottomleft',imperial:false,maxWidth:70}).addTo(map);
  return map;
}