import { Routes } from '@angular/router';
import { accountGuard } from './auth/account.guard';
import { adminGuard } from './admin/admin.guard';
import { Home } from './home';

export const routes: Routes = [
  { path: '', pathMatch: 'full', title: 'Home | Godateer Orders', component: Home },
  {
    path: 'admin-access',
    title: 'Administrator Access | Godateer Orders',
    loadComponent: () => import('./admin/admin-access').then(module => module.AdminAccess),
  },
  {
    path: 'admin/products',
    title: 'Manage Products | Godateer Orders',
    canActivate: [adminGuard],
    loadComponent: () => import('./admin/admin-products').then(module => module.AdminProducts),
  },
  {
    path: 'admin/accounts',
    title: 'Administrators | Godateer Orders',
    canActivate: [adminGuard],
    data: { ownerOnly: true },
    loadComponent: () => import('./admin/admin-accounts').then(module => module.AdminAccounts),
  },
  {
    path: 'admin',
    title: 'Admin Dashboard | Godateer Orders',
    canActivate: [adminGuard],
    loadComponent: () => import('./admin/admin-dashboard').then(module => module.AdminDashboard),
  },
  {
    path: 'accept-invitation',
    title: 'Accept Invitation | Godateer Orders',
    loadComponent: () => import('./admin/accept-invitation').then(module => module.AcceptInvitation),
  },
  {
    path: 'login',
    title: 'Sign In | Godateer Orders',
    loadComponent: () => import('./auth/login').then((module) => module.Login),
  },
  {
    path: 'account',
    title: 'My Account | Godateer Orders',
    canActivate: [accountGuard],
    loadComponent: () => import('./auth/account').then((module) => module.Account),
  },
  {
    path: 'resend-verification',
    title: 'Resend Verification Email | Godateer Orders',
    loadComponent: () => import('./auth/resend-verification').then((module) => module.ResendVerification),
  },
  {
    path: 'register',
    title: 'Create Account | Godateer Orders',
    loadComponent: () => import('./register/register').then((module) => module.Register),
  },
];
