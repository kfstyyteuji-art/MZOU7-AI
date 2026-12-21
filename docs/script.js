const btn=document.getElementById('langBtn');
let en=false;
btn.addEventListener('click',()=>{
  en=!en;
  document.documentElement.lang=en?'en':'ar';
  document.documentElement.dir=en?'ltr':'rtl';
  btn.textContent=en?'AR':'EN';
  document.querySelectorAll('[data-ar]').forEach(el=>{el.textContent=en?el.dataset.en:el.dataset.ar;});
});
const io=new IntersectionObserver(entries=>{entries.forEach(e=>{if(e.isIntersecting){e.target.animate([{opacity:0,transform:'translateY(18px)'},{opacity:1,transform:'none'}],{duration:650,easing:'ease-out',fill:'both'});io.unobserve(e.target);}});},{threshold:.12});
document.querySelectorAll('article,.section h2,.cta').forEach(el=>io.observe(el));

const dlEl=document.getElementById('downloadCount');
async function updateDownloads(){
  try{
    const r=await fetch('https://api.github.com/repos/kfstyyteuji-art/MZOU7-AI/releases?per_page=100',{headers:{Accept:'application/vnd.github+json'}});
    if(!r.ok)throw new Error(r.status);
    const releases=await r.json();
    const total=releases.reduce((s,rel)=>s+(rel.assets||[]).reduce((a,x)=>a+(x.download_count||0),0),0);
    dlEl.textContent=total.toLocaleString(document.documentElement.lang==='en'?'en-US':'ar-EG');
    dlEl.title=new Date().toLocaleString();
  }catch(e){
    dlEl.textContent='—';
    dlEl.title=document.documentElement.lang==='en'?'Download count unavailable right now':'عدد التحميلات غير متاح حالياً';
  }
}
updateDownloads();
setInterval(updateDownloads,60000);
