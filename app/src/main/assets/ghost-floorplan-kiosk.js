/* Presentation only inside Ghost's configured dashboard WebView. No HA API,
 * credentials, saved dashboard configuration or device state is accessed. */
((target) => {
  'use strict';
  const configured = new URL(target);
  const origin = configured.origin;
  const route = configured.pathname.replace(/\/$/, '');
  const inDashboard = () => {
    const path=location.pathname.replace(/\/$/,'');
    // HA expands a dashboard's base address to its default /0 view.
    return location.origin===origin && (path===route || path===route+'/0') && !/(^|\/)(auth|onboarding)(\/|$)/.test(path);
  };
  if (!inDashboard()) return false;
  // The native bootstrap also runs after SPA sign-in/navigation, but an installed
  // manager does no repeated scene traversal on those inexpensive checks.
  if (window.__ghostFloorplanView?.dashboard===target) return true;
  const watched = new WeakSet();
  let queued = false, attempts = 0;
  const styles = {
    'home-assistant-main': 'ha-sidebar{display:none!important}ha-drawer{width:100%!important;max-width:100%!important}',
    'ha-drawer': ':host{display:block!important;width:100%!important;--mdc-drawer-width:0px;--app-drawer-width:0px;--ha-sidebar-width:0px}wa-drawer,ha-sidebar{display:none!important}::slotted(ha-sidebar){display:none!important}::slotted([slot="appContent"]){display:block!important;position:fixed!important;inset:0!important;margin:0!important;width:100vw!important;height:100dvh!important}',
    'hui-root': ':host{display:block!important;--header-height:0px!important;--ha-header-height:0px!important}.header,.toolbar{display:none!important}#view{position:fixed!important;inset:0!important;width:100vw!important;height:100dvh!important;padding:0!important;margin:0!important;min-height:100dvh!important;overflow-y:auto!important;overscroll-behavior:contain;-webkit-overflow-scrolling:touch}',
    'hui-panel-view': ':host{display:block!important;min-height:100dvh!important;height:100dvh!important;padding:0!important}',
    'neonplan3d-card': ':host{display:block!important;width:100vw!important;min-height:100dvh!important;height:100dvh!important}ha-card{height:100%!important;border:0!important;border-radius:0!important;margin:0!important}.fp3d-card-body,fp3d-view3d{height:100dvh!important;min-height:0!important}.fp3d-card-full{display:none!important}',
    'ghost-rooms-card': ':host{display:block!important;min-height:100dvh!important}ha-card{min-height:100dvh!important;border:0!important;border-radius:0!important;margin:0!important;box-sizing:border-box}',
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
    if(!inDashboard())return false;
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
    refresh();
    // Shadow roots can attach after hui-root exists, without a light-DOM
    // mutation. Keep bounded startup retries until the card has also mounted.
    if(++attempts<60)setTimeout(start,500);
  }
  watch(document);
  window.__ghostFloorplanView={refresh,dashboard:target};
  window.addEventListener('resize',queue);
  start();
  return true;
})(__GHOST_DASHBOARD_URL__);
