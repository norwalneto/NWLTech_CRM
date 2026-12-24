import { RenderMode, ServerRoute } from '@angular/ssr';
// O CRM depende de autenticação e cookies do navegador. Nunca consultar dados de clientes durante a pré-renderização.
export const serverRoutes:ServerRoute[]=[{path:'**',renderMode:RenderMode.Client}];

