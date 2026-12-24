import { Component,DestroyRef,inject } from '@angular/core';
import { Router,RouterOutlet,NavigationEnd } from '@angular/router';
@Component({selector:'app-root',imports:[RouterOutlet],templateUrl:'./app.html'})
export class App{
  constructor(){
    // CSP belongs to the document, not an Angular route. Leave the Meta-only
    // document through a full reload so ordinary screens regain strict CSP.
    const embed=new Set(['/whatsapp/conectar','/conectar-whatsapp']);
    if(typeof window==='undefined'||!embed.has(window.location.pathname))return;
    const sub=inject(Router).events.subscribe(event=>{if(event instanceof NavigationEnd){
      const target=new URL(event.urlAfterRedirects,window.location.origin);
      if(target.origin===window.location.origin&&!embed.has(target.pathname))window.location.replace(target.href);
    }});
    inject(DestroyRef).onDestroy(()=>sub.unsubscribe());
  }
}
