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
