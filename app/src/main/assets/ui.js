'use strict';
const $=id=>document.getElementById(id);
const paths={
 brand:'<path fill="currentColor" stroke="none" fill-rule="evenodd" d="M12 1C6.9 1 3.6 4.8 3.6 9.3c0 5.4 8.4 13.6 8.4 13.6s8.4-8.2 8.4-13.6C20.4 4.8 17.1 1 12 1Zm0 4.8a3.6 3.6 0 1 1-.01 0Z"/>',
 north:'<path fill="#265e44" stroke="none" d="m12 1 7 21-7-5-7 5Z"/><path fill="#9baa92" stroke="none" d="m12 1 7 21-7-5Z"/>',
 help:'<circle cx="12" cy="12" r="9"/><path d="M9.5 9a2.5 2.5 0 0 1 5 .7c0 1.8-2.5 2-2.5 4m0 3h.01"/>',
 sliders:'<path d="M4 7h6m4 0h6M4 17h10m4 0h2"/><circle cx="12" cy="7" r="2"/><circle cx="16" cy="17" r="2"/>',
 plus:'<path d="M12 5v14M5 12h14"/>',minus:'<path d="M5 12h14"/>',
 target:'<circle cx="12" cy="12" r="7"/><circle cx="12" cy="12" r="2"/><path d="M12 2v3m0 14v3M2 12h3m14 0h3"/>',
 bookmark:'<path d="M6 4a1 1 0 0 1 1-1h10a1 1 0 0 1 1 1v17l-6-4-6 4Z"/>',
 send:'<path d="m21 3-7 18-3.4-7.6L3 10zM21 3 10.6 13.4"/>',
 map:'<path d="m3 5 6-2 6 3 6-2v15l-6 2-6-3-6 2Zm6-2v15m6-12v15"/>',
 book:'<path d="M4 5a2 2 0 0 1 2-2h13v18H6a2 2 0 0 1-2-2zm0 13a2 2 0 0 1 2-2h13M9 3v7l2-1.5 2 1.5V3"/>',
 close:'<path d="m6 6 12 12M6 18 18 6"/>',more:'<circle cx="5" cy="12" r="1"/><circle cx="12" cy="12" r="1"/><circle cx="19" cy="12" r="1"/>'};
