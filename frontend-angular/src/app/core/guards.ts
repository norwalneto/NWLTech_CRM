import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { Session } from './api';
export const authenticated:CanActivateFn=async()=>{
  const session=inject(Session),router=inject(Router);
  return await session.ensure()?true:router.createUrlTree(['/entrar']);
};
export const masterOnly:CanActivateFn=async()=>{
  const session=inject(Session),router=inject(Router);
  await session.ensure();
  return session.master()?true:router.createUrlTree(['/painel']);
};

