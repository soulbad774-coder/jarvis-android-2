package app.jarvis.android.ui

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/** 3D metallic skull with 15 tap-to-switch modes; drag to rotate. Three.js needs internet. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HoloStudioScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    AndroidView(
        modifier = Modifier.fillMaxSize().safeDrawingPadding(),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                loadDataWithBaseURL("https://cdnjs.cloudflare.com/", PAGE, "text/html", "utf-8", null)
            }
        },
        onRelease = { it.destroy() },
    )
}

private val PAGE = """
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>body{margin:0;background:#03070d;color:#5ef;font:13px monospace;overflow:hidden}
#m{position:fixed;bottom:0;left:0;right:0;display:flex;flex-wrap:wrap;gap:4px;padding:8px}
button{background:#071826;color:#5ef;border:1px solid #178;border-radius:6px;padding:7px}</style>
<div id="m">Loading 3D (needs internet)…</div>
<script src="https://cdnjs.cloudflare.com/ajax/libs/three.js/r128/three.min.js"></script>
<script>
const T=THREE,R=new T.WebGLRenderer({antialias:true,alpha:true});R.setSize(innerWidth,innerHeight);document.body.prepend(R.domElement);
const S=new T.Scene(),C=new T.PerspectiveCamera(45,innerWidth/innerHeight,.1,100);C.position.z=7;
const L=new T.DirectionalLight(0xffffff,1);L.position.set(3,4,5);const B=new T.PointLight(0x00ccff,1.5);B.position.set(-4,-1,2);S.add(L,B,new T.AmbientLight(0x334455));
const K=new T.Group();S.add(K);
const metal=new T.MeshPhongMaterial({color:0xaabbcc,specular:0xffffff,shininess:90}),dark=new T.MeshBasicMaterial({color:0x001018});
function add(g,m,x,y,z,sx=1,sy=1,sz=1,p=K){const o=new T.Mesh(g,m);o.position.set(x,y,z);o.scale.set(sx,sy,sz);o.userData.home=o.position.clone();p.add(o);return o}
const ball=new T.SphereGeometry(1,32,24),box=new T.BoxGeometry(1,1,1);
add(ball,metal,0,.5,0,1.35,1.25,1.3);add(ball,metal,0,-.35,.45,1,.7,.8);
const eyes=[-.48,.48].map(x=>add(ball,dark.clone(),x,.15,1.16,.34,.3,.2));
add(new T.ConeGeometry(.17,.34,3),dark,0,-.3,1.27);
const jaw=new T.Group();K.add(jaw);add(box,metal,0,-1.3,.55,1.2,.3,.8,jaw);
for(let i=0;i<7;i++){const x=(i-3)*.16;add(box,metal,x,-.82,1.12,.13,.24,.12);add(box,metal,x,-1.08,1.02,.13,.2,.12,jaw)}
const names=['Chrome','Gold','Copper','Obsidian','Wireframe','Points','X-Ray','Hologram','Neon','Explode','Talk','Pulse','Spin','Glitch','Alert'];
const col={Gold:0xd4a017,Copper:0xb8652f,Obsidian:0x1a1a22,Wireframe:0x00ffff,'X-Ray':0x88ccff,Hologram:0x00ddff,Neon:0xff00cc,Alert:0xff2020};
let mode='Chrome',dots=[];
function set(n){mode=n;metal.color.set(col[n]||0xaabbcc);metal.wireframe=n=='Wireframe'||n=='Hologram';
metal.transparent=n=='X-Ray'||n=='Hologram'||n=='Points';metal.opacity=n=='X-Ray'?.3:n=='Points'?0:.8;metal.depthWrite=n!='X-Ray';
metal.emissive.set(n=='Neon'?0x660055:n=='Hologram'?0x004455:0);
dots.forEach(d=>d.parent.remove(d));dots=[];
if(n=='Points'){const a=[];K.traverse(o=>{if(o.isMesh&&o.material==metal)a.push(o)});a.forEach(o=>{const d=new T.Points(o.geometry,new T.PointsMaterial({color:0x55eeff,size:.04}));o.add(d);dots.push(d)})}
eyes.forEach(e=>e.material.color.set(n=='Alert'?0xff0000:n=='Chrome'?0x001018:0x00eeff))}
const bar=document.getElementById('m');bar.textContent='';names.forEach(n=>{const b=document.createElement('button');b.textContent=n;b.onclick=()=>set(n);bar.append(b)});
let px,py;addEventListener('pointermove',e=>{if(px!=null){K.rotation.y+=(e.clientX-px)*.01;K.rotation.x+=(e.clientY-py)*.01}px=e.clientX;py=e.clientY});
addEventListener('pointerdown',e=>{px=e.clientX;py=e.clientY});['pointerup','pointercancel'].forEach(n=>addEventListener(n,()=>px=null));R.domElement.style.touchAction='none';
(function loop(ms){requestAnimationFrame(loop);const t=(ms||0)/1000;
K.rotation.y+=mode=='Spin'?.06:.003;
K.children.forEach(o=>{if(o.isMesh)o.position.copy(o.userData.home).multiplyScalar(mode=='Explode'?1.35+.2*Math.sin(t*2):1)});
jaw.position.y=mode=='Talk'?-.2*Math.abs(Math.sin(t*9)):0;
K.scale.setScalar(mode=='Pulse'||mode=='Alert'?1+.07*Math.sin(t*6):1);
K.position.x=mode=='Glitch'&&Math.random()<.15?Math.random()*.3-.15:0;
R.render(S,C)})();
</script>
"""
