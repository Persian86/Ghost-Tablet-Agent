/* Presentation only inside Ghost's configured dashboard WebView. No HA API,
 * credentials, saved dashboard configuration or device state is accessed. */
(() => {
  'use strict';
  if (/^\/(auth|onboarding)(\/|$)/.test(location.pathname)) return false;
  if (window.__ghostFloorplanView) return window.__ghostFloorplanView.refresh();
  const origin = location.origin;
  const route = location.pathname.replace(/\/$/, '');
  const watched = new WeakSet();
  let queued = false, attempts = 0;
  const styles = {
    'home-assistant-main': 'ha-sidebar{display:none!important}ha-drawer{width:100%!important;max-width:100%!important}',
    'ha-drawer': ':host{display:block!important;width:100%!important;--mdc-drawer-width:0px;--app-drawer-width:0px}wa-drawer,ha-sidebar{display:none!important}::slotted(ha-sidebar){display:none!important}::slotted([slot="appContent"]){margin:0!important;width:100%!important}',
    'hui-root': ':host{--header-height:0px!important;--ha-header-height:0px!important}.header,.toolbar{display:none!important}#view{padding:0!important;margin-top:0!important;min-height:100dvh!important}',
    'hui-panel-view': ':host{display:block!important;min-height:100dvh!important;height:100dvh!important;padding:0!important}',
    'neonplan3d-card': ':host{display:block!important;min-height:100dvh!important;height:100dvh!important}ha-card{height:100%!important;border:0!important;border-radius:0!important;margin:0!important}.fp3d-card-body{height:100%!important;min-height:0!important}.fp3d-card-full{display:none!important}',
    'floorplan3d-card': ':host{display:block!important;min-height:100dvh!important;height:100dvh!important}ha-card,iframe{height:100%!important;width:100%!important;border:0!important;border-radius:0!important;margin:0!important}'
  };
  function queue() {
    if(queued)return;
    queued=true;
    requestAnimationFrame(() => {queued=false;refresh();});
  }
  function watch(root) {
    if(watched.has(root))return;
    watched.add(root);
    new MutationObserver(queue).observe(root,{childList:true,subtree:true});
  }
  function apply(root,css) {
    const id='ghost-floorplan-fullscreen';
    if(root.getElementById(id))return;
    const style=document.createElement('style');style.id=id;style.textContent=css;
    root.appendChild(style);
  }
  function refresh() {
    if(location.origin!==origin || location.pathname.replace(/\/$/,'')!==route || /^\/(auth|onboarding)(\/|$)/.test(location.pathname))return false;
    let ready=false, budget=4000;
    const roots=[document];
    while(roots.length && budget>0) {
      const root=roots.pop();
      for(const el of root.querySelectorAll('*')) {
        if(--budget<=0)break;
        if(!el.shadowRoot)continue;
        roots.push(el.shadowRoot);
        if(styles[el.localName]) {
          apply(el.shadowRoot,styles[el.localName]);watch(el.shadowRoot);
          if(el.localName==='hui-root')ready=true;
        }else if(['home-assistant','partial-panel-resolver','hui-view','hui-view-container'].includes(el.localName))watch(el.shadowRoot);
      }
    }
    return ready;
  }
  function start() {
    if(!refresh() && ++attempts<60)setTimeout(start,500);
  }
  watch(document);
  window.__ghostFloorplanView={refresh};
  window.addEventListener('resize',queue);
  start();
  return true;
})();