const icon=n=>'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">'+paths[n]+'</svg>';
document.querySelectorAll('i[data-i]').forEach(el=>el.innerHTML=icon(el.dataset.i));
function get(key,otherwise){try{return JSON.parse(localStorage.getItem(key))??otherwise;}catch(e){return otherwise;}}
function put(key,val){localStorage.setItem(key,JSON.stringify(val));}
let places=get('places',[{name:'上海邮政博物馆',lat:31.246407,lon:121.480755},{name:'东方明珠',lat:31.241531,lon:121.496730}]);
let point=null,live={active:false},page='map',toastTimer,locateId=0,locating=false,started=false;
function eq(a,b){return Math.abs(a.lat-b.lat)<.0000005 && Math.abs(a.lon-b.lon)<.0000005;}
function fixed(x){return Number(x).toFixed(6);}
function feedback(text){clearTimeout(toastTimer);$('toast').textContent=text;$('toast').hidden=false;toastTimer=setTimeout(()=>$('toast').hidden=true,2600);}
window.feedback=feedback;
const map=initMap(24,104);
const pinIcon=L.divIcon({className:'',iconSize:[46,57],iconAnchor:[23,56],html:'<div class="markerArt"><span class="pinHint">拖动图钉选点</span><svg viewBox="0 0 46 57"><path d="M23 1.5C11 1.5 3 10 3 21.4 3 34.8 19.7 51.7 23 55.2c3.3-3.5 20-20.4 20-33.8C43 10 35 1.5 23 1.5Z" fill="#dffa96" stroke="#27553c" stroke-width="2.5"/><circle cx="23" cy="21" r="8" fill="#28573d"/><circle cx="23" cy="21" r="3" fill="#e8fabb"/></svg></div>'});
const marker=L.marker([0,0],{icon:pinIcon,draggable:true,autoPan:true,title:'拖动图钉选择坐标',alt:'目标位置图钉'});
function hideHint(){const el=document.querySelector('.pinHint');if(el)el.hidden=true;}
function setPoint(lat,lon,name,center,keepHint=false){
  locateId++;locating=false;Device.cancelFix();
  point={lat:Math.round(lat*1e6)/1e6,lon:Math.round(lon*1e6)/1e6,name:name||'地图选点'};
  const hit=places.find(p=>eq(p,point));
  if(hit)point.name=hit.name;
  if(!map.hasLayer(marker))marker.addTo(map);
  marker.setLatLng([point.lat,point.lon]);
  if(center)map.setView(marker.getLatLng(),Math.max(16,map.getZoom()),{animate:false});
  if(!keepHint)hideHint();paint();
}
function choose(lat,lon,name,center){setPoint(lat,lon,name,center);if(live.active)apply();}
map.on('click',e=>{const ll=e.latlng.wrap();choose(ll.lat,ll.lng,'地图选点',false);});
marker.on('dragstart',hideHint);
marker.on('drag',()=>{const p=marker.getLatLng().wrap();$('lat').textContent=fixed(p.lat);$('lon').textContent=fixed(p.lng);$('pointName').textContent='地图选点';});
marker.on('dragend',()=>{const p=marker.getLatLng().wrap();choose(p.lat,p.lng,'地图选点',false);});
function paint(){
  $('state').classList.toggle('live',live.active);$('state').lastElementChild.textContent=live.active?'模拟定位中':live.error?'模拟已中断':'模拟未开启';
  $('apply').disabled=!point;$('bookmark').disabled=!point;$('saveCurrent').disabled=!point;
  if(!point){$('lat').textContent='—';$('lon').textContent='—';$('pointName').textContent=locating?'正在获取当前位置…':'点地图选择位置';$('pointType').textContent=locating?'设备定位':'尚未选点';$('stop').hidden=true;return;}
  $('lat').textContent=fixed(point.lat);$('lon').textContent=fixed(point.lon);$('pointName').textContent=point.name;
  const saved=places.some(p=>eq(p,point)),same=live.active&&eq(live,point);
  $('bookmark').classList.toggle('saved',saved);$('bookmark').setAttribute('aria-label',saved?'管理收藏':'收藏选点');
  $('pointType').textContent=same?'当前模拟位置':'目标位置';
  $('apply').lastElementChild.textContent=same?'已应用此位置':live.active?'切换到此位置':'应用此位置';
  $('stop').hidden=!live.active;
}
function apply(){
  if(live.active&&eq(live,point)){feedback('已在此位置模拟定位');return;}
  Device.applyPoint(point.lat,point.lon,point.name);
}
window.gotDeviceFix=(id,coords,error)=>{
 if(id!==locateId||live.active)return;
 locating=false;
 if(coords){setPoint(coords.lat,coords.lon,'手机当前位置',true,true);}
 else {paint();feedback(error);}
};
function findPhone(){
 if(live.active){setPoint(live.lat,live.lon,live.name||'当前模拟位置',true);return;}
 locating=true;paint();Device.locate(++locateId);
}
window.onServiceState=s=>{const was=live;live=s;
 if(!started){started=true;if(s.active)setPoint(s.lat,s.lon,s.name||'当前模拟位置',true);else findPhone();}
 else if(s.active&&!point)setPoint(s.lat,s.lon,s.name||'当前模拟位置',true);
 paint();
 if(s.error && s.error!==was.error)feedback(s.error);
 else if(s.active&&(!was.active||!eq(was,s)))feedback('已应用模拟位置');
 else if(!s.active&&was.active){
   feedback('模拟定位已停止');point=null;marker.remove();findPhone();
 }
};
$('apply').onclick=apply;$('stop').onclick=()=>Device.stop();
$('plus').onclick=()=>map.zoomIn();$('minus').onclick=()=>map.zoomOut();$('recenter').onclick=findPhone;
function navigate(to){
 page=to;$('mapPage').hidden=to!=='map';$('bookPage').hidden=to!=='book';
 $('mapNav').classList.toggle('selected',to==='map');$('bookNav').classList.toggle('selected',to==='book');
 if(to==='book')drawBook();else requestAnimationFrame(()=>map.invalidateSize());
}
$('mapNav').onclick=()=>navigate('map');$('bookNav').onclick=()=>navigate('book');
function dialog(title,html){$('dialogTitle').textContent=title;$('dialogBody').innerHTML=html;$('overlay').hidden=false;}
function closeDialog(){if(document.activeElement)document.activeElement.blur();$('overlay').hidden=true;}
$('close').onclick=closeDialog;$('overlay').onclick=e=>{if(e.target===$('overlay'))closeDialog();};
window.backAction=()=>{if(!$('overlay').hidden){closeDialog();return true;}if(page==='book'){navigate('map');return true;}return false;};
window.openSetup=()=>{
 dialog('设置模拟定位','<p>首次使用需要在手机上指定模拟位置信息应用。</p><ol><li>在系统设置的「关于手机」中连续点按版本号，开启开发者选项。</li><li>进入「开发者选项」，找到「选择模拟位置信息应用」，选择「落点」。</li><li>返回地图，点「应用此位置」。模拟期间，点地图或松开图钉会更新系统坐标。「停止模拟」会恢复手机定位。</li></ol><button class="primary" id="goSettings">打开开发者选项</button>');
 $('goSettings').onclick=()=>{closeDialog();Device.settings();};
};
window.showReport=report=>{
 dialog('定位诊断','<div id="reportBody"></div><p>系统收到目标坐标后，打开高德并点「我的位置」。如果地图仍停在上次位置，请检查高德的精确位置权限。</p><button id="traceAmap" class="primary">打开高德并记录 30 秒</button><button id="refreshReport" class="secondary">刷新诊断结果</button>');
 $('reportBody').textContent=report;
 $('traceAmap').hidden=!live.active;$('traceAmap').onclick=()=>Device.traceAmap();
 $('refreshReport').onclick=()=>Device.diagnose();
};
$('state').onclick=()=>Device.diagnose();
$('guide').onclick=window.openSetup;
$('manual').onclick=()=>{
 dialog('输入坐标','<p>使用 WGS 84 十进制度数，南纬和西经填负数。</p><form id="coordForm"><label>纬度（−90 至 90）<input id="editLat" inputmode="text" autocomplete="off" maxlength="24"></label><label>经度（−180 至 180）<input id="editLon" inputmode="text" autocomplete="off" maxlength="24"></label><p id="invalid" class="formError" role="alert"></p><button class="primary">在地图上选中</button></form>');
 $('editLat').value=point?fixed(point.lat):'';$('editLon').value=point?fixed(point.lon):'';
 $('coordForm').onsubmit=e=>{e.preventDefault();const a=$('editLat').value.trim(),b=$('editLon').value.trim(),lat=Number(a),lon=Number(b);
 const valid=v=>/^[-+]?(?:\d+(?:\.\d*)?|\.\d+)$/.test(v);
 if(!valid(a)||!valid(b)||Math.abs(lat)>90||Math.abs(lon)>180){$('invalid').textContent='请输入范围内的经纬度。';return;}
 closeDialog();choose(lat,lon,'自定义坐标',true);};
};
function manage(p){
 const existing=places.find(x=>eq(x,p));
 dialog(existing?'编辑收藏':'收藏位置','<form id="saveForm"><label>地点名称<input id="placeName" maxlength="40" required autocomplete="off"></label><p id="saveCoords"></p><button class="primary">保存地点</button></form>'+(existing?'<button id="remove" class="secondary">移出地点簿</button>':''));
 $('placeName').value=existing?existing.name:p.name;$('saveCoords').textContent=fixed(p.lat)+' , '+fixed(p.lon);
 function finish(){put('places',places);closeDialog();drawBook();paint();}
 $('saveForm').onsubmit=e=>{e.preventDefault();const name=$('placeName').value.trim();if(!name){feedback('请输入地点名称');return;}
 if(existing)existing.name=name;else places.unshift({name,lat:p.lat,lon:p.lon});
 if(point&&eq(point,p))point.name=name;finish();feedback('地点已保存');};
 if(existing)$('remove').onclick=()=>{places=places.filter(x=>x!==existing);finish();feedback('已移出地点簿');};
}
$('bookmark').onclick=()=>{if(point)manage(point);};$('saveCurrent').onclick=()=>{if(point)manage(point);};
function goPlace(p,start){navigate('map');map.invalidateSize();setPoint(p.lat,p.lon,p.name,true);if(start)apply();}
function drawBook(){
 $('count').textContent=places.length;const list=$('places');list.replaceChildren();
 if(!places.length){const p=document.createElement('p');p.textContent='地点簿为空，收藏选点后就可以快速切换。';list.append(p);}
 for(const p of places){
 const row=document.createElement('div');row.className='place';row.innerHTML='<button class="placeMain"><b></b><small></small></button><button class="placeGo">切换</button><button class="icon" aria-label="编辑地点">'+icon('more')+'</button>';
 row.querySelector('b').textContent=p.name;row.querySelector('small').textContent=fixed(p.lat)+' , '+fixed(p.lon);
 row.children[0].onclick=()=>goPlace(p,false);row.children[1].onclick=()=>goPlace(p,true);row.children[2].onclick=()=>manage(p);list.append(row);}
}
$('credit').onclick=()=>dialog('地图数据','<p>街道数据 © OpenStreetMap contributors，遵循 Open Database License（ODbL 1.0）。矢量瓦片由 OpenFreeMap 提供，使用 OpenMapTiles 数据架构。全球陆地轮廓来自 Natural Earth（公共领域）。</p><p>外滩周边街道已随应用提供，其他区域需要连接地图服务。地图坐标系为 WGS 84。</p>');
paint();Device.state();