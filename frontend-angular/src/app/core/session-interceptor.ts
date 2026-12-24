import {inject} from '@angular/core';
import {HttpErrorResponse,HttpInterceptorFn} from '@angular/common/http';
import {Router} from '@angular/router';
import {catchError,throwError} from 'rxjs';
import {Session} from './api';
export const sessionInterceptor:HttpInterceptorFn=(req,next)=>{
  const session=inject(Session),router=inject(Router);
  return next(req).pipe(catchError((error:unknown)=>{
    if(error instanceof HttpErrorResponse&&error.status===401&&req.url.startsWith('/api/')&&!req.url.startsWith('/api/auth/')&&session.account()){
      session.expire();void router.navigateByUrl('/entrar');
    }
    return throwError(()=>error);
  }));
};

