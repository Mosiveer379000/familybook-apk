/* FamilyBook Menu - script (loaded from <head> of familybook_menu.html) */

/* 1) Dark mode is known before the first paint (no white flash) */
(function(){try{if(window.FBMenu&&FBMenu.dark())document.documentElement.classList.add('dark');}catch(e){}})();

/* 2) Desktop mode: অ্যাপে সবসময় মোবাইল ডিজাইন; ব্রাউজারে "Desktop site" দিলে ডেস্কটপ ডিজাইন */
(function(){
  var ua=navigator.userAgent;
  var inApp=!!(window.FBPage||window.FBMenu)||/; wv\)/.test(ua)||location.href.indexOf('file:///android_asset/')===0;
  if(inApp){document.documentElement.classList.add('in-app');return;}
  var desktopUA=!/Android|iPhone|iPod|iPad|Mobile/i.test(ua);
  if(desktopUA&&navigator.maxTouchPoints>0&&Math.min(screen.width,screen.height)<900){   /* ফোনে Desktop site */
    var m=document.querySelector('meta[name="viewport"]');
    if(m)m.setAttribute('content','width=1200');
  }
})();

/* 3) Page logic: runs when the HTML is ready */
function initMenu(){

  var bridge = window.FBMenu;

  function toast(msg){
    var t=document.getElementById('toast'); t.textContent=msg; t.classList.add('on');
    clearTimeout(toast.h); toast.h=setTimeout(function(){t.classList.remove('on')},1800);
  }

  /* every tap goes to the app (TreedotActivity). In a normal browser it only shows a toast. */
  document.addEventListener('click',function(e){
    var el=e.target.closest('[data-act]'); if(!el) return;
    var act=el.getAttribute('data-act');
    if(act==='profile' && e.target.closest('#btnAddAccount')) return;   // "+" has its own action
    if(act==='seemore'){ document.querySelector('main').classList.toggle('open'); return; }   // local only
    if(act==='alsotoggle'){ document.getElementById('alsoFrom').classList.toggle('closed'); return; }   // local only
    if(bridge && bridge.open){ bridge.open(act); }
    else if(act==='terms'){ location.href='terms_conditions.html'; }   /* website */
    else { toast('Preview: '+act); }
  });


  /* Other FamilyLAB apps. Family Chat first (same logo as the Messenger row above).
     To add an app later: push {act:'<action name>', name:'<App name>', icon:'icons/<logo>.png', cls:'ic'} here. */
  var APPS=[
    {act:'messenger', name:'Family Chat', icon:'icons/ic_h_messenger.png', cls:'ic t t-green'}
  ];
  (function(){
    var box=document.getElementById('alsoList'); if(!box) return;
    APPS.forEach(function(a){
      var d=document.createElement('div'); d.className='app'; d.setAttribute('data-act',a.act);
      var i=document.createElement('img'); i.src=a.icon; i.alt=''; i.className=a.cls||'ic';
      var n=document.createElement('span'); n.textContent=a.name;
      d.appendChild(i); d.appendChild(n); box.appendChild(d);
    });
  })();

  /* translations: the app sends every text in the current app language ([[word]] = blue highlight) */
  function esc(t){return String(t).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;');}
  function fill(t){
    if(!t) return;
    var de=document.documentElement;
    if(t._lang) de.lang=t._lang;
    de.dir=t._rtl?'rtl':'ltr';
    var els=document.querySelectorAll('[data-i]');
    for(var i=0;i<els.length;i++){
      var v=t[els[i].getAttribute('data-i')];
      if(v==null||v==='') continue;
      els[i].innerHTML=esc(v).replace(/\[\[(.*?)\]\]/g,'<span class="hl">$1</span>');
    }
  }
  window.fbStrings=function(t){ try{ fill(typeof t==='string'?JSON.parse(t):t); }catch(e){} };
  try{ if(bridge && bridge.strings) window.fbStrings(bridge.strings()); }catch(e){}

  /* called by the app: name + profile photo (data URI) */
  window.fbMenuSet=function(name,avatar){
    if(name) document.getElementById('tvMenuName').textContent=name;
    if(avatar) document.getElementById('imgMenuAvatar').src=avatar;
  };

  /* called by the app when the phone switches dark/light */
  window.fbTheme=function(dark){ document.documentElement.classList.toggle('dark',!!dark); };

  if(bridge && bridge.ready) bridge.ready();
}

if(document.readyState==='loading') document.addEventListener('DOMContentLoaded',initMenu);
else initMenu();
