import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { provideHttpClient, withFetch, withInterceptors, withXsrfConfiguration } from '@angular/common/http';
import { sessionInterceptor } from './core/session-interceptor';
import { routes } from './app.routes';
export const appConfig:ApplicationConfig={providers:[provideBrowserGlobalErrorListeners(),provideRouter(routes,withComponentInputBinding()),provideHttpClient(withFetch(),withXsrfConfiguration({cookieName:'XSRF-TOKEN',headerName:'X-XSRF-TOKEN'}),withInterceptors([sessionInterceptor]))]};



